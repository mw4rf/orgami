package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import orgami.app.model.CalendarsShort;
import orgami.app.model.EntryMatches;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.RowIntent;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.theme.Tint;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.CalendarEntries;
import orgami.engine.preferences.CalendarEntries.Detail;
import orgami.engine.preferences.CalendarEntries.DoneLook;
import orgami.engine.preferences.CalendarGestures;
import orgami.engine.view.AgendaItem;

/**
 * An entry in the calendar because of one of its dates, with the texts that show it. The same entry
 * may be there several times. An entry that goes over midnight is one item on two days. Immutable;
 * two items are equal when they are the same object.
 *
 * <p>An event of the calendar of the system is an item too, to be placed like the others, but only
 * to be looked at: it has no {@link #row} and no {@link #reason}. So is a reminder of the system.
 */
public final class GridItem {
  /**
   * A reminder of the system on a day.
   *
   * @param late whether it is there because it is late, and not because it is due that day
   * @param calendar the first of the lists that have it, and how many more there are
   * @param calendars the names of all of them; empty if there is one
   */
  record Reminder(SystemReminder what, boolean late, CalendarsShort calendar, String calendars) {
    Reminder {
      Objects.requireNonNull(what);
      Objects.requireNonNull(calendar);
      Objects.requireNonNull(calendars);
    }

    /** Names no list. */
    @Override
    public String toString() {
      return "Reminder[" + what + ", late=" + late + "]";
    }
  }

  private final int rank;
  private final EntryRow row;
  private final AgendaItem reason;
  private final Tint tint;
  private final String time;
  private final String description;

  /** Null for all but an event. */
  private final SystemEvent event;

  /** Null for all but a reminder of the system. */
  private final Reminder reminder;

  /** Of an event or a reminder, the day that the item is about; null for an entry. */
  private final LocalDate day;

  private final String title;

  /** How the preferences have entries look. */
  private final CalendarEntries look;

  /** Whether the time is shown, which it is wherever it is about to change. */
  private final boolean showsTime;

  /** Makes the item of an entry that looks as the preferences have it by default. */
  GridItem(int rank, EntryRow row, AgendaItem reason, Tint tint, String time, String description) {
    this(rank, row, reason, tint, time, description, CalendarEntries.DEFAULTS);
  }

  /**
   * @param rank its place in the agenda of the days shown, which decides between items that have
   *     the same times
   * @param row the entry as a list shows it, which is also what an intent is about
   * @param reason the line of the agenda; of an entry that goes over midnight, the first one
   * @param tint the colour of the chip
   * @param time as shown, empty for the whole day
   * @param description the whole of it, for a screen reader
   * @param look how the preferences have entries look
   */
  GridItem(
      int rank,
      EntryRow row,
      AgendaItem reason,
      Tint tint,
      String time,
      String description,
      CalendarEntries look) {
    this(rank, row, reason, tint, time, description, look, look.shows(Detail.TIME));
  }

  private GridItem(
      int rank,
      EntryRow row,
      AgendaItem reason,
      Tint tint,
      String time,
      String description,
      CalendarEntries look,
      boolean showsTime) {
    this.rank = rank;
    this.row = Objects.requireNonNull(row);
    this.reason = Objects.requireNonNull(reason);
    this.tint = Objects.requireNonNull(tint);
    this.time = Objects.requireNonNull(time);
    this.description = Objects.requireNonNull(description);
    this.event = null;
    this.reminder = null;
    this.day = null;
    this.title = row.plainTitle();
    this.look = look;
    this.showsTime = showsTime;
  }

  /** Makes the item of an event on a day. */
  GridItem(
      int rank,
      SystemEvent event,
      LocalDate day,
      String title,
      Tint tint,
      String time,
      String description,
      CalendarEntries look) {
    this(
        rank,
        Objects.requireNonNull(event),
        null,
        day,
        title,
        tint,
        time,
        description,
        look,
        look.shows(Detail.TIME));
  }

