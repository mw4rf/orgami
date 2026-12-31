package orgami.app.calendar;

import java.time.LocalDate;
import java.time.Year;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import orgami.app.model.Filter;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Holiday;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;

/**
 * Asks for the number of entries of each day of a year: that of the lines that a {@link
 * MonthGridRequest} puts on the day, and for the holidays of the preferences, which no filter
 * leaves out. The agenda of the engine is asked once, for the whole year.
 *
 * @param files those that contribute to calendars, in the order of the workspace
 * @param closed whether the entries closed on a day are there too, as the log of Emacs shows them
 */
public record YearRequest(
    Year year,
    Filter filter,
    Preferences preferences,
    List<FileOutline> files,
    AgendaSource agenda,
    LocalDate today,
    boolean closed) {
  public YearRequest {
    files = List.copyOf(files);
  }

  /** Asks without the entries closed on the days. */
  public YearRequest(
      Year year,
      Filter filter,
      Preferences preferences,
      List<FileOutline> files,
      AgendaSource agenda,
      LocalDate today) {
    this(year, filter, preferences, files, agenda, today, false);
  }

  /** Asks for the same days with the entries closed on them, or without. */
  public YearRequest withClosed(boolean value) {
    return new YearRequest(year, filter, preferences, files, agenda, today, value);
  }

  /** Asks for a year of what a session has open. */
  public static YearRequest of(Year year, Filter filter, SessionState state) {
    return new YearRequest(
        year,
        filter,
        state.preferences(),
        state.content().listedFiles(),
        state.content().agenda(),
        state.today());
  }

  /** Counts the lines. Not on the JavaFX Application Thread. */
  public YearModel evaluate() {
    Background.requireBackground();
    LocalDate first = year.atDay(1);
    LocalDate last = year.atDay(year.length());
    Integer[] counts = new Integer[year.length()];
    Arrays.fill(counts, 0);
    for (AgendaItem line :
        CalendarItems.reasons(
            CalendarItems.ask(first, last, filter, preferences, files, agenda, today, closed))) {
      if (CalendarItems.isOnItsDay(line, closed)) {
        counts[line.day().orElseThrow().getDayOfYear() - 1]++;
      }
    }
    Map<LocalDate, List<String>> holidays = new HashMap<>();
    for (Holiday holiday : preferences.agenda().holidays()) {
      for (LocalDate day : holiday.between(first, last)) {
        holidays.computeIfAbsent(day, _ -> new ArrayList<>()).add(holiday.name());
      }
    }
    return new YearModel(
        year,
        List.of(counts),
        holidays,
        preferences.agenda().weekStart(),
        today,
        preferences.calendar().year().steps(),
        preferences.calendar().shadedDays());
  }

  /** Describes the period only. */
  @Override
  public String toString() {
    return "YearRequest[year=" + year + "]";
  }
}
