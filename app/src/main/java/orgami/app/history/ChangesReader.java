package orgami.app.history;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import orgami.app.work.Background;
import orgami.engine.git.FileVersion;
import orgami.engine.git.GitException;
import orgami.engine.git.Listing;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.ChangedEntry;
import orgami.engine.history.ChangedNote;
import orgami.engine.history.EntryFact;
import orgami.engine.history.FolderChanges;
import orgami.engine.history.FolderChanges.Point;
import orgami.engine.history.NoteChanges;
import orgami.engine.history.NotePlace;
import orgami.engine.history.VersionId;
import orgami.engine.index.FileOutline;
import orgami.engine.links.LinkWriter;
import orgami.engine.settings.SettingsReader;

/**
 * Reads what changed in a folder during a period. Every method runs git and reads files, so none
 * may be called on the JavaFX Application Thread; each closes what it opens. Nothing is written.
 */
final class ChangesReader {
  /** Why there is no list. */
  enum Nothing {
    NO_GIT,
    NO_REPOSITORY,
    UNREADABLE,
    /** No other machine has brought anything yet. */
    NO_EXCHANGE
  }

  /**
   * What is told of one note.
   *
   * @param changes empty if a version is no text or too large, or could not be read
   * @param done the titles of the entries that were done, and so on; texts of the user
   */
  record Details(
      Optional<NoteChanges.Summary> changes,
      List<String> done,
      List<String> added,
      List<String> moved) {
    static final Details UNREADABLE =
        new Details(Optional.empty(), List.of(), List.of(), List.of());

    Details {
      done = List.copyOf(done);
      added = List.copyOf(added);
      moved = List.copyOf(moved);
    }

    /** Without the titles. */
    @Override
    public String toString() {
      return "Details[" + changes + "]";
    }
  }

  /** Receives what is found, on the thread that reads. */
  interface Listener {
    /** The notes that changed, in the order of their files; first and once. */
    void notes(List<ChangedNote> notes);

    /** What changed in one of them. */
    void details(int index, Details details);
  }

  /** Where the changes of a note are looked at. */
  sealed interface Target {
    /**
     * In the note, at a version and against another one.
     *
     * @param version of the end of the period
     * @param from of its start, where the note may not have been
     */
    record InNote(Path file, VersionId version, VersionId from) implements Target {}

    /**
     * The note is not there any more.
     *
     * @param last its last text; empty if it is none
     * @param again the note, if it can be made again from the history; empty if a file has its name
     *     again, or if no commit has its deletion yet
     */
    record Deleted(Optional<FileOutline> last, Optional<Path> again) implements Target {
      /** Without the text. */
      @Override
      public String toString() {
        return "Deleted[]";
      }
    }
  }

  private final ChangesFolder folder;
  private final SettingsReader settings;

  ChangesReader(ChangesFolder folder) {
    this.folder = folder;
    this.settings = new SettingsReader(folder.preferences());
  }

  private interface Work<T> {
    T with(Repository repository) throws GitException;
  }

  /** What {@link #in} found: the result, or why there is none. */
  record Outcome<T>(Optional<T> result, Optional<Nothing> nothing) {
    static <T> Outcome<T> nothing(Nothing why) {
      return new Outcome<>(Optional.empty(), Optional.of(why));
    }
  }

  private <T> Outcome<T> in(Work<T> work) throws GitException {
    Background.requireBackground();
    if (!Files.isDirectory(folder.repository())) {
      return Outcome.nothing(Nothing.NO_REPOSITORY);
    }
    return switch (Repository.find(folder.git(), folder.repository())) {
      case Repository.Search.None(var reason) ->
          Outcome.nothing(
              switch (reason) {
                case NO_GIT -> Nothing.NO_GIT;
                case NOT_A_REPOSITORY, BARE -> Nothing.NO_REPOSITORY;
                case UNREADABLE_ANSWER -> Nothing.UNREADABLE;
              });
      case Repository.Search.Found(Repository found) -> {
        try (Repository repository = found) {
          yield new Outcome<>(Optional.of(work.with(repository)), Optional.empty());
        }
      }
    };
  }

  // --- The list ----------------------------------------------------------------