  /**
   * Makes the item of a reminder of the system on a day.
   *
   * @param time since when it is late, if it is there for that
   */
  GridItem(
      int rank,
      Reminder reminder,
      LocalDate day,
      String title,
      Tint tint,
      String time,
      String description,
      CalendarEntries look) {
    this(
        rank,
        null,
        Objects.requireNonNull(reminder),
        day,
        title,
        tint,
        time,
        description,
        look,
        // The preferences say nothing of how late something is.
        look.shows(Detail.TIME) || reminder.late());
  }

  private GridItem(
      int rank,
      SystemEvent event,
      Reminder reminder,
      LocalDate day,
      String title,
      Tint tint,
      String time,
      String description,
      CalendarEntries look,
      boolean showsTime) {
    this.rank = rank;
    this.row = null;
    this.reason = null;
    this.tint = Objects.requireNonNull(tint);
    this.time = Objects.requireNonNull(time);
    this.description = Objects.requireNonNull(description);
    this.event = event;
    this.reminder = reminder;
    this.day = Objects.requireNonNull(day);
    this.title = Objects.requireNonNull(title);
    this.look = look;
    this.showsTime = showsTime;
  }

  private GridItem(Optional<EntryRow> row, String title, Tint tint, String time) {
    this.rank = 0;
    this.row = row.orElse(null);
    this.reason = null;
    this.tint = Objects.requireNonNull(tint);
    this.time = Objects.requireNonNull(time);
    this.description = time.isEmpty() ? title : title + ", " + time;
    this.event = null;
    this.reminder = null;
    this.day = null;
    this.title = Objects.requireNonNull(title);
    this.look = CalendarEntries.DEFAULTS;
    this.showsTime = true;
  }

  /**
   * Makes what is drawn of entries that come from a list and are in the calendar for no date yet.
   *
   * @param row the entry if there is one only
   */
  static GridItem coming(Optional<EntryRow> row, String title, Tint tint, String time) {
    return new GridItem(row, title, tint, time);
  }

  /** The event of the calendar of the system that this is, and no entry. */
  public Optional<SystemEvent> event() {
    return Optional.ofNullable(event);
  }

  /** The reminder of the system that this is, and no entry. */
  public Optional<SystemReminder> reminder() {
    return Optional.ofNullable(reminder).map(Reminder::what);
  }

  /** The reminder of the system that this is, with what its day adds to it. */
  Optional<Reminder> reminderOfDay() {
    return Optional.ofNullable(reminder);
  }

  /** Whether it is of another calendar, and so only to be looked at. */
  boolean isForeign() {
    return event != null || reminder != null;
  }

  /** Whether it is a reminder of the system that is there because it is late. */
  boolean isLate() {
    return reminder != null && reminder.late();
  }

  /** The entry; nothing for an event or a reminder of the system. */
  public Optional<EntryRow> entry() {
    return Optional.ofNullable(row);
  }

  public String title() {
    return title;
  }

  Optional<KeywordMark> keyword() {
    return entry().flatMap(EntryRow::keyword);
  }

  /** The keyword if the preferences want it in the calendar. */
  Optional<KeywordMark> shownKeyword() {
    return keyword().filter(_ -> look.shows(Detail.KEYWORD));
  }

  /** The time if the preferences want it in the calendar, or if it is about to change. */
  String shownTime() {
    return showsTime ? time : "";
  }

  boolean showsTime() {
    return showsTime;
  }

  /** How it differs from the others because the entry is finished; nothing if it does not. */
  Optional<DoneLook> doneLook() {
    return keyword().filter(KeywordMark::done).map(_ -> look.doneLook());
  }

  /** The day that the item is about, which for one that goes over midnight is the first one. */
  LocalDate day() {
    return isForeign() ? day : reason.day().orElseThrow();
  }

  /** What Enter or the pointer asks for: an entry is opened, anything else is only shown. */
  RowIntent open() {
    return isForeign() ? look() : new RowIntent.Open(row);
  }

