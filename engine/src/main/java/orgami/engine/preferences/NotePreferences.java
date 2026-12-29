package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code notes}.
 *
 * @param roots directories of notes, relative to a workspace root
 * @param newNoteTemplate the first lines of a new note, with {@link Placeholders#OF_NOTES}
 * @param fileId whether a new note has an identifier for the whole file
 */
public record NotePreferences(
    List<String> roots, List<String> newNoteTemplate, boolean fileId, Daily daily) {
  public static final NotePreferences DEFAULTS =
      new NotePreferences(
          List.of("notes"),
          List.of("#+title: {title}"),
          true,
          new Daily(
              DailyMode.FILE_PER_DAY,
              "journal",
              "{yyyy}-{MM}-{dd}.org",
              List.of("#+title: {yyyy}-{MM}-{dd}"),
              "journal.org"));

  public NotePreferences {
    roots = List.copyOf(roots);
    newNoteTemplate = List.copyOf(newNoteTemplate);
  }

  /** Where the note of a day is. */
  public enum DailyMode implements PreferenceWord {
    FILE_PER_DAY("file-per-day"),
    DATETREE("datetree"),
    OFF("off");

    private final String word;

    DailyMode(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /**
   * Section {@code notes.daily}.
   *
   * @param directory where the files of {@link DailyMode#FILE_PER_DAY} are
   * @param fileName their name, with {@link Placeholders#OF_DAYS}
   * @param template the first lines of a new one, with the same placeholders
   * @param datetreeFile the file of {@link DailyMode#DATETREE}
   */
  public record Daily(
      DailyMode mode,
      String directory,
      String fileName,
      List<String> template,
      String datetreeFile) {
    public Daily {
      template = List.copyOf(template);
    }
  }
}
