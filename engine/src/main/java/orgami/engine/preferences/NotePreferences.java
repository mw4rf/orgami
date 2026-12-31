package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code notes}.
 *
 * @param roots directories of notes, relative to a workspace root
 * @param newNoteTemplate the first lines of a new note, with {@link Placeholders#OF_NOTES}
 * @param fileId whether a new note has an identifier for the whole file
 * @param fileName the name of the file of a new note, with {@link Placeholders#OF_NOTE_FILES}
 * @param slugSeparator what is between the words of {@code {slug}}, the title made a name
 * @param kinds the kinds of notes that the user has declared, beside {@link #plain}
 */
public record NotePreferences(
    List<String> roots,
    List<String> newNoteTemplate,
    boolean fileId,
    String fileName,
    SlugSeparator slugSeparator,
    List<Kind> kinds,
    Daily daily,
    Periodic weekly,
    Periodic monthly,
    Periodic yearly) {
  public static final NotePreferences DEFAULTS =
      new NotePreferences(
          List.of("notes"),
          List.of("#+title: {title}"),
          true,
          "{slug}.org",
          SlugSeparator.HYPHEN,
          List.of(),
          new Daily(
              DailyMode.FILE_PER_DAY,
              "journal",
              "{yyyy}-{MM}-{dd}.org",
              List.of("#+title: {yyyy}-{MM}-{dd}"),
              "journal.org",
              List.of(),
              "* {HH}:{mm} {text}",
              EntryUnder.FILE,
              DayTasks.OFF,
              4,
              CarryOver.OFFER,
              30,
              List.of()),
          none("{xxxx}-W{ww}"),
          none("{yyyy}-{MM}"),
          none("{yyyy}"));

  /** Org has no such notes: they are off until the user wants them. */
  private static Periodic none(String name) {
    return new Periodic(
        PeriodMode.OFF,
        "journal",
        name + ".org",
        List.of("#+title: " + name),
        "journal.org",
        List.of());
  }

  public NotePreferences {
    roots = List.copyOf(roots);
    newNoteTemplate = List.copyOf(newNoteTemplate);
    kinds = List.copyOf(kinds);
  }

  /** Returns what a new note of no kind is. It has no name. */
  public Kind plain() {
    return new Kind("", "", fileName, newNoteTemplate);
  }

  /**
   * An item of {@code notes.kind}.
   *
   * @param directory where its notes are, relative to a folder of notes and never outside it; empty
   *     for that folder itself
   * @param fileName the name of the file, as {@link NotePreferences#fileName}
   * @param template the first lines, as {@link NotePreferences#newNoteTemplate}
   */
  public record Kind(String name, String directory, String fileName, List<String> template) {
    public Kind {
      template = List.copyOf(template);
    }
  }

  /** Returns the preferences for the notes of a period. */
  public Periodic of(NotePeriod period) {
    return switch (period) {
      case WEEK -> weekly;
      case MONTH -> monthly;
      case YEAR -> yearly;
    };
  }

  /** What is between the words of the name of a file. */
  public enum SlugSeparator implements PreferenceWord {
    HYPHEN("-"),
    UNDERSCORE("_");

    private final String word;

    SlugSeparator(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Where something goes in the file of a day. */
  public enum EntryUnder implements PreferenceWord {
    /** At its end, as a heading of the first level. */
    FILE("file"),
    /** As the last child of the first heading, which is that of the day. */
    FIRST_HEADING("first-heading");

    private final String word;

    EntryUnder(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Where the note of a week, a month or a year is. */
  public enum PeriodMode implements PreferenceWord {
    FILE("file"),
    DATETREE("datetree"),
    OFF("off");

    private final String word;

    PeriodMode(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /**
   * Sections {@code notes.weekly}, {@code notes.monthly} and {@code notes.yearly}.
   *
   * @param directory where the files of {@link PeriodMode#FILE} are
   * @param fileName their name; the placeholders are those of the first day of the period
   * @param template the first lines of a new one, with {@link Placeholders#OF_LINES}
   * @param datetreeFile the file of {@link PeriodMode#DATETREE}
   * @param alsoNamed other names that a file which is there may have
   */
  public record Periodic(
      PeriodMode mode,
      String directory,
      String fileName,
      List<String> template,
      String datetreeFile,
      List<String> alsoNamed) {
    public Periodic {
      template = List.copyOf(template);
      alsoNamed = List.copyOf(alsoNamed);
    }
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

  /** Whether a task without date that is in the note of a day belongs to this day. */
  public enum DayTasks implements PreferenceWord {
    /** No, as in Org. */
    OFF("off"),
    /** The commands that make it a task write {@code SCHEDULED} for the day. */
    SCHEDULE("schedule"),
    /** The agenda lists it on the day as long as it is open. Nothing is written. */
    SHOW("show");

    private final String word;

    DayTasks(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Whether the open tasks that are left in the notes of earlier days are looked for. */
  public enum CarryOver implements PreferenceWord {
    /** The journal lists them on today and can move them there. Nothing moves by itself. */
    OFFER("offer"),
    OFF("off");

    private final String word;

    CarryOver(String word) {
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
   * @param template the first lines of a new one, with {@link Placeholders#OF_LINES}
   * @param datetreeFile the file of {@link DailyMode#DATETREE}
   * @param alsoNamed other names that a file which is there may have, with the same placeholders
   * @param entry the heading that is added to a note, with {@link Placeholders#OF_ENTRIES}
   * @param entryUnder where it goes in a file; in a date tree it goes under its day
   * @param previewLines how many lines of the note of a day are shown beside the agenda of the day
   * @param carryOverDays how many days before today have the notes that {@link #carryOver} means,
   *     at least 1
   * @param properties the keys of the {@linkplain Preferences#properties typed properties} that are
   *     shown at the head of a day, in this order, as {@code notes.daily.properties} writes them:
   *     the letter case may be another one than that of the declaration. Each is there once
   */
  public record Daily(
      DailyMode mode,
      String directory,
      String fileName,
      List<String> template,
      String datetreeFile,
      List<String> alsoNamed,
      String entry,
      EntryUnder entryUnder,
      DayTasks tasks,
      int previewLines,
      CarryOver carryOver,
      int carryOverDays,
      List<String> properties) {
    public Daily {
      template = List.copyOf(template);
      alsoNamed = List.copyOf(alsoNamed);
      properties = List.copyOf(properties);
    }
  }
}
