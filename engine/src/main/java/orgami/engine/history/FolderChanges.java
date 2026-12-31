package orgami.engine.history;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import orgami.engine.git.Change;
import orgami.engine.git.GitException;
import orgami.engine.git.Repository;
import orgami.engine.git.RepositoryState;
import orgami.engine.git.Uncommitted;
import orgami.engine.settings.SettingsReader;
import orgami.engine.sync.WorkspaceFiles;
import orgami.orgcore.text.SourceText;
import orgami.store.FileSnapshot;
import orgami.store.OrgText;
import orgami.store.WorkspaceSettings;
import orgami.store.WorkspaceSnapshot;

/**
 * The notes that differ between two moments of the folder, whatever happened between them. Only
 * files of the workspace are looked at, its archives included: a file that leaves the workspace is
 * deleted, one that comes into it is made. A file that git is told to ignore is not found.
 *
 * <p>Making it waits for a few commands of git, whose number does not depend on that of the notes.
 * What changed in a note is computed when {@link ChangedNote#changes} is asked, so a caller goes
 * through the notes one by one, on a thread of its own.
 *
 * <p>Immutable.
 */
public final class FolderChanges {
  /** A moment of the folder. */
  public sealed interface Point {
    /**
     * As a commit has it.
     *
     * @param id the whole identifier; git fails on one that it does not have
     */
    record Commit(String id) implements Point {
      public Commit {
        Objects.requireNonNull(id);
      }
    }

    /**
     * As the last commit before an instant has it, as {@link Repository#lastBefore} finds it;
     * without any file if there is none.
     */
    record At(Instant instant) implements Point {
      public At {
        Objects.requireNonNull(instant);
      }
    }

    /**
     * As the files are, committed or not. Their texts are those given; which of them differ from
     * the last commit is asked of git.
     *
     * @param files every file of the workspace by its path; it does not change
     */
    record Now(Map<Path, FileSnapshot> files) implements Point {
      public Now {
        Objects.requireNonNull(files);
      }

      public Now(WorkspaceSnapshot snapshot) {
        this(snapshot.files());
      }

      /** Without the names of the files. */
      @Override
      public String toString() {
        return "Now[files=" + files.size() + "]";
      }
    }
  }

  /** How many pairs of texts are looked at to find a renamed note that also changed. */
  private static final int MAX_PAIRS = 10_000;

  private final List<ChangedNote> notes;

  private FolderChanges(List<ChangedNote> notes) {
    this.notes = List.copyOf(notes);
  }

  /**
   * Finds the notes that are not the same at two moments.
   *
   * @param from not {@link Point.Now}
   * @throws IllegalArgumentException if it is
   */
  public static FolderChanges between(
      Repository repository,
      Point from,
      Point to,
      WorkspaceSettings workspace,
      SettingsReader settings)
      throws GitException {
    return new FolderChanges(new Finder(repository, workspace, settings).find(from, to));
  }

  /** Returns the notes in the order of their files. */
  public List<ChangedNote> notes() {
    return notes;
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "FolderChanges[" + notes.size() + "]";
  }

  /** The names that a file had and has. */
  private static final class Names {
    /** For each file that is there and changed, its former name if it was there before. */
    final Map<String, Optional<String>> there = new TreeMap<>();

    /** The former names of the files that are not there any more. */
    final Set<String> gone = new TreeSet<>();

    Names(List<Change> changes) {
      for (Change change : changes) {
        switch (change.kind()) {
          case ADDED -> there.put(change.path(), Optional.empty());
          case MODIFIED -> there.put(change.path(), Optional.of(change.path()));
          case RENAMED -> there.put(change.path(), change.formerPath());
          case DELETED -> gone.add(change.path());
        }
      }
    }
  }

  private record Finder(Repository repository, WorkspaceFiles files, SettingsReader settings) {
    Finder(Repository repository, WorkspaceSettings workspace, SettingsReader settings) {
      this(repository, new WorkspaceFiles(repository.top(), repository.top(), workspace), settings);
    }

    List<ChangedNote> find(Point from, Point to) throws GitException {
      String start =
          switch (from) {
            case Point.Commit(var id) -> id;
            case Point.At(var instant) -> before(instant);
            case Point.Now _ -> throw new IllegalArgumentException("nothing comes after now");
          };
      return switch (to) {
        case Point.Commit(var id) -> between(start, id);
        case Point.At(var instant) -> between(start, before(instant));
        case Point.Now(var snapshot) -> untilNow(start, snapshot);
      };
    }

