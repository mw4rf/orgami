package orgami.app.history;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.links.PlaceNames;
import orgami.app.model.FileNames;
import orgami.app.model.TitleRuns;
import orgami.app.session.SessionState;
import orgami.engine.history.NoteChanges;
import orgami.engine.history.VersionId;

/**
 * The lines of what was changed on a day: the notes, then the entries that were done. Immutable.
 *
 * @param moreNotes how many notes are not listed, as there are too many
 * @param moreDone the same for the entries
 */
public record ChangedDay(List<Line> notes, List<Line> done, int moreNotes, int moreDone) {
  static final ChangedDay NONE = new ChangedDay(List.of(), List.of(), 0, 0);

  /**
   * What a line opens.
   *
   * @param repository the top of the working tree that the version is of
   * @param file the note as the workspace named it on the day
   * @param deleted whether it was deleted on the day, whatever is there now
   * @param version the last one of the day; of a deleted note, the one that was deleted
   * @param against the last version before the day; for a note that was not there, one that has no
   *     text
   * @param sight what to go to in the version
   */
  public record Target(
      Path repository,
      Path file,
      boolean deleted,
      VersionId.Commit version,
      Against against,
      Sight sight) {
    public Target {
      Objects.requireNonNull(repository);
      Objects.requireNonNull(file);
      Objects.requireNonNull(version);
      Objects.requireNonNull(against);
      Objects.requireNonNull(sight);
    }

    /** Without the path. */
    @Override
    public String toString() {
      return "Target[" + version + "]";
    }
  }

  /**
   * A line.
   *
   * @param name the title of the note or of the entry
   * @param words what happened to it
   * @param place its file, and what the file was if it had another name
   */
  public record Line(String name, String words, String place, Target target) {
    /** All of it, for a screen reader. */
    String spoken() {
      return String.join(", ", name, words, place);
    }

    /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Line[" + target + "]";
    }
  }

  public ChangedDay {
    notes = List.copyOf(notes);
    done = List.copyOf(done);
  }

  /** Puts what was found in words, with the names that the files have in a state. */
  static ChangedDay of(
      DayReading.Found found, SessionState state, Messages messages, VersionWords words) {
    PlaceNames names = PlaceNames.ofDays(state, messages);
    List<Line> notes = new ArrayList<>();
    for (DayReading.Note note : found.notes()) {
      notes.add(
          new Line(
              name(note.target(), note.title(), state, names),
              words(note, state, messages, words),
              place(note.target().file(), state),
              note.target()));
    }
    List<Line> done = new ArrayList<>();
    for (DayReading.Done entry : found.done()) {
      Path file = entry.target().file();
      done.add(
          new Line(
              TitleRuns.plain(TitleRuns.of(entry.title())),
              messages.text(
                  "changed-day.done", name(entry.target(), entry.noteTitle(), state, names)),
              place(file, state),
              entry.target()));
    }
    return new ChangedDay(notes, done, found.moreNotes(), found.moreDone());
  }

  private static String place(Path file, SessionState state) {
    return FileNames.of(state.content().roots(), file);
  }

  /**
   * The name that the note has now, or else the one that it had: what is now at the place of a note
   * that was deleted is another one.
   *
   * @param then its title on the day; empty if it was not needed when the day was read
   */
  private static String name(
      Target target, Optional<String> then, SessionState state, PlaceNames names) {
    return then.filter(_ -> target.deleted() || state.content().outline(target.file()).isEmpty())
        .orElseGet(() -> names.name(target.file(), Optional.empty()));
  }

  private static String words(
      DayReading.Note note, SessionState state, Messages messages, VersionWords words) {
    String kind =
        switch (note.kind()) {
          case CHANGED -> messages.text("changed-day.changed");
          case MADE -> messages.text("changed-day.made");
          case RENAMED ->
              messages.text("changed-day.renamed", place(note.former().orElseThrow(), state));
          case DELETED -> messages.text("changed-day.deleted");
        };
    return Stream.concat(Stream.of(kind), counts(note).map(words::changes).stream())
        .collect(Collectors.joining(" · "));
  }

  /**
   * What is counted: all that changed in a note that was there, and only the entries of one that
   * was made or deleted, whose text is new or gone as a whole.
   */
  private static Optional<NoteChanges.Summary> counts(DayReading.Note note) {
    return switch (note.kind()) {
      case CHANGED, RENAMED -> note.summary();
      case MADE, DELETED ->
          note.summary()
              .filter(all -> all.entriesAdded() + all.entriesRemoved() > 0)
              .map(all ->
                  new NoteChanges.Summary(0, all.entriesAdded(), all.entriesRemoved(), 0, 0, 0));
    };
  }

  public boolean isEmpty() {
    return notes.isEmpty() && done.isEmpty();
  }

  /** Describes the sizes only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ChangedDay[notes=" + notes.size() + ", done=" + done.size() + "]";
  }
}
