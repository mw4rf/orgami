package orgami.app.calendar;

import static orgami.app.calendar.SampleGrid.stamp;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.testing.SampleAgenda;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.WorkspaceAgenda;

/** Models of the month, made from texts as the application makes them from files. */
final class SampleMonth {
  static final YearMonth MARCH = YearMonth.of(2026, 3);

  /** Dates of every kind, with repeats, ranges and what the calendar leaves out. */
  static final String REPEATERS =
      """
      * TODO Daily
      SCHEDULED: <2026-01-05 Mon 08:30 +1d>
      * TODO Weekly
      DEADLINE: <2026-02-03 Tue +1w -3d>
      * Monthly
      <2026-01-31 Sat 10:00-11:00 +1m>
      * Yearly
      <2025-06-15 Sun +1y>
      * TODO Every third day
      SCHEDULED: <2026-03-01 Sun .+3d>
      * Trip
      <2026-03-29 Sun>--<2026-04-02 Thu>
      * Night
      <2026-03-10 Tue 21:00>--<2026-03-11 Wed 06:30>
      * TODO Late
      SCHEDULED: <2026-03-02 Mon>
      * TODO Overdue
      DEADLINE: <2026-03-03 Tue>
      * DONE Over
      CLOSED: [2026-03-11 Wed 10:00] SCHEDULED: <2026-03-11 Wed>
      :LOGBOOK:
      CLOCK: [2026-03-11 Wed 09:00]--[2026-03-11 Wed 10:00] =>  1:00
      :END:
      * Diary
      <%%(diary-float t 4 2)>
      """;

  private SampleMonth() {}

  /** The file is the one the caller goes on with: entries of two readings are not equal. */
  static MonthGridModel demo(FileOutline file, YearMonth month) {
    return model(
        file,
        SampleGrid.demoPreferences(),
        month,
        SampleGrid.DEMO_TODAY,
        Filter.NONE,
        Language.ENGLISH);
  }

  static MonthGridModel demo(YearMonth month, Language language) {
    return model(
        SampleGrid.demoFile(),
        SampleGrid.demoPreferences(),
        month,
        SampleGrid.DEMO_TODAY,
        Filter.NONE,
        language);
  }

  /** Reads a text with the default preferences. */
  static MonthGridModel model(String text, YearMonth month) {
    return model(text, month, DayOfWeek.MONDAY, SampleAgenda.TODAY);
  }

  static MonthGridModel model(String text, YearMonth month, DayOfWeek weekStart, LocalDate today) {
    Preferences preferences = weeksFrom(weekStart);
    return model(
        SampleAgenda.outline(preferences, text),
        preferences,
        month,
        today,
        Filter.NONE,
        Language.ENGLISH);
  }

  static Preferences weeksFrom(DayOfWeek day) {
    return preferences("[agenda]\nweek_start = \"" + day.name().toLowerCase(Locale.ROOT) + "\"\n");
  }

  /** Reads preferences, which have to be right. */
  static Preferences preferences(String text) {
    return new PreferencesReader().read(text).preferences();
  }

  static MonthGridModel model(
      FileOutline file,
      Preferences preferences,
      YearMonth month,
      LocalDate today,
      Filter filter,
      Language language) {
    List<FileOutline> files = List.of(file);
    MonthGridRequest request =
        new MonthGridRequest(
            month,
            filter,
            preferences,
            files,
            WorkspaceAgenda.of(files, preferences.agenda()),
            today);
    return CompletableFuture.supplyAsync(
            () -> request.evaluate(Messages.load(language), EntryColors.byCategory()))
        .join();
  }

  /** The rule of the calendar: the reminders stay out, except those of a repeat due today. */
  static boolean isInCalendar(AgendaItem item) {
    return switch (item.kind()) {
      case SCHEDULED, DEADLINE, TIMESTAMP, RANGE, SEXP -> true;
      default -> item.due().isPresent();
    };
  }

  /**
   * Asks the engine for one day, and leaves out what is not of this day. The order is that of the
   * agenda, but a repeat due today goes to its time, or to the end.
   */
  static List<AgendaItem> agendaOf(
      FileOutline file, AgendaPreferences preferences, LocalDate day, LocalDate today) {
    List<FileOutline> files = List.of(file);
    List<AgendaItem> all =
        WorkspaceAgenda.of(files, preferences).items(files, day, day, today).stream()
            .filter(item -> item.day().equals(Optional.of(day)))
            .filter(SampleMonth::isInCalendar)
            .toList();
    List<AgendaItem> found =
        new ArrayList<>(all.stream().filter(item -> item.due().isEmpty()).toList());
    for (AgendaItem item : all) {
      if (item.due().isPresent()) {
        int start = minutes(item.due().get().time());
        int at = 0;
        while (at < found.size() && minutes(found.get(at)) <= start) {
          at++;
        }
        found.add(at, item);
      }
    }
    return found;
  }

  private static int minutes(AgendaItem item) {
    return minutes(item.due().isPresent() ? item.due().get().time() : item.time());
  }

  private static int minutes(Optional<TimeOfDay> time) {
    return time.map(found -> found.start().toMinutes()).orElse(Integer.MAX_VALUE);
  }

  /** Writes entries on the 42 days from a day on, of which one in five has no time. */
  static String entries(int entries, LocalDate first) {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < entries; i++) {
      LocalDate day = first.plusDays(i % 42);
      LocalTime start = LocalTime.of(6, 0).plusMinutes((i / 42 * 37L + i) % (16 * 60));
      text.append(i % 4 == 0 ? "* DONE " : "* TODO ").append("Entry ").append(i + 1);
      text.append(" with some more words\n");
      text.append(i % 7 == 0 ? "DEADLINE: " : "SCHEDULED: ");
      text.append(stamp(day, i % 5 == 0 ? "" : start.toString()));
      text.append("\n:PROPERTIES:\n:CATEGORY: Category ").append(i % 9).append("\n:END:\n");
    }
    return text.toString();
  }
}