    private String before(Instant instant) throws GitException {
      return repository.lastBefore(instant).orElseGet(this::nothing);
    }

    private String nothing() {
      return repository.objectFormat().emptyTree();
    }

    private List<ChangedNote> between(String from, String to) throws GitException {
      return notes(
          new Names(repository.changedBetween(from, to)),
          from,
          path -> new NotePlace.InCommit(to, path));
    }

    private interface Places {
      NotePlace of(String path);
    }

    private List<ChangedNote> notes(Names names, String from, Places places) {
      List<ChangedNote> notes = new ArrayList<>();
      names.there.forEach(
          (path, former) -> note(from, former, Optional.of(path), places).ifPresent(notes::add));
      for (String path : names.gone) {
        note(from, Optional.of(path), Optional.empty(), places).ifPresent(notes::add);
      }
      notes.sort(Comparator.comparing(ChangedNote::file));
      return notes;
    }

    private Optional<ChangedNote> note(
        String from, Optional<String> former, Optional<String> path, Places places) {
      return ChangedNote.of(
          repository,
          settings,
          former.flatMap(files::inWorkspace),
          former
              .<NotePlace>map(name -> new NotePlace.InCommit(from, name))
              .orElseGet(NotePlace.Nothing::new),
          path.flatMap(files::inWorkspace),
          path.map(places::of).orElseGet(NotePlace.Nothing::new));
    }

    // Until now

    private List<ChangedNote> untilNow(String from, Map<Path, FileSnapshot> snapshot)
        throws GitException {
      while (true) {
        String head = repository.head().orElseGet(this::nothing);
        Map<Path, String> known = new HashMap<>();
        for (Change change : repository.changedBetween(nothing(), head)) {
          files.inWorkspace(change.path()).ifPresent(file -> known.put(file, change.path()));
        }
        Map<Path, String> all = new HashMap<>(known);
        for (FileSnapshot file : snapshot.values()) {
          name(file).ifPresent(name -> all.putIfAbsent(file.path(), name));
        }
        RepositoryState state = repository.state(all.keySet());
        // A commit made in between would hide what it has.
        if (state.head().orElseGet(this::nothing).equals(head)) {
          return new Uncommitteds(this, from, head, snapshot, known, all, state).notes();
        }
      }
    }

    /** The name that git has, or would have, for a file; empty if it is not one of these files. */
    private Optional<String> name(FileSnapshot file) {
      Path real = file.realPath().orElse(file.path());
      if (!real.startsWith(repository.top())) {
        return Optional.empty();
      }
      String name =
          StreamSupport.stream(repository.top().relativize(real).spliterator(), false)
              .map(Path::toString)
              .collect(Collectors.joining("/"));
      return files.inWorkspace(name).filter(file.path()::equals).map(_ -> name);
    }
  }

