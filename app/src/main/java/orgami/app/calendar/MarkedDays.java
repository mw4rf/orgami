package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;
import orgami.app.model.DayMarks;
import orgami.app.model.Filter;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.SidebarPreferences.MonthMark;

/** The days that have something in the calendar, and those that have a note, for small days. */
public final class MarkedDays {
  private MarkedDays() {}

  /**
   * Returns the marks of some days, the first and the last one included. Without notes of days in
   * the preferences no day has one.
   *
   * @param closed whether the entries closed on a day count, as in the calendar
   * @param wanted the marks to look for; there is none of another kind
   */
  public static DayMarks marks(
      LocalDate first,
      LocalDate last,
      Filter filter,
      SessionState state,
      boolean closed,
      Set<MonthMark> wanted) {
    return new DayMarks(
        wanted.contains(MonthMark.ENTRIES) ? between(first, last, filter, state, closed) : Set.of(),
        !filter.isEmpty(),
        closed,
        wanted.contains(MonthMark.NOTES)
            ? new NoteWriter(state.preferences(), () -> "none")
                .days(state.content().index(), state.content().roots(), first, last)
            : Set.of());
  }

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
