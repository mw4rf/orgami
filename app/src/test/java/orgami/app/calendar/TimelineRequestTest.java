package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.stamp;
import static orgami.app.calendar.SampleTimeline.model;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.model.TagFilter;
import orgami.app.testing.SampleAgenda;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.view.AgendaItem;

/** What is on the days of a timeline. */
class TimelineRequestTest {
  private static final TimelinePeriod WEEK = new TimelinePeriod(MONDAY, MONDAY.plusDays(6));

  /** A day that the timeline leaves out has nothing in the agenda. */
  private static int assertIsTheAgenda(TimelineModel model, FileOutline file, Preferences with) {
    int seen = 0;
    TimelinePeriod period = model.period();
    for (LocalDate day = period.first(); period.contains(day); day = day.plusDays(1)) {
      List<AgendaItem> expected = SampleMonth.agendaOf(file, with.agenda(), day, model.today());
      int index = model.indexOf(day);
      assertEquals(!expected.isEmpty() || day.equals(model.today()), index >= 0, "on " + day);
      if (index >= 0) {
        assertEquals(
            expected,
            model.days().get(index).items().stream().map(GridItem::reason).toList(),
            "on " + day);
        seen += expected.size();
      }
    }
    return seen;
  }

  @Test
  void theDaysHaveWhatTheAgendaGivesInItsOrder() {
    Preferences demo = SampleGrid.demoPreferences();
    FileOutline file = SampleGrid.demoFile();
    TimelinePeriod year = new TimelinePeriod(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31));
    TimelineModel model =
        model(file, demo, year, SampleGrid.DEMO_TODAY, Filter.NONE, Language.ENGLISH);

