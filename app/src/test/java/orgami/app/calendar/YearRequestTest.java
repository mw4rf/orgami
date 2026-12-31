package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.model.Filter;
import orgami.app.model.TagFilter;
import orgami.app.testing.SampleAgenda;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.WorkspaceAgenda;

/** How many entries the days of a year have. */
class YearRequestTest {
  private static final Year YEAR = Year.of(2026);

  static YearModel demo(Year year) {
    return model(
        SampleGrid.demoFile(),
        SampleGrid.demoPreferences(),
        year,
        SampleGrid.DEMO_TODAY,
        Filter.NONE);
  }

  static YearModel model(String text, Year year, DayOfWeek weekStart, LocalDate today) {
    Preferences preferences = SampleMonth.weeksFrom(weekStart);
    return model(SampleAgenda.outline(preferences, text), preferences, year, today, Filter.NONE);
  }

  static YearModel model(
      FileOutline file, Preferences preferences, Year year, LocalDate today, Filter filter) {
    AgendaSource agenda = WorkspaceAgenda.of(List.of(file), preferences.agenda());
    return evaluate(new YearRequest(year, filter, preferences, List.of(file), agenda, today));
  }

  private static YearModel evaluate(YearRequest request) {
    return CompletableFuture.supplyAsync(request::evaluate).join();
  }

  /** Asks the engine again for each single day. */
  private static int assertIsTheAgenda(YearModel model, FileOutline file, Preferences with) {
    int sum = 0;
    for (LocalDate day = model.year().atDay(1); model.contains(day); day = day.plusDays(1)) {
      int expected = SampleMonth.agendaOf(file, with.agenda(), day, model.today()).size();
      assertEquals(expected, model.count(day), "on " + day);
      sum += expected;
    }
    return sum;
  }

  @Test
  void theDemoYearHasTheCountsOfTheAgenda() {
    Preferences preferences = SampleGrid.demoPreferences();
    FileOutline file = SampleGrid.demoFile();
    int sum =
        assertIsTheAgenda(
            model(file, preferences, YEAR, SampleGrid.DEMO_TODAY, Filter.NONE), file, preferences);

    assertTrue(sum > 20, sum + " lines");
  }

  @Test
  void repeatsRangesAndRemindersAreCountedAsTheAgendaDoes() {
    Preferences preferences = Preferences.DEFAULTS;
    FileOutline file = SampleAgenda.outline(preferences, SampleMonth.REPEATERS);
    LocalDate today = LocalDate.of(2026, 3, 11);
    YearModel model = model(file, preferences, YEAR, today, Filter.NONE);

    assertTrue(assertIsTheAgenda(model, file, preferences) > 300);
    // The night, what is done and the daily repeat; neither what is only late nor the diary.
    assertEquals(3, model.count(today));
    // The trip has five days, two of them in April.
    assertEquals(5, model.count(LocalDate.of(2026, 3, 31)));
  }

  /** The year says how many entries the month shows. */
  @Test
  void theYearAndItsMonthsAgree() {
    LocalDate today = LocalDate.of(2026, 3, 11);
    YearModel year = model(SampleMonth.REPEATERS, YEAR, DayOfWeek.MONDAY, today);
    for (int i = 1; i <= 12; i++) {
      MonthGridModel month =
          SampleMonth.model(SampleMonth.REPEATERS, YearMonth.of(2026, i), DayOfWeek.MONDAY, today);
      month.days().stream()
          .filter(day -> year.contains(day.date()))
          .forEach(day -> assertEquals(day.items().size(), year.count(day.date())));
    }
  }

  @Test
  void theAgendaIsAskedOnceForTheWholeYear() {
    List<String> asked = new ArrayList<>();
    FileOutline file = SampleAgenda.outline(Preferences.DEFAULTS, "* Nothing\n");
    AgendaSource agenda =
        (_, first, last, _) -> {
          asked.add(first + " " + last);
          return List.of();
        };

    evaluate(
        new YearRequest(
            YEAR, Filter.NONE, Preferences.DEFAULTS, List.of(file), agenda, SampleAgenda.TODAY));

    assertEquals(List.of("2026-01-01 2026-12-31"), asked);
  }

