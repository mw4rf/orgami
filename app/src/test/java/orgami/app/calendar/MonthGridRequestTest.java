package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;
import static orgami.app.calendar.SampleMonth.MARCH;
import static orgami.app.calendar.SampleMonth.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.testing.SampleAgenda;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;

/** What is on the days of a month. */
class MonthGridRequestTest {
  /** The entries of a day in short. */
  private static String text(MonthGridModel model, LocalDate day) {
    return String.join(
        ", ",
        model.days().get(model.indexOf(day)).items().stream()
            .map(item -> (item.time() + " " + item.row().plainTitle()).strip())
            .toList());
  }

  private static void assertIsTheAgenda(MonthGridModel model, FileOutline file, Preferences with) {
    for (MonthDay day : model.days()) {
      assertEquals(
          SampleMonth.agendaOf(file, with.agenda(), day.date(), model.today()),
          day.items().stream().map(GridItem::reason).toList(),
          "on " + day.date());
    }
  }

  @Test
  void everyDayHasWhatTheAgendaGivesInItsOrder() {
    Preferences preferences = SampleGrid.demoPreferences();
    FileOutline file = SampleGrid.demoFile();
    int seen = 0;
    for (int month = 1; month <= 12; month++) {
      MonthGridModel model = SampleMonth.demo(file, YearMonth.of(2026, month));
      assertIsTheAgenda(model, file, preferences);
      seen += model.days().stream().mapToInt(day -> day.items().size()).sum();
    }
    assertTrue(seen > 20, seen + " items");
  }

  /** Today is in the month, so that there are reminders to leave out; the log is on. */
  @Test
  void repeatsAndRangesAreThoseOfTheAgenda() {
    LocalDate today = LocalDate.of(2026, 3, 11);
    Preferences logged =
        new PreferencesReader()
            .read("[agenda]\nlog_mode = [\"closed\", \"clock\", \"state\"]\n")
            .preferences();
    assertEquals(3, logged.agenda().logMode().size());
    FileOutline file = SampleAgenda.outline(logged, SampleMonth.REPEATERS);
    MonthGridModel model =
        SampleMonth.model(file, logged, MARCH, today, Filter.NONE, Language.ENGLISH);

    assertIsTheAgenda(model, file, logged);
    assertEquals("6:30 2/2 Night, Over", text(model, today));
    // As in Emacs, a repeat that is due has a reminder today, and is on its days from tomorrow on.
    assertEquals(
        "8:30 Daily, 10:00 Monthly, Every third day, Weekly, 3/5 Trip",
        text(model, MONDAY.plusDays(29)));
  }

  @ParameterizedTest
  @CsvSource({
    "2026-03, MONDAY, 2026-02-23",
    "2026-03, SUNDAY, 2026-03-01",
    // Four weeks exactly, and a month that needs six.
    "2027-02, MONDAY, 2027-02-01",
    "2026-08, MONDAY, 2026-07-27",
    "2026-08, SUNDAY, 2026-07-26",
    "2026-12, SATURDAY, 2026-11-28"
  })
  void aMonthIsSixWeeksFromTheFirstDayOfTheSettings(
      YearMonth month, DayOfWeek weekStart, LocalDate first) {
    MonthGridModel model = model("* Nothing\n", month, weekStart, SampleAgenda.TODAY);

    assertEquals(
        IntStream.range(0, 42).mapToObj(first::plusDays).toList(),
        model.days().stream().map(MonthDay::date).toList());
    assertTrue(model.indexOf(month.atDay(1)) < 7);
    assertTrue(model.indexOf(month.atEndOfMonth()) >= 0);
    assertEquals(-1, model.indexOf(first.minusDays(1)));
    assertEquals(-1, model.indexOf(first.plusDays(42)));
  }

