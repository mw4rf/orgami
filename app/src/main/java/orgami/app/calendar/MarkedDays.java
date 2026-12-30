package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;
import orgami.app.model.Filter;
import orgami.app.session.SessionState;
import orgami.app.work.Background;

/** The days that have something in the calendar, for the month of the sidebar. */
public final class MarkedDays {
  private MarkedDays() {}

  /**
   * Returns the days that have a line in the agenda, today also for a reminder.
   *
   * @param closed whether the entries closed on a day count, as in the calendar
   */
  public static Set<LocalDate> between(
      LocalDate first, LocalDate last, Filter filter, SessionState state, boolean closed) {
    Background.requireBackground();
    return CalendarItems.reasons(
            CalendarItems.ask(
                first,
                last,
                filter,
                state.preferences(),
                state.content().listedFiles(),
                state.content().agenda(),
                state.today(),
                closed))
        .stream()
        .flatMap(line -> line.day().stream())
        .collect(Collectors.toSet());
  }
}