  @Test
  void datesOfTheDiaryAndHolidaysCountOnTheirDays() {
    Preferences preferences =
        SampleMonth.preferences(
            """
            [[agenda.holiday]]
            name = "Midsummer"
            date = "06-24"
            [[agenda.holiday]]
            name = "Second Thursday"
            float = { month = 6, weekday = "thursday", rank = 2 }
            [[agenda.holiday]]
            name = "Again"
            date = "06-24"
            """);
    FileOutline file =
        SampleAgenda.outline(
            preferences,
            "* One :a:\n<%%(diary-float t 4 2)>\n* Two\n%%(diary-date 6 '(11 24) t) Text\n"
                + "* Unread\n<%%(my-days)>\n");
    YearModel model = model(file, preferences, YEAR, SampleAgenda.TODAY, Filter.NONE);

    assertEquals(12 + 2, model.counts().stream().mapToInt(count -> count).sum());
    LocalDate thursday = LocalDate.of(2026, 6, 11);
    assertEquals(2, model.count(thursday));
    assertEquals(List.of("Second Thursday"), model.holidays(thursday));
    LocalDate midsummer = LocalDate.of(2026, 6, 24);
    assertEquals(1, model.count(midsummer));
    assertEquals(List.of("Midsummer", "Again"), model.holidays(midsummer));
    assertEquals(model.density(3), model.density(midsummer));
    assertEquals(List.of(), model.holidays(LocalDate.of(2026, 7, 9)));
    assertIsTheAgenda(model, file, preferences);
    // As in the other calendars, a filter leaves the holidays.
    YearModel filtered =
        model(
            file,
            preferences,
            YEAR,
            SampleAgenda.TODAY,
            Filter.NONE.with(new TagFilter(false, List.of("a"), List.of())));
    assertEquals(1, filtered.count(thursday));
    assertEquals(model.holidays(), filtered.holidays());
  }

  @Test
  void aLeapYearHasOneDayMore() {
    LocalDate day = LocalDate.of(2028, 2, 29);
    YearModel model = model("* a\n" + stamp(day, "") + "\n", Year.of(2028), DayOfWeek.MONDAY, day);

    assertEquals(366, model.counts().size());
    assertEquals(1, model.count(day));
    assertEquals(1, model.counts().stream().mapToInt(count -> count).sum());
    assertTrue(model.contains(LocalDate.of(2028, 12, 31)));
    assertFalse(model.contains(LocalDate.of(2029, 1, 1)));
  }

  @Test
  void theFilterOfTheSidebarApplies() {
    LocalDate day = LocalDate.of(2026, 5, 5);
    String text = "* One :a:\n" + stamp(day, "") + "\n* Two :b:\n" + stamp(day, "09:00") + "\n";
    YearModel model =
        model(
            SampleAgenda.outline(Preferences.DEFAULTS, text),
            Preferences.DEFAULTS,
            YEAR,
            SampleAgenda.TODAY,
            Filter.NONE.with(TagFilter.NONE.after(TagFilter.Step.ADD, "a")));

    assertEquals(1, model.count(day));
  }

  @ParameterizedTest
  @CsvSource({"0, 0", "1, 1", "2, 2", "3, 2", "4, 3", "6, 3", "7, 4", "500, 4"})
  void theDensityHasAFewSteps(int count, int density) {
    assertEquals(density, YearModel.EMPTY.density(count));
  }

  /** Durations are printed for the report. */
  @Test
  void theTimeOfARequest() {
    Preferences preferences = SampleGrid.demoPreferences();
    FileOutline demo = SampleGrid.demoFile();
    FileOutline busy =
        SampleAgenda.outline(
            preferences, SampleMonth.REPEATERS + SampleAgenda.synthetic(preferences, 5000));
    for (FileOutline file : List.of(demo, busy)) {
      AgendaSource agenda = WorkspaceAgenda.of(List.of(file), preferences.agenda());
      YearRequest request =
          new YearRequest(
              YEAR, Filter.NONE, preferences, List.of(file), agenda, SampleGrid.DEMO_TODAY);
      long[] times = new long[60];
      for (int i = 0; i < times.length; i++) {
        long start = System.nanoTime();
        evaluate(request);
        times[i] = System.nanoTime() - start;
      }
      long first = times[0];
      Arrays.sort(times);
      System.out.printf(
          Locale.ROOT,
          "YearView: a request on %d entries, first %.1f ms, median %.2f ms, longest %.1f ms%n",
          file.entries().size(),
          first / 1e6,
          times[30] / 1e6,
          times[59] / 1e6);
      assertEquals(365, evaluate(request).counts().size());
    }
  }
}