  @Test
  void aWeekHasItsIsoNumber() {
    assertEquals(10, MonthGridModel.weekNumber(MONDAY));
    assertEquals(53, MonthGridModel.weekNumber(LocalDate.of(2026, 12, 28)));
    assertEquals(1, MonthGridModel.weekNumber(LocalDate.of(2025, 12, 29)));
  }

  /**
   * The seven days from any day on share more days with the week of the number than with another.
   */
  @ParameterizedTest
  @EnumSource
  void aWeekThatStartsOnAnotherDayHasTheNumberOfMostOfItsDays(DayOfWeek weekStart) {
    LocalDate first = LocalDate.of(2026, 12, 21).plusDays(weekStart.ordinal());
    for (int week = 0; week < 5; week++) {
      LocalDate from = first.plusWeeks(week);
      long same =
          IntStream.range(0, 7)
              .mapToObj(from::plusDays)
              .filter(day ->
                  day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR) == MonthGridModel.weekNumber(from))
              .count();
      assertTrue(same >= 4, same + " days");
    }
  }

  @Test
  void aChipSaysWhenItStartsAndTheDescriptionSaysEverything() {
    String text =
        "* TODO [#A] Meeting :tag:\n"
            + stamp(MONDAY, "09:00-10:30")
            + "\n* TODO Due\nDEADLINE: "
            + stamp(MONDAY, "12:00")
            + "\n* Whole\n"
            + stamp(MONDAY, "")
            + "\n* Trip\n"
            + stamp(MONDAY, "14:00")
            + "--"
            + stamp(MONDAY.plusDays(2), "11:00")
            + "\n";
    MonthGridModel model = model(text, MARCH);

    assertEquals("9:00 Meeting, 12:00 Due, 14:00 1/3 Trip, Whole", text(model, MONDAY));
    assertEquals("2/3 Trip", text(model, MONDAY.plusDays(1)));
    assertEquals("11:00 3/3 Trip", text(model, MONDAY.plusDays(2)));
    assertEquals(
        List.of(
            "TODO, A, Meeting, Monday 2 March 2026, 9:00–10:30, tag, demo",
            "TODO, Due, deadline, Monday 2 March 2026, 12:00, demo",
            "Trip, Monday 2 March 2026, 14:00 1/3, demo",
            "Whole, all day, Monday 2 March 2026, demo"),
        model.days().get(model.indexOf(MONDAY)).items().stream()
            .map(GridItem::description)
            .toList());
  }

  @Test
  void theFilterOfTheSidebarApplies() {
    String text =
        "* One :a:\n" + stamp(MONDAY, "") + "\n* Two :b:\n" + stamp(MONDAY, "09:00") + "\n";
    MonthGridModel model =
        SampleMonth.model(
            SampleAgenda.outline(Preferences.DEFAULTS, text),
            Preferences.DEFAULTS,
            MARCH,
            SampleAgenda.TODAY,
            new Filter(Optional.empty(), List.of("a")),
            Language.ENGLISH);

    assertEquals("One", text(model, MONDAY));
    assertEquals(1, model.rows().rows());
  }

  @Test
  void theDescriptionOfARepeatNamesItsDate() {
    MonthGridModel model = model("* Title\n<2026-03-02 Mon 09:00 +1d>\n", MARCH);

    assertEquals(
        List.of(
            "Title, Monday 2 March 2026, 9:00, demo",
            "Title, Tuesday 3 March 2026, 9:00, repeat of Monday 2 March 2026, demo"),
        Stream.of(MONDAY, MONDAY.plusDays(1))
            .map(day -> model.days().get(model.indexOf(day)).items().getFirst().description())
            .toList());
  }

  @Test
  void descriptionsForTheLogHaveNoText() {
    String log =
        model("* TODO Secretword :secrettag:\n" + stamp(MONDAY, "09:00") + "\n", MARCH).toString();

    assertFalse(log.toLowerCase(Locale.ROOT).contains("secret"));
    assertTrue(log.contains("GridItem[0, "));
  }
}
