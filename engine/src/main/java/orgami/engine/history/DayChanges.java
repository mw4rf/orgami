package orgami.engine.history;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import orgami.engine.git.Change;
import orgami.engine.git.Commit;
import orgami.engine.git.CommitChanges;
import orgami.engine.git.GitException;
import orgami.engine.git.Listing;
import orgami.engine.git.Repository;
import orgami.engine.settings.SettingsReader;
import orgami.engine.settings.TodoKeywords;
import orgami.engine.sync.WorkspaceFiles;
import orgami.orgcore.text.Span;
import orgami.store.WorkspaceSettings;

/**
 * The notes that changed and the entries that were done on one day, from the commits that were
 * written on it, on this machine or on another. What is not committed is not there, nor is a commit
 * that was not received yet.
 *
 * <p>A note is compared as the last commit of the day that changed it has it, with what it was
 * before the first one of the day that this one follows. Two machines may have changed the same
 * note, without knowing of each other, and put it together on another day: the note is then
 * compared as the later of the two left it, and the entries done on both are listed.
 *
 * <p>Making it reads all the notes of the day, so it does not belong on the thread of the
 * interface. Immutable.
 */
public final class DayChanges {
  /**
   * An entry that was given a done state, as {@link NoteChanges.Summary#tasksDone} counts it: it
   * was in the note before the day, without such a state, and has one at the end. One that repeats
   * has none.
   *
   * @param note where it is; {@link ChangedNote#after} is the version that the places are of
   * @param entry its place in {@code Document.allEntries}
   * @param heading its heading line, without the terminator
   * @param title as in the file
   */
  public record DoneEntry(ChangedNote note, int entry, Span heading, String title) {
    /** Without the title. */
    @Override
    public String toString() {
      return "DoneEntry[" + entry + "]";
    }
  }

  /** What a commit of the day did to a note. */
  private record Step(Commit commit, Change change) {}

  private final List<ChangedNote> notes;
  private final List<DoneEntry> done;

  /** The last version of each note that was deleted. */
  private final Map<ChangedNote, NotePlace> deleted;

  private DayChanges(
      List<ChangedNote> notes, List<DoneEntry> done, Map<ChangedNote, NotePlace> deleted) {
    this.notes = List.copyOf(notes);
    this.done = List.copyOf(done);
    this.deleted = Map.copyOf(deleted);
  }

  /** Reads the commits whose {@link Commit#instant} is on a day, in a zone. */
  public static DayChanges of(
      Repository repository,
      LocalDate day,
      ZoneId zone,
      WorkspaceSettings workspace,
      SettingsReader settings)
      throws GitException {
    return of(repository, day, zone, workspace, settings, _ -> {});
  }

  /**
   * Does the same for a caller that may want no answer any more.
   *
   * @param ending gets what ends the search for the commits, before it begins; any thread may run
   *     it. The rest is ended by {@link Repository#close}. Either way this method then throws
   */
  public static DayChanges of(
      Repository repository,
      LocalDate day,
      ZoneId zone,
      WorkspaceSettings workspace,
      SettingsReader settings,
      Consumer<Runnable> ending)
      throws GitException {
    Instant from = day.atStartOfDay(zone).toInstant();
    Instant to = day.plusDays(1).atStartOfDay(zone).toInstant();
    List<CommitChanges> commits;
    try (Listing<CommitChanges> listing = repository.between(from, to)) {
      ending.accept(listing::close);
      commits = listing.rest();
    }
    Map<String, Commit> ofDay = new HashMap<>();
    commits.forEach(one -> ofDay.put(one.commit().id(), one.commit()));

    WorkspaceFiles files = new WorkspaceFiles(repository.top(), repository.top(), workspace);
    List<ChangedNote> notes = new ArrayList<>();
    List<DoneEntry> done = new ArrayList<>();
    Map<ChangedNote, NotePlace> deleted = new HashMap<>();
    for (List<Step> steps : byNote(commits)) {
      boolean listed = false;
      Set<String> titles = new HashSet<>();
      for (List<Step> strand : strands(steps, ofDay)) {
        Optional<ChangedNote> note = note(repository, files, settings, strand);
        if (note.isEmpty()) {
          continue;
        }
        Optional<ChangedNote.Comparison> comparison = note.get().compare();
        if (note.get().kind() == ChangedNote.Kind.CHANGED
            && comparison.filter(both -> both.changes().isEmpty()).isPresent()) {
          continue;
        }
        if (!listed) {
          notes.add(note.get());
          if (note.get().kind() == ChangedNote.Kind.DELETED) {
            Step last = strand.getFirst();
            deleted.put(
                note.get(),
                new NotePlace.InCommit(last.commit().parents().getFirst(), last.change().path()));
          }
          listed = true;
        }
        if (comparison.isPresent()) {
          List<DoneEntry> more =
              done(note.get(), comparison.get()).stream()
                  .filter(entry -> !titles.contains(entry.title()))
                  .toList();
          more.forEach(entry -> titles.add(entry.title()));
          done.addAll(more);
        }
      }
    }
    notes.sort(Comparator.comparing(ChangedNote::file));
    // Stable: those of one note stay in its order.
    done.sort(Comparator.comparing(entry -> entry.note().file()));
    return new DayChanges(notes, done, deleted);
  }

