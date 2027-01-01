package orgami.engine.preferences;

import java.util.List;
import java.util.Optional;

/**
 * Section {@code ui.journal}: the days of the journal.
 *
 * @param parts what a day lists, in this order, each at most once and at least one. Every {@link
 *     Section} that the user has declared is there: one that {@code ui.journal.parts} does not name
 *     comes after the others
 * @param lineDetail what is under the title of a line that has a time
 * @param underWay the query of the entries that are under way whatever their dates, which can be
 *     parsed; nothing, as Org has no state for work in progress
 * @param scheduledBeforeDeadline where an open entry is whose scheduled date is past and whose
 *     deadline is to come
 * @param done what {@link NamedPart#DONE} lists, each at most once; nothing for no such part
 * @param linked what is listed under the note as linked to the day, each at most once; {@link
 *     Linked#CHANGES} has a list of its own there, which the default leaves out
 * @param onThisDay whether the notes of the same day of earlier years are listed under the note
 * @param streamOrder the order of the days in a row
 */
public record JournalPreferences(
    List<Part> parts,
    LineDetail lineDetail,
    Optional<String> underWay,
    ScheduledBeforeDeadline scheduledBeforeDeadline,
    List<Done> done,
    List<Linked> linked,
    boolean onThisDay,
    StreamOrder streamOrder) {
  public static final JournalPreferences DEFAULTS =
      new JournalPreferences(
          List.of(
              NamedPart.SCHEDULE,
              NamedPart.TO_DO,
              NamedPart.LATE,
              NamedPart.DEADLINES,
              NamedPart.UNDER_WAY,
              NamedPart.EARLIER_NOTES,
              NamedPart.HABITS,
              NamedPart.DONE),
          LineDetail.PLACE,
          Optional.empty(),
          ScheduledBeforeDeadline.UNDER_WAY,
          List.of(Done.values()),
          List.of(Linked.LINKS, Linked.DATES, Linked.MENTIONS),
          true,
          StreamOrder.NEWEST_FIRST);

  public JournalPreferences {
    parts = List.copyOf(parts);
    done = List.copyOf(done);
    linked = List.copyOf(linked);
  }

  /** Returns the parts that the user has declared, in the order in which a day lists them. */
  public List<Section> sections() {
    return parts.stream().filter(Section.class::isInstance).map(Section.class::cast).toList();
  }

  /**
   * A part of the list of a day: one of orgami or one of the user. Its word is what {@code
   * ui.journal.parts} names it by; no two parts have the same one.
   */
  public sealed interface Part extends PreferenceWord {}

  /** A part that is there without being declared. */
  public enum NamedPart implements Part {
    /** What has a time, and the events. */
    SCHEDULE("schedule"),
    /** What has its date on the day and no time. */
    TO_DO("to-do"),
    /** On today only: what was scheduled or due before and is open. */
    LATE("late"),
    /** On today only: the deadlines to come that are announced. */
    DEADLINES("deadlines"),
    /** On today only: what goes on for several days, the clocks that run, {@link #underWay}. */
    UNDER_WAY("under-way"),
    /** On today only: the open tasks that are left in the notes of earlier days. */
    EARLIER_NOTES("earlier-notes"),
    HABITS("habits"),
    /** What was closed, clocked, changed or noted on the day, see {@link #done}. */
    DONE("done"),
    /** The reminders of the system of the day; not in the default list. They are no entries. */
    SYSTEM_REMINDERS("system_reminders");

    private final String word;

    NamedPart(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /**
   * An item of {@code ui.journal.section}: a part that the user has declared.
   *
   * @param name not blank, not the word of a {@link NamedPart}, and unique among the sections
   * @param query the entries that it lists; it can be parsed
   */
  public record Section(String name, String query, On on) implements Part {
    @Override
    public String word() {
      return name;
    }
  }

  /** The days that have a part of the user. */
  public enum On implements PreferenceWord {
    TODAY("today"),
    EVERY_DAY("every-day");

    private final String word;

    On(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What is under the title of a line. */
  public enum LineDetail implements PreferenceWord {
    /** The heading above, or else the category. */
    PLACE("place"),
    CATEGORY("category"),
    NONE("none");

    private final String word;

    LineDetail(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** Where an open entry is between its scheduled date and its deadline. */
  public enum ScheduledBeforeDeadline implements PreferenceWord {
    UNDER_WAY("under-way"),
    /** With what is late, as in the lists of days and in Org. */
    LATE("late");

    private final String word;

    ScheduledBeforeDeadline(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** A record of something done on a day. */
  public enum Done implements PreferenceWord {
    /** The entry was closed. */
    CLOSED("closed"),
    /** Time was clocked on it. */
    CLOCK("clock"),
    /** Its state changed. */
    STATE("state"),
    /** A note was added to its logbook. */
    NOTE("note");

    private final String word;

    Done(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** What makes something linked to a day. */
  public enum Linked implements PreferenceWord {
    /** A link to the note of the day. */
    LINKS("links"),
    /** An inactive date of the day in the text. */
    DATES("dates"),
    /** The name of the note without a link. */
    MENTIONS("mentions"),
    /** A commit of the day: the notes that it changed and the entries that were done. */
    CHANGES("changes");

    private final String word;

    Linked(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }

  /** The order of the days in a row. */
  public enum StreamOrder implements PreferenceWord {
    NEWEST_FIRST("newest-first"),
    OLDEST_FIRST("oldest-first");

    private final String word;

    StreamOrder(String word) {
      this.word = word;
    }

    @Override
    public String word() {
      return word;
    }
  }
}