  /** What the secondary button asks for: nothing can be done with an event but look at it. */
  RowIntent menu() {
    return isForeign() ? look() : new RowIntent.ShowMenu(row);
  }

  private RowIntent look() {
    return event != null
        ? new RowIntent.ShowEvent(event)
        : new RowIntent.ShowReminder(reminder.what());
  }

  /** How many clicks open it. An event is only shown, which one click always does. */
  int clicks(CalendarGestures gestures) {
    return isForeign() || gestures.openWith() == CalendarGestures.OpenWith.CLICK ? 1 : 2;
  }

  /** Returns what the same item is in a model made later; nothing if the entry is gone. */
  Optional<Predicate<GridItem>> later(EntryMatches matches) {
    return isForeign()
        ? Optional.of(
            item -> Objects.equals(event, item.event) && Objects.equals(reminder, item.reminder))
        : matches.now(row.entry()).map(GridItem::of);
  }

  /** Accepts the items of an entry. */
  static Predicate<GridItem> of(EntryInfo entry) {
    return item -> item.row != null && item.row.entry() == entry;
  }

  /** Accepts the items whose entry a condition accepts. */
  static Predicate<GridItem> of(Predicate<EntryRow> condition) {
    return item -> item.row != null && condition.test(item.row);
  }

  /** Whether another item is there for a date of the same kind. */
  boolean hasKindOf(GridItem other) {
    return reason == null || other.reason == null
        ? reason == other.reason
        : reason.kind() == other.reason.kind();
  }

  public int rank() {
    return rank;
  }

  /** The entry, for whoever knows that this is one. */
  public EntryRow row() {
    return Objects.requireNonNull(row);
  }

  /** Why an entry is there, for whoever knows that this is one. */
  public AgendaItem reason() {
    return Objects.requireNonNull(reason);
  }

  public Tint tint() {
    return tint;
  }

  public String time() {
    return time;
  }

  public String description() {
    return description;
  }

  /** Whether the day is a repeat of the date, which is written for another day. */
  boolean isRepeat() {
    return reason != null && CalendarItems.isRepeat(reason);
  }

  /** Whether it is pale: the task has to wait for another, or for a box. */
  boolean isBlocked() {
    return row != null && row.blocked();
  }

  boolean isDeadline() {
    return reason != null && CalendarItems.isDeadline(reason);
  }

  /** Whether it is there because the entry was closed on the day: a record, not a date. */
  boolean isClosed() {
    return reason != null && CalendarItems.isClosed(reason);
  }

  /** Whether it is there because it is in the note of the day: it has no date. */
  boolean isOfNote() {
    return reason != null && CalendarItems.isOfNote(reason);
  }

  /**
   * Returns the same item as it is drawn while it is moved, or beside its time, with another time.
   * Only a written date is moved, never a repeat or what is not an entry. That time is shown
   * whatever the preferences say.
   */
  GridItem at(String anotherTime) {
    return isForeign()
        ? new GridItem(
            rank, event, reminder, day, title, tint, anotherTime, description, look, true)
        : new GridItem(rank, row, reason, tint, anotherTime, description, look, true);
  }

  /** Whether a chip shows the same for both, although the entry may be another one. */
  boolean looksLike(GridItem other) {
    return other == this
        || title.equals(other.title)
            && (event == null) == (other.event == null)
            && hasSignOf(other)
            && keyword().equals(other.keyword())
            && isBlocked() == other.isBlocked()
            && tint.equals(other.tint)
            && time.equals(other.time)
            && look.equals(other.look)
            && showsTime == other.showsTime
            && description.equals(other.description);
  }

  private boolean hasSignOf(GridItem other) {
    return reminder == null || other.reminder == null
        ? reminder == other.reminder
        : reminder.late() == other.reminder.late()
            && reminder.what().done() == other.reminder.what().done();
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "GridItem["
        + rank
        + ", "
        + (event != null ? event : reminder != null ? reminder : reason)
        + "]";
  }
}
