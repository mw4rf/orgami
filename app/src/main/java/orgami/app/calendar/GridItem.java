package orgami.app.calendar;

import java.util.Objects;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.theme.Tint;
import orgami.engine.view.AgendaItem;

/**
 * An entry in the calendar because of one of its dates, with the texts that show it. The same entry
 * may be there several times. An entry that goes over midnight is one item on two days. Immutable;
 * two items are equal when they are the same object.
 */
public final class GridItem {
  private final int rank;
  private final EntryRow row;
  private final AgendaItem reason;
  private final boolean repeat;
  private final Tint tint;
  private final String time;
  private final String description;

  /**
   * @param rank its place in the agenda of the days shown, which decides between items that have
   *     the same times
   * @param row the entry as a list shows it, which is also what an intent is about
   * @param reason the line of the agenda; of an entry that goes over midnight, the first one
   * @param repeat whether the day is a repeat of the date written. The reason does not say it of a
   *     repeat of a late date that is due today, for which it is a reminder
   * @param tint the colour of the chip
   * @param time as shown, empty for the whole day
   * @param description the whole of it, for a screen reader
   */
  GridItem(
      int rank,
      EntryRow row,
      AgendaItem reason,
      boolean repeat,
      Tint tint,
      String time,
      String description) {
    this.rank = rank;
    this.row = Objects.requireNonNull(row);
    this.reason = Objects.requireNonNull(reason);
    this.repeat = repeat;
    this.tint = Objects.requireNonNull(tint);
    this.time = Objects.requireNonNull(time);
    this.description = Objects.requireNonNull(description);
  }

  public int rank() {
    return rank;
  }

  public EntryRow row() {
    return row;
  }

  public AgendaItem reason() {
    return reason;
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
    return repeat;
  }

  boolean isDeadline() {
    return CalendarItems.isDeadline(reason);
  }

  /** Returns the same item as it is drawn while it is moved, with another time. */
  GridItem at(String anotherTime) {
    return new GridItem(rank, row, reason, repeat, tint, anotherTime, description);
  }

  /** Whether a chip shows the same for both, although the entry may be another one. */
  boolean looksLike(GridItem other) {
    return other == this
        || row.plainTitle().equals(other.row.plainTitle())
            && row.keyword().equals(other.row.keyword())
            && tint.equals(other.tint)
            && time.equals(other.time)
            && description.equals(other.description);
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "GridItem[" + rank + ", " + reason + "]";
  }
}