  /**
   * Lists the notes that changed, then tells of each what changed, one after the other.
   *
   * @param last what the last exchange brought
   * @param cancelled asked before each note: whether nobody waits for the rest any more
   * @return why there is no list; empty if the listener has it
   */
  Optional<Nothing> read(
      ChangesPeriod period,
      Optional<Received.Range> last,
      BooleanSupplier cancelled,
      Listener listener)
      throws GitException {
    Background.requireBackground();
    if (period instanceof ChangesPeriod.SinceExchange && last.isEmpty()) {
      Outcome<Boolean> there = in(_ -> true);
      return there.nothing().or(() -> Optional.of(Nothing.NO_EXCHANGE));
    }
    return in(
            repository -> {
              List<ChangedNote> notes =
                  FolderChanges.between(
                          repository,
                          new Point.Commit(start(repository, period, last)),
                          end(period),
                          folder.workspace(),
                          settings)
                      .notes();
              listener.notes(notes);
              for (int i = 0; i < notes.size() && !cancelled.getAsBoolean(); i++) {
                listener.details(i, details(notes.get(i)));
              }
              return true;
            })
        .nothing();
  }

  private String start(Repository repository, ChangesPeriod period, Optional<Received.Range> last)
      throws GitException {
    LocalDate day =
        switch (period) {
          case ChangesPeriod.SinceExchange _ -> null;
          case ChangesPeriod.Today _ -> folder.today();
          case ChangesPeriod.Yesterday _ -> folder.today().minusDays(1);
          case ChangesPeriod.SevenDays _ -> folder.today().minusDays(6);
          case ChangesPeriod.Since(LocalDate since) -> since;
        };
    return day == null
        ? last.orElseThrow().before()
        : repository.lastBefore(startOf(day)).orElseGet(repository.objectFormat()::emptyTree);
  }

  private Instant startOf(LocalDate day) {
    return day.atStartOfDay(folder.zone()).toInstant();
  }

  /** The start of today ends the only period that is over. */
  private Point end(ChangesPeriod period) {
    return period instanceof ChangesPeriod.Yesterday
        ? new Point.At(startOf(folder.today()))
        : new Point.Now(folder.files());
  }

  private static Details details(ChangedNote note) throws GitException {
    Optional<NoteChanges> compared;
    try {
      compared = note.changes();
    } catch (GitException e) {
      if (e.kind() == GitException.Kind.INTERRUPTED) {
        throw e;
      }
      // The other notes can still be told.
      return Details.UNREADABLE;
    }
    if (compared.isEmpty()) {
      return Details.UNREADABLE;
    }
    NoteChanges changes = compared.get();
    List<String> done = new ArrayList<>();
    List<String> added = new ArrayList<>();
    List<String> moved = new ArrayList<>();
    for (ChangedEntry entry : changes.entries()) {
      switch (entry) {
        case ChangedEntry.Added(int later, _) -> added.add(title(changes, later));
        case ChangedEntry.Changed changed -> {
          if (changes.isDone(changed)) {
            done.add(title(changes, changed.later()));
          }
          if (changed.fact(EntryFact.Moved.class).isPresent()) {
            moved.add(title(changes, changed.later()));
          }
        }
        case ChangedEntry.Removed _ -> {}
      }
    }
    return new Details(Optional.of(changes.summary()), done, added, moved);
  }

  private static String title(NoteChanges changes, int entry) {
    return LinkWriter.description(changes.later(), changes.pairs().laterEntry(entry));
  }

  // --- One note ----------------------------------------------------------------

  /** Finds where to look at the changes of a note of the list, which is that of the same period. */
  Optional<Target> target(ChangedNote note, ChangesPeriod period, Optional<Received.Range> last)
      throws GitException {
    return in(
            repository -> {
              Optional<Instant> end =
                  period instanceof ChangesPeriod.Yesterday
                      ? Optional.of(startOf(folder.today()))
                      : Optional.empty();
              if (note.kind() == ChangedNote.Kind.DELETED) {
                return new Target.Deleted(
                    lastText(repository, note, end),
                    isGone(repository, note) ? Optional.of(note.file()) : Optional.empty());
              }
              String path = path(repository, note);
              String former =
                  note.before() instanceof NotePlace.InCommit(_, var name) ? name : path;
              VersionId from = new VersionId.Commit(start(repository, period, last), former);
              VersionId version =
                  end.isEmpty() || !(note.after() instanceof NotePlace.InCommit after)
                      ? new VersionId.Now()
                      : own(repository, after, end.get());
              return (Target) new Target.InNote(note.file(), version, from);
            })
        .result();
  }