  /**
   * Returns the notes in the order of their files. One that ended the day as it was is not here.
   */
  public List<ChangedNote> notes() {
    return notes;
  }

  /** Returns the entries note by note, in the order of each. */
  public List<DoneEntry> done() {
    return done;
  }

  /**
   * Returns the last version that one of {@link #notes} had on the day: {@link ChangedNote#after},
   * or, of a note that was deleted, the one that was deleted. That may be later than {@link
   * ChangedNote#before}, as the note may have been changed first.
   */
  public NotePlace last(ChangedNote note) {
    return deleted.getOrDefault(note, note.after());
  }

  public boolean isEmpty() {
    return notes.isEmpty() && done.isEmpty();
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "DayChanges[notes=" + notes.size() + ", done=" + done.size() + "]";
  }

  /** Puts together what was done to each note under its successive names, the newest first. */
  private static List<List<Step>> byNote(List<CommitChanges> commits) {
    Map<String, List<Step>> steps = new LinkedHashMap<>();
    // For a name that a note had, the last one that it had on this day.
    Map<String, String> last = new HashMap<>();
    for (CommitChanges commit : commits) {
      Map<String, String> renamed = new HashMap<>();
      for (Change change : commit.changes()) {
        String name = last.getOrDefault(change.path(), change.path());
        steps.computeIfAbsent(name, _ -> new ArrayList<>()).add(new Step(commit.commit(), change));
        change.formerPath().ifPresent(former -> renamed.put(former, name));
      }
      last.putAll(renamed);
    }
    return List.copyOf(steps.values());
  }

  /** Parts the steps that do not follow one another, the newest strand first. */
  private static List<List<Step>> strands(List<Step> steps, Map<String, Commit> ofDay) {
    List<List<Step>> strands = new ArrayList<>();
    List<Step> left = steps;
    while (!left.isEmpty()) {
      Set<String> followed = new HashSet<>();
      Deque<String> next = new ArrayDeque<>(List.of(left.getFirst().commit().id()));
      while (!next.isEmpty()) {
        String id = next.remove();
        if (ofDay.containsKey(id) && followed.add(id)) {
          next.addAll(ofDay.get(id).parents());
        }
      }
      List<Step> strand = new ArrayList<>();
      List<Step> others = new ArrayList<>();
      left.forEach(step -> (followed.contains(step.commit().id()) ? strand : others).add(step));
      strands.add(strand);
      left = others;
    }
    return strands;
  }

  private static Optional<ChangedNote> note(
      Repository repository, WorkspaceFiles files, SettingsReader settings, List<Step> strand) {
    Step first = strand.getLast();
    Step last = strand.getFirst();
    Optional<String> before =
        first.change().kind() == Change.Kind.ADDED
            ? Optional.empty()
            : Optional.of(first.change().formerPath().orElse(first.change().path()));
    Optional<String> after =
        last.change().kind() == Change.Kind.DELETED
            ? Optional.empty()
            : Optional.of(last.change().path());
    return ChangedNote.of(
        repository,
        settings,
        before.flatMap(files::inWorkspace),
        before
            .<NotePlace>map(
                path -> new NotePlace.InCommit(first.commit().parents().getFirst(), path))
            .orElseGet(NotePlace.Nothing::new),
        after.flatMap(files::inWorkspace),
        after
            .<NotePlace>map(path -> new NotePlace.InCommit(last.commit().id(), path))
            .orElseGet(NotePlace.Nothing::new));
  }

  private static List<DoneEntry> done(ChangedNote note, ChangedNote.Comparison comparison) {
    TodoKeywords before = comparison.earlier().settings().keywords();
    TodoKeywords after = comparison.later().settings().keywords();
    List<DoneEntry> done = new ArrayList<>();
    for (ChangedEntry entry : comparison.changes().entries()) {
      if (entry instanceof ChangedEntry.Changed changed
          && changed
              .fact(EntryFact.State.class)
              .filter(state ->
                  state.to().filter(after::isDone).isPresent()
                      && state.from().filter(before::isDone).isEmpty())
              .isPresent()) {
        done.add(
            new DoneEntry(
                note,
                changed.later(),
                changed.heading(),
                comparison.changes().pairs().laterSide().title(changed.later())));
      }
    }
    return done;
  }
}