    assertTrue(assertIsTheAgenda(model, file, demo) > 20);
  }

  /** Today has reminders, one of them of a repeat that is due; the preferences have the log on. */
  @Test
  void repeatsAndRangesAreThoseOfTheAgenda() {
    Preferences logged =
        new PreferencesReader()
            .read("[agenda]\nlog_mode = [\"closed\", \"clock\", \"state\"]\n")
            .preferences();
    FileOutline file = SampleAgenda.outline(logged, SampleMonth.REPEATERS);
    LocalDate today = LocalDate.of(2026, 3, 11);
    TimelineModel model =
        model(file, logged, TimelinePeriod.around(today), today, Filter.NONE, Language.ENGLISH);

    assertTrue(assertIsTheAgenda(model, file, logged) > 80);
  }

  /** A habit that is on today before its date is no appointment of today, and cannot be moved. */
  @Test
  void aHabitIsInTheCalendarOnItsOwnDaysOnly() {
    String text =
        "* TODO a\nSCHEDULED: <2026-03-13 Fri 10:00 .+2d>\n:PROPERTIES:\n:STYLE: habit\n:END:\n";
    for (boolean every : List.of(false, true)) {
      Preferences preferences =
          new PreferencesReader()
              .read("[agenda.habit]\nshow_all_today = true\nonly_for_today = " + !every + "\n")
              .preferences();
      LocalDate today = LocalDate.of(2026, 3, 11);
      TimelineModel model =
          model(
              SampleAgenda.outline(preferences, text),
              preferences,
              new TimelinePeriod(today, today.plusDays(4)),
              today,
              Filter.NONE,
              Language.ENGLISH);

      assertEquals(
          every ? List.of(today.plusDays(2), today.plusDays(4)) : List.of(),
          model.days().stream()
              .filter(day -> !day.items().isEmpty())
              .map(TimelineDay::date)
              .toList());
    }
  }

  @Test
  void aTaskThatHasToWaitIsPaleOrLeftOut() {
    String text =
        "* TODO Waits\nSCHEDULED: "
            + stamp(MONDAY, "")
            + "\n** TODO Goes on\nSCHEDULED: "
            + stamp(MONDAY, "")
            + "\n";
    assertEquals(List.of("Waits: true", "Goes on: false"), looks(text, "true"));
    assertEquals(List.of("Waits: false", "Goes on: false"), looks(text, "false"));
    assertEquals(List.of("Goes on: false"), looks(text, "\"hide\""));
  }

  private static List<String> looks(String text, String dimBlocked) {
    Preferences with =
        new PreferencesReader()
            .read("todo.enforce_dependencies = true\nagenda.dim_blocked = " + dimBlocked)
            .preferences();
    return model(
            SampleAgenda.outline(with, text), with, WEEK, MONDAY, Filter.NONE, Language.ENGLISH)
        .days()
        .getFirst()
        .items()
        .stream()
        .peek(item -> assertEquals(item.isBlocked(), item.description().contains("has to wait")))
        .map(item -> item.entry().orElseThrow().plainTitle() + ": " + item.isBlocked())
        .toList();
  }

  @Test
  void aMonthHasTheSameItemsInBothViews() {
    LocalDate today = LocalDate.of(2026, 3, 11);
    FileOutline file = SampleAgenda.outline(Preferences.DEFAULTS, SampleMonth.REPEATERS);
    for (int i = 1; i <= 12; i++) {
      MonthGridModel month =
          SampleMonth.model(
              file,
              Preferences.DEFAULTS,
              YearMonth.of(2026, i),
              today,
              Filter.NONE,
              Language.ENGLISH);
      TimelineModel model =
          model(
              file,
              Preferences.DEFAULTS,
              new TimelinePeriod(month.days().getFirst().date(), month.days().getLast().date()),
              today,
              Filter.NONE,
              Language.ENGLISH);
      for (MonthDay day : month.days()) {
        int index = model.indexOf(day.date());
        List<GridItem> items = index < 0 ? List.of() : model.days().get(index).items();
        assertEquals(
            day.items().stream().map(GridItem::reason).toList(),
            items.stream().map(GridItem::reason).toList());
        // The words for a screen reader and the colour are the same; the time has its end here.
        assertEquals(
            day.items().stream().map(item -> item.description() + item.tint()).toList(),
            items.stream().map(item -> item.description() + item.tint()).toList());
      }
    }
  }

  @Test
  void onlyTodayIsThereWithoutAnEntry() {
    String text = "* a\n" + stamp(MONDAY.plusDays(4), "") + "\n";

    assertEquals(
        List.of(MONDAY.plusDays(1), MONDAY.plusDays(4)),
        model(text, WEEK, MONDAY.plusDays(1)).days().stream().map(TimelineDay::date).toList());
    assertEquals(1, model(text, WEEK, MONDAY.plusDays(4)).days().size());
    // Today is in another week.
    assertEquals(1, model(text, WEEK, MONDAY.plusDays(9)).days().size());
    assertEquals(0, model("* Nothing\n", WEEK, MONDAY.minusDays(1)).days().size());
  }

  @Test
  void aLineHasTheWholeTime() {
    String text =
        "* TODO [#A] Meeting :tag:\n"
            + stamp(MONDAY, "09:00-10:30")
            + "\n* TODO Due\nDEADLINE: "
            + stamp(MONDAY, "")
            + "\n* Trip\n"
            + stamp(MONDAY, "14:00")
            + "--"
            + stamp(MONDAY.plusDays(2), "")
            + "\n* Swim\n"
            + "<2026-03-01 Sun 07:00 +1d>\n";
    List<GridItem> items = model(text, WEEK, SampleAgenda.TODAY).days().getFirst().items();

    assertEquals(
        List.of("7:00", "9:00–10:30", "14:00 1/3", ""),
        items.stream().map(GridItem::time).toList());
    assertEquals(
        List.of(
            "Swim, Monday 2 March 2026, 7:00, repeat of Sunday 1 March 2026, demo",
            "TODO, A, Meeting, Monday 2 March 2026, 9:00–10:30, tag, demo",
            "Trip, Monday 2 March 2026, 14:00 1/3, demo",
            "TODO, Due, deadline, Monday 2 March 2026, demo"),
        items.stream().map(GridItem::description).toList());
  }

  @Test
  void theFilterOfTheSidebarApplies() {
    String text = "* One :a:\n" + stamp(MONDAY, "") + "\n* Two :b:\n" + stamp(MONDAY, "") + "\n";
    TimelineModel model =
        model(
            SampleAgenda.outline(Preferences.DEFAULTS, text),
            Preferences.DEFAULTS,
            WEEK,
            SampleAgenda.TODAY,
            Filter.NONE.with(TagFilter.NONE.after(TagFilter.Step.ADD, "a")),
            Language.ENGLISH);

    assertEquals(1, model.days().getFirst().items().size());
    assertEquals(1, model.rows().rows());
  }

  @Test
  void aDayIsFoundOrTheOneThatFollows() {
    TimelineModel model =
        model(
            "* a\n" + stamp(MONDAY.plusDays(1), "") + "\n* b\n" + stamp(MONDAY.plusDays(4), ""),
            WEEK,
            SampleAgenda.TODAY);

    assertEquals(-1, model.indexOf(MONDAY));
    assertEquals(1, model.indexOf(MONDAY.plusDays(4)));
    assertEquals(Optional.of(MONDAY.plusDays(1)), model.nearest(MONDAY));
    assertEquals(Optional.of(MONDAY.plusDays(4)), model.nearest(MONDAY.plusDays(2)));
    assertEquals(Optional.of(MONDAY.plusDays(4)), model.nearest(MONDAY.plusDays(5)));
    assertThrows(
        IllegalArgumentException.class, () -> new TimelinePeriod(MONDAY, MONDAY.minusDays(1)));
  }

  @Test
  void descriptionsForTheLogHaveNoText() {
    String log =
        model("* TODO Secretword :secret:\n" + stamp(MONDAY, "09:00"), WEEK, MONDAY).toString();

    assertFalse(log.toLowerCase(Locale.ROOT).contains("secret"));
    assertTrue(log.contains("GridItem[0, "));
  }

  // --- The choices of the agenda ------------------------------------------------

  /** Writes what is on the days of the week, by the titles of one letter. */
  private static List<String> week(String agenda, String text) {
    Preferences with = new PreferencesReader().read("[agenda]\n" + agenda).preferences();
    FileOutline file = SampleAgenda.outline(with, text);
    LocalDate today = MONDAY.plusDays(2);
    List<String> timeline =
        model(file, with, WEEK, today, Filter.NONE, Language.ENGLISH).days().stream()
            .filter(day -> !day.items().isEmpty())
            .map(day -> day.date().getDayOfWeek().name().substring(0, 2) + titles(day.items()))
            .toList();
    List<String> month =
        SampleMonth.model(file, with, YearMonth.from(MONDAY), today, Filter.NONE, Language.ENGLISH)
            .days()
            .stream()
            .filter(day -> WEEK.contains(day.date()) && !day.items().isEmpty())
            .map(day -> day.date().getDayOfWeek().name().substring(0, 2) + titles(day.items()))
            .toList();
    assertEquals(month, timeline);
    return timeline;
  }

  private static String titles(List<GridItem> items) {
    return items.stream()
        .map(item -> " " + item.entry().orElseThrow().plainTitle().charAt(0))
        .collect(Collectors.joining());
  }

  @Test
  void theRepeatsAfterTodayAreThoseAskedFor() {
    String text = "* a\n" + stamp(MONDAY, "").replace(">", " +1d>") + "\n";
    assertEquals(List.of("MO a", "TU a", "WE a", "TH a", "FR a", "SA a", "SU a"), week("", text));
    assertEquals(
        List.of("MO a", "TU a", "WE a", "TH a"), week("future_repeats = \"next\"\n", text));
    assertEquals(List.of("MO a", "TU a", "WE a"), week("future_repeats = false\n", text));
  }

  @Test
  void whatHasNoTimeIsWhereThePreferencesWantIt() {
    String text =
        "* a\n"
            + stamp(MONDAY, "10:00")
            + "\n* b\n"
            + stamp(MONDAY, "")
            + "\n* c 09:00\n"
            + stamp(MONDAY, "")
            + "\n";
    assertEquals(List.of("MO c a b"), week("", text));
    assertEquals(List.of("MO b c a"), week("untimed_last = false\n", text));
    assertEquals(List.of("MO a b c"), week("time_in_headline = false\n", text));
  }

  /**
   * A deadline of the same day takes the place of the scheduled date, but not its warning, which no
   * calendar shows.
   */
  @Test
  void aScheduledDateGivesWayOnlyToADeadlineThatIsShown() {
    LocalDate today = MONDAY.plusDays(2);
    String text =
        "* TODO a\nSCHEDULED: "
            + stamp(today, "")
            + " DEADLINE: "
            + stamp(today, "")
            + "\n* TODO b\nSCHEDULED: "
            + stamp(today, "")
            + " DEADLINE: "
            + stamp(today.plusDays(2), "")
            + "\n* TODO c\nSCHEDULED: "
            + stamp(MONDAY, "")
            + " DEADLINE: "
            + stamp(MONDAY, "")
            + "\n";
    String key = "skip_scheduled_if_deadline_is_shown = ";
    List<String> both = week("", text);
    List<String> one = week(key + "true\n", text);
    List<String> past = week(key + "\"not-today\"\n", text);

    assertEquals(2, count(both, "WE", 'a'));
    assertEquals(1, count(one, "WE", 'a'));
    assertEquals(2, count(past, "WE", 'a'));
    assertEquals(2, count(both, "MO", 'c'));
    assertEquals(1, count(one, "MO", 'c'));
    assertEquals(1, count(past, "MO", 'c'));
    for (List<String> days : List.of(both, one, past)) {
      assertEquals(1, count(days, "WE", 'b'));
      assertEquals(1, count(days, "FR", 'b'));
    }
  }

  private static long count(List<String> days, String day, char title) {
    return days.stream()
        .filter(line -> line.startsWith(day))
        .flatMapToInt(line -> line.substring(2).chars())
        .filter(letter -> letter == title)
        .count();
  }
}