  /** Whether neither the folder nor the last commit has the note any more. */
  private boolean isGone(Repository repository, ChangedNote note) throws GitException {
    Optional<String> head = repository.head();
    return head.isPresent()
        && !folder.files().containsKey(note.file())
        && note.before() instanceof NotePlace.InCommit(_, var path)
        && repository.text(head.get(), path) instanceof TextContent.Absent;
  }

  /** The name that git has, or would have, for a note that is there. */
  private String path(Repository repository, ChangedNote note) {
    if (note.after() instanceof NotePlace.InCommit(_, var path)) {
      return path;
    }
    Path real =
        Optional.ofNullable(folder.files().get(note.file()))
            .flatMap(file -> file.realPath())
            .orElse(note.file());
    return real.startsWith(repository.top())
        ? StreamSupport.stream(repository.top().relativize(real).spliterator(), false)
            .map(Path::toString)
            .collect(Collectors.joining("/"))
        : note.file().getFileName().toString();
  }

  /**
   * The version of the list of the note that has the text that the note had at a commit. The list
   * has the commits that changed the note, and of several with one text the oldest.
   */
  private static VersionId own(Repository repository, NotePlace.InCommit at, Instant end)
      throws GitException {
    Optional<FileVersion> found = Optional.empty();
    try (Listing<FileVersion> versions = repository.versions(repository.file(at.path()))) {
      for (Optional<FileVersion> next = versions.next(); next.isPresent(); next = versions.next()) {
        FileVersion one = next.get();
        if (found.isPresent()) {
          if (!one.blob().equals(found.get().blob())) {
            break;
          }
          found = next;
        } else if (one.exists()
            && one.commit().instant().isBefore(end)
            && isSame(repository, one, at)) {
          found = next;
        }
      }
    }
    return found
        .<VersionId>map(one -> new VersionId.Commit(one.commit().id(), one.path()))
        .orElseGet(() -> new VersionId.Commit(at.commit(), at.path()));
  }

  private static boolean isSame(Repository repository, FileVersion one, NotePlace.InCommit at)
      throws GitException {
    return repository.text(one.commit().id(), one.path()) instanceof TextContent.Found(var its)
        && repository.text(at.commit(), at.path()) instanceof TextContent.Found(var wanted)
        && its.equals(wanted);
  }

  /** The text that a deleted note had last: it may have changed since the start of the period. */
  private Optional<FileOutline> lastText(
      Repository repository, ChangedNote note, Optional<Instant> end) throws GitException {
    if (!(note.before() instanceof NotePlace.InCommit(var commit, var path))) {
      return Optional.empty();
    }
    TextContent text = repository.text(commit, path);
    try (Listing<FileVersion> versions = repository.versions(repository.file(path))) {
      for (Optional<FileVersion> next = versions.next(); next.isPresent(); next = versions.next()) {
        FileVersion one = next.get();
        if (one.exists()
            && end.filter(limit -> !one.commit().instant().isBefore(limit)).isEmpty()) {
          text = repository.text(one.commit().id(), one.path());
          break;
        }
      }
    }
    return text instanceof TextContent.Found(var source)
        ? Optional.of(FileOutline.of(settings.read(note.file(), source)))
        : Optional.empty();
  }

  // --- What an exchange brought ------------------------------------------------

  /** Lists the notes that differ between the two commits of an exchange. */
  Optional<List<ChangedNote>> brought(Received.Range range) throws GitException {
    return in(repository ->
            FolderChanges.between(
                    repository,
                    new Point.Commit(range.before()),
                    new Point.Commit(range.after()),
                    folder.workspace(),
                    settings)
                .notes())
        .result();
  }
}