  /**
   * Puts what is not committed on top of what the commits changed.
   *
   * @param known the files of the head, with the names that git has for them
   * @param all the same and those of the snapshot
   */
  private record Uncommitteds(
      Finder finder,
      String from,
      String head,
      Map<Path, FileSnapshot> snapshot,
      Map<Path, String> known,
      Map<Path, String> all,
      RepositoryState state) {

    List<ChangedNote> notes() throws GitException {
      Names names = new Names(finder.repository().changedBetween(from, head));
      Set<String> made = new HashSet<>();
      Set<String> deleted = new HashSet<>();
      Set<String> written = new TreeSet<>();
      // The deleted ones first: a file may have gone back to a former name.
      state
          .files()
          .forEach((file, kind) -> {
            if (kind == Uncommitted.DELETED) {
              String path = all.get(file);
              Optional<String> former =
                  names.there.containsKey(path) ? names.there.remove(path) : Optional.of(path);
              former.ifPresent(name -> {
                names.gone.add(name);
                deleted.add(name);
              });
            }
          });
      state
          .files()
          .forEach((file, kind) -> {
            String path = all.get(file);
            if (kind == Uncommitted.DELETED) {
              return;
            }
            written.add(path);
            if (known.containsKey(file)) {
              names.there.putIfAbsent(path, Optional.of(path));
            } else if (names.gone.remove(path)) {
              names.there.put(path, Optional.of(path));
            } else {
              names.there.put(path, Optional.empty());
              made.add(path);
            }
          });
      findRenamed(names, made, deleted);
      for (String path : written) {
        // It may be again as it was, though the commits after it are not.
        if (names.there.get(path).equals(Optional.of(path)) && isAsBefore(path)) {
          names.there.remove(path);
        }
      }
      return finder.notes(names, from, this::place);
    }

    private NotePlace place(String path) {
      Optional<Path> file = finder.files().inWorkspace(path);
      if (file.filter(state.files()::containsKey).isEmpty()) {
        return new NotePlace.InCommit(head, path);
      }
      return new NotePlace.Working(
          file.map(snapshot::get)
              .filter(found -> found.content() instanceof OrgText)
              .map(found -> ((OrgText) found.content()).source()));
    }

    private Optional<SourceText> now(String path) throws GitException {
      return ChangedNote.read(finder.repository(), place(path));
    }

    private Optional<SourceText> then(String path) throws GitException {
      return ChangedNote.read(finder.repository(), new NotePlace.InCommit(from, path));
    }

    private boolean isAsBefore(String path) throws GitException {
      Optional<SourceText> now = now(path);
      return now.isPresent() && now.equals(then(path));
    }

    /**
     * Git finds the files that commits renamed, not those that were renamed since. As it does, a
     * file is the other one if at least half of the text is the same, the most alike first.
     */
    private void findRenamed(Names names, Set<String> made, Set<String> deleted)
        throws GitException {
      Map<String, SourceText> old = new TreeMap<>();
      for (String path : names.gone) {
        if ((!made.isEmpty() || deleted.contains(path)) && isNote(path)) {
          then(path).filter(text -> text.length() > 0).ifPresent(text -> old.put(path, text));
        }
      }
      Map<String, SourceText> young = new TreeMap<>();
      if (!old.isEmpty()) {
        for (Map.Entry<String, Optional<String>> file : names.there.entrySet()) {
          String path = file.getKey();
          if (file.getValue().isEmpty()
              && (!deleted.isEmpty() || made.contains(path))
              && isNote(path)) {
            now(path).filter(text -> text.length() > 0).ifPresent(text -> young.put(path, text));
          }
        }
      }
      Map<String, List<String>> byText = new HashMap<>();
      old.forEach(
          (path, text) -> byText.computeIfAbsent(text.text(), _ -> new ArrayList<>()).add(path));
      for (String path : List.copyOf(young.keySet())) {
        List<String> same = byText.getOrDefault(young.get(path).text(), List.of());
        if (!same.isEmpty()) {
          String former = same.removeFirst();
          rename(names, former, path);
          old.remove(former);
          young.remove(path);
        }
      }
      if ((long) old.size() * young.size() > MAX_PAIRS) {
        return;
      }
      record Pair(String former, String path, double likeness) {}
      List<Pair> pairs = new ArrayList<>();
      old.forEach((former, before) ->
          young.forEach((path, after) -> {
            double likeness = likeness(before, after);
            if (likeness >= 0.5) {
              pairs.add(new Pair(former, path, likeness));
            }
          }));
      pairs.sort(Comparator.comparingDouble(Pair::likeness).reversed());
      for (Pair pair : pairs) {
        if (old.containsKey(pair.former()) && young.containsKey(pair.path())) {
          rename(names, pair.former(), pair.path());
          old.remove(pair.former());
          young.remove(pair.path());
        }
      }
    }

    private boolean isNote(String path) {
      return finder.files().inWorkspace(path).isPresent();
    }

    private static void rename(Names names, String former, String path) {
      names.gone.remove(former);
      names.there.put(path, Optional.of(former));
    }

    /** The part of the longer text that is in lines of both. */
    private static double likeness(SourceText one, SourceText other) {
      int longer = Math.max(one.length(), other.length());
      if (2L * Math.min(one.length(), other.length()) < longer) {
        return 0;
      }
      Map<String, Integer> lines = new HashMap<>();
      for (int line = 0; line < one.lineCount(); line++) {
        lines.merge(one.text(one.lineSpan(line)), 1, Integer::sum);
      }
      int common = 0;
      for (int line = 0; line < other.lineCount(); line++) {
        String text = other.text(other.lineSpan(line));
        int left = lines.getOrDefault(text, 0);
        if (left > 0) {
          common += text.length();
          lines.put(text, left - 1);
        }
      }
      return (double) common / longer;
    }
  }
}
