package orgami.app.calendar;

import java.time.LocalDate;
import java.util.List;
import orgami.app.model.AgendaList;

/**
 * What a time grid shows. Immutable, and made in the background by a {@link TimeGridRequest}.
 *
 * @param days consecutive ones; none before the first model is there
 * @param rows every entry of the days, for {@link orgami.app.model.EntryMatches#between}
 * @param hours of the preferences
 * @param today the day that is marked as such
 */
public record TimeGridModel(List<GridDay> days, AgendaList rows, Hours hours, LocalDate today) {
  /** A grid without a day. */
  public static final TimeGridModel EMPTY =
      new TimeGridModel(List.of(), AgendaList.EMPTY, new Hours(0, 24, 60), LocalDate.EPOCH);

  public TimeGridModel {
    days = List.copyOf(days);
  }

  /**
   * The hours of a day.
   *
   * @param start the first hour in sight when the grid opens
   * @param end the hour that ends the ordinary day; the grid has the others too, in another shade
   * @param defaultLength minutes given to a time without range
   */
  public record Hours(int start, int end, int defaultLength) {}
}
