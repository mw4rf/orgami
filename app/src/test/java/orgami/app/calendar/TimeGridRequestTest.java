package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.MONDAY;
import static orgami.app.calendar.SampleGrid.model;
import static orgami.app.calendar.SampleGrid.stamp;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.calendar.layout.DayPart;
import orgami.app.calendar.layout.TimedOccurrence;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Filter;
import orgami.app.model.TagFilter;
import orgami.app.testing.SampleAgenda;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.WorkspaceAgenda;

/** What of the agenda goes in which lane. */
class TimeGridRequestTest {
  /** The entries of a day in short: {@code grid | whole day | deadlines}. */
  private static String text(GridDay day) {
    List<String> timed = new ArrayList<>();
    for (TimedOccurrence<GridItem> occurrence : day.timed()) {
      DayPart<GridItem> part = DayPart.of(occurrence, day.date(), 60).orElseThrow();
      timed.add(
          (part.continuesBefore() ? "…" : "")
              + occurrence.key().row().plainTitle()
              + " %02d:%02d-%02d:%02d"
                  .formatted(part.start() / 60, part.start() % 60, part.end() / 60, part.end() % 60)
              + (part.continuesAfter() ? "…" : ""));
    }
    return String.join(", ", timed) + " | " + lane(day.allDay()) + " | " + lane(day.deadlines());
  }

  private static String lane(List<GridItem> items) {
    return String.join(
        ", ",
        items.stream().map(item -> (item.row().plainTitle() + " " + item.time()).strip()).toList());
  }

  private static List<String> texts(TimeGridModel model) {
    return model.days().stream().map(TimeGridRequestTest::text).toList();
  }

  @Test
  void theDemoWeekHasSomethingInEveryLane() {
    TimeGridModel model = SampleGrid.demo(SampleGrid.DEMO_WEEK, 7, Language.ENGLISH);

    assertEquals(7, model.days().size());
    assertTrue(model.days().stream().anyMatch(day -> !day.timed().isEmpty()));
    assertTrue(model.days().stream().anyMatch(day -> !day.allDay().isEmpty()));
    assertTrue(model.days().stream().anyMatch(day -> !day.deadlines().isEmpty()));
  }

  /** The lanes have all that the agenda lists of the dates of these days, and nothing else. */
  @Test
  void everyDatedLineOfTheAgendaIsOnce() {
    var preferences = SampleGrid.demoPreferences();
    var file = SampleGrid.demoFile();
    var agenda = WorkspaceAgenda.of(List.of(file), preferences.agenda());
    int seen = 0;
    for (LocalDate week = LocalDate.of(2026, 1, 5);
        week.isBefore(LocalDate.of(2027, 3, 8));
        week = week.plusDays(7)) {
      List<AgendaItem> expected =
          agenda.items(List.of(file), week, week.plusDays(6), SampleAgenda.TODAY).stream()
              .filter(SampleMonth::isInCalendar)
              .toList();
      List<AgendaItem> found = new ArrayList<>();
      for (GridDay day :
          SampleGrid.model(
                  file, preferences, week, 7, SampleAgenda.TODAY, Filter.NONE, Language.ENGLISH)
              .days()) {
        day.timed().forEach(item -> found.add(item.key().reason()));
        day.allDay().forEach(item -> found.add(item.reason()));
        day.deadlines().forEach(item -> found.add(item.reason()));
      }
      assertEquals(expected.size(), found.size(), "week of " + week);
      assertTrue(found.containsAll(expected), "week of " + week);
      seen += found.size();
    }
    assertTrue(seen > 20, seen + " items");
  }

  @Test
  void timesGoOnTheGridAndDatesInTheLanes() {
    String text =
        "* Plain\n"
            + stamp(MONDAY, "10:00-11:30")
            + "\n* TODO Planned\nSCHEDULED: "
            + stamp(MONDAY, "09:00")
            + "\n* TODO Whole\nSCHEDULED: "
            + stamp(MONDAY, "")
            + "\n* TODO Due\nDEADLINE: "
            + stamp(MONDAY, "")
            + "\n* TODO Due at noon\nDEADLINE: "
            + stamp(MONDAY, "12:00")
            + "\n";

    assertEquals(
        List.of(
            "Planned 09:00-10:00, Plain 10:00-11:30 | Whole | Due at noon 12:00, Due", " |  | "),
        texts(model(text, MONDAY, 2)));
  }

  @Test
  void aDayWithoutEntriesIsThereToo() {
    assertEquals(
        List.of(" |  | ", " |  | ", " |  | ", " |  | ", " |  | ", " |  | ", " |  | "),
        texts(model("* Nothing\n", MONDAY, 7)));
  }

  /** Reminders say today what is on another day, and the log what is over. */
  @Test
  void remindersAndTheLogAreLeftOut() {
    String text =
        "* TODO Late\nSCHEDULED: "
            + stamp(MONDAY.minusDays(9), "")
            + "\n* TODO Overdue\nDEADLINE: "
            + stamp(MONDAY.minusDays(9), "")
            + "\n* TODO Soon\nDEADLINE: "
            + stamp(MONDAY.plusDays(3), "")
            + "\n* DONE Closed\nCLOSED: [2026-03-02 Mon 10:00]\n";

    assertEquals(
        List.of(" |  | ", " |  | ", " |  | ", " |  | Soon"), texts(model(text, MONDAY, 4, MONDAY)));
  }

  @Test
  void whatGoesOverMidnightIsOnBothDays() {
    LocalDate tuesday = MONDAY.plusDays(1);
    String text =
        "* Hours\n"
            + stamp(MONDAY, "22:00-26:00")
            + "\n* Range\n"
            + stamp(MONDAY, "21:00")
            + "--"
            + stamp(tuesday, "06:30")
            + "\n";
    List<String> both =
        List.of(
            "Range 21:00-24:00…, Hours 22:00-24:00… |  | ",
            "…Range 00:00-06:30, …Hours 00:00-02:00 |  | ");

    TimeGridModel model = model(text, MONDAY, 2);
    assertEquals(both, texts(model));
    assertEquals(
        List.of("21:00–6:30", "22:00–26:00"),
        model.days().getFirst().timed().stream().map(item -> item.key().time()).toList());
    // Also when the other day is not shown.
    assertEquals(both.subList(0, 1), texts(model(text, MONDAY, 1)));
    assertEquals(both.subList(1, 2), texts(model(text, tuesday, 1)));
  }

  /** The agenda lists them on the day after the date (oracle agenda/past-midnight.org). */
  @Test
  void anHourOf24OrMoreIsOnTheNextDay() {
    String text =
        "* TODO Planned\nSCHEDULED: "
            + stamp(MONDAY, "24:00")
            + "\n* Plain\n"
            + stamp(MONDAY, "24:30-25:30")
            + "\n";

    assertEquals(
        List.of(" |  | ", "Plain 00:30-01:30, Planned 00:00-01:00 |  | "),
        texts(model(text, MONDAY, 2)));
  }

  @Test
  void aLongRangeIsInTheLaneOfTheWholeDays() {
    LocalDate wednesday = MONDAY.plusDays(2);
    String text =
        "* Trip\n"
            + stamp(MONDAY, "14:00")
            + "--"
            + stamp(wednesday, "11:00")
            + "\n* Two days\n"
            + stamp(MONDAY, "09:00")
            + "--"
            + stamp(MONDAY.plusDays(1), "18:00")
            + "\n* Half known\n"
            + stamp(MONDAY, "")
            + "--"
            + stamp(MONDAY.plusDays(1), "18:00")
            + "\n";

    assertEquals(
        List.of(
            " | Two days 9:00 1/2, Trip 14:00 1/3, Half known 1/2 | ",
            " | Two days 18:00 2/2, Half known 18:00 2/2, Trip 2/3 | ",
            " | Trip 11:00 3/3 | "),
        texts(model(text, MONDAY, 3)));
  }

  @Test
  void aRangeWithinADayIsOnTheGrid() {
    String text = "* Meeting\n" + stamp(MONDAY, "10:00") + "--" + stamp(MONDAY, "12:00") + "\n";

    assertEquals(List.of("Meeting 10:00-12:00 |  | "), texts(model(text, MONDAY, 1)));
  }

  /** They have the place of active ones, and stay where they are written. */
  @Test
  void inactiveDatesAreThereWhenThePreferencesWantThem() {
    String text =
        ("* Said\n" + stamp(MONDAY, "10:00-11:00") + "\n* Day\n" + stamp(MONDAY, "") + "\n")
                .replace('<', '[')
                .replace('>', ']')
            + ("* Trip\n" + stamp(MONDAY, "14:00") + "--" + stamp(MONDAY.plusDays(1), "11:00"))
                .replace('<', '[')
                .replace('>', ']')
            + "\n";
    assertEquals(List.of(" |  | ", " |  | "), texts(model(text, MONDAY, 2)));

    Preferences preferences =
        new PreferencesReader().read("agenda.inactive_timestamps = true").preferences();
    TimeGridModel model =
        SampleGrid.model(
            SampleAgenda.outline(preferences, text),
            preferences,
            MONDAY,
            2,
            SampleAgenda.TODAY,
            Filter.NONE,
            Language.ENGLISH);
    assertEquals(
        List.of("Said 10:00-11:00, Trip 14:00-24:00… | Day | ", "…Trip 00:00-11:00 |  | "),
        texts(model));
    assertEquals(
        Optional.of(MovableDate.Obstacle.INACTIVE),
        new MovableDate(model.days().getFirst().allDay().getFirst()).obstacle());
  }

  /** A day of a grid has 24 hours, also where clocks change: 2026-03-29 and 2026-10-25. */
  @ParameterizedTest
  @ValueSource(strings = {"2026-03-29", "2026-10-25"})
  void aTimeThatTheClocksSkipOrRepeatIsWhereItIsWritten(String date) {
    LocalDate day = LocalDate.parse(date);
    String text = "* Night\n" + stamp(day, "02:15-03:30") + "\n";

    assertEquals(List.of("Night 02:15-03:30 |  | "), texts(model(text, day, 1)));
  }

  @Test
  void theHoursComeFromThePreferences() {
    AgendaPreferences standard = AgendaPreferences.DEFAULTS;

    assertEquals(
        new TimeGridModel.Hours(
            standard.dayStartHour(), standard.dayEndHour(), standard.defaultEventMinutes()),
        model("* A\n", MONDAY, 1).hours());
  }

  @Test
  void theFilterOfTheSidebarApplies() {
    String text =
        "* One :a:\n" + stamp(MONDAY, "") + "\n* Two :b:\n" + stamp(MONDAY, "09:00") + "\n";
    TimeGridModel model =
        SampleGrid.model(
            SampleAgenda.outline(Preferences.DEFAULTS, text),
            Preferences.DEFAULTS,
            MONDAY,
            1,
            SampleAgenda.TODAY,
            Filter.NONE.with(TagFilter.NONE.after(TagFilter.Step.ADD, "a")),
            Language.ENGLISH);

    assertEquals(List.of(" | One | "), texts(model));
    assertEquals(1, model.rows().rows());
  }

  @Test
  void theDescriptionSaysEverything() {
    TimeGridModel model =
        model("* TODO [#A] Title :tag:\nDEADLINE: " + stamp(MONDAY, "09:00") + "\n", MONDAY, 1);

    assertEquals(
        "TODO, A, Title, deadline, Monday 2 March 2026, 9:00, tag, demo",
        model.days().getFirst().deadlines().getFirst().description());
  }

  @Test
  void descriptionsForTheLogHaveNoText() {
    TimeGridModel model =
        model("* TODO Secretword :secrettag:\n" + stamp(MONDAY, "09:00") + "\n", MONDAY, 1);

    assertFalse(model.toString().toLowerCase(Locale.ROOT).contains("secret"));
    assertTrue(model.toString().contains("GridItem[0, "));
  }

  @Test
  void aGridHasOneToSevenDays() {
    assertThrows(IllegalArgumentException.class, () -> model("", MONDAY, 0));
    assertThrows(IllegalArgumentException.class, () -> model("", MONDAY, 8));
  }

  @Test
  void aCategoryAlwaysHasTheSameColourAndNeverThatOfDoneEntries() {
    var entries =
        SampleAgenda.outline(
                Preferences.DEFAULTS,
                "* A\n:PROPERTIES:\n:CATEGORY: x\n:END:\n* B\n:PROPERTIES:\n:CATEGORY: x\n:END:\n")
            .entries();

    assertEquals(
        EntryColors.byCategory().of(entries.get(0)), EntryColors.byCategory().of(entries.get(1)));
    assertFalse(EntryColors.byCategory().of(entries.get(0)).styleClass().equals("tint-gray"));
  }

  /**
   * The repeats of the visible days are those of the agenda, each once, and only the day that is
   * written is not one.
   */
  @Test
  void repeatsAreThoseOfTheAgenda() {
    var file =
        SampleAgenda.outline(
            Preferences.DEFAULTS,
            "* Two\n<2026-03-03 Tue 10:00-11:00 +2d>\n"
                + "* Week\n<2026-02-25 Wed +1w>\n"
                + "* TODO Month\nDEADLINE: <2026-02-05 Thu 9:00 ++1m>\n"
                + "* TODO Day\nSCHEDULED: <2026-03-05 Thu 8:00 .+1d>\n"
                + "* Later\n<2026-03-09 Mon +1d>\n"
                + "* Once\n<2026-03-04 Wed 12:00>\n");
    var today = LocalDate.of(2026, 2, 1);
    TimeGridModel model =
        SampleGrid.model(
            file, Preferences.DEFAULTS, MONDAY, 7, today, Filter.NONE, Language.ENGLISH);

    List<String> found = new ArrayList<>();
    List<AgendaItem> reasons = new ArrayList<>();
    for (GridDay day : model.days()) {
      day.items()
          .forEach(item -> {
            assertEquals(Optional.of(day.date()), item.reason().day());
            reasons.add(item.reason());
            found.add(
                day.date().getDayOfMonth()
                    + " "
                    + item.row().plainTitle()
                    + (item.isRepeat() ? " again" : ""));
          });
    }

    assertEquals(
        List.of(
            "3 Two",
            "4 Once",
            "4 Week again",
            "5 Day",
            "5 Month again",
            "5 Two again",
            "6 Day again",
            "7 Day again",
            "7 Two again",
            "8 Day again"),
        found.stream().sorted().toList());
    List<AgendaItem> expected =
        WorkspaceAgenda.of(List.of(file), Preferences.DEFAULTS.agenda())
            .items(List.of(file), MONDAY, MONDAY.plusDays(6), today)
            .stream()
            .filter(item -> item.kind() != AgendaItem.Kind.DEADLINE_WARNING)
            .toList();
    assertEquals(expected.size(), reasons.size());
    assertTrue(reasons.containsAll(expected));
  }

  @Test
  void theDescriptionOfARepeatNamesItsDate() {
    TimeGridModel model = model("* Title\n<2026-03-02 Mon 09:00 +1d>\n", MONDAY, 2);

    assertEquals(
        List.of(
            "Title, Monday 2 March 2026, 9:00, demo",
            "Title, Tuesday 3 March 2026, 9:00, repeat of Monday 2 March 2026, demo"),
        model.days().stream().flatMap(GridDay::items).map(GridItem::description).toList());
  }

  /** 2 March 2026 is the first Monday of its month. */
  @Test
  void theDatesOfTheDiaryAreOnTheirDaysAndStay() {
    TimeGridModel model =
        model(
            """
            * Club
            %%(diary-float t 1 1) Meeting of the *board* 10:00-11:30
            %%(diary-float t 1 1) Rent
            %%(diary-float t 1 1)
            %%(diary-float t 1) Unread
            * TODO Report
            <%%(diary-float t 1 1)>
            * TODO Bill
            DEADLINE: <%%(diary-float t 2 1)>
            """,
            MONDAY, 2);

    assertEquals(2, model.days().size());
    GridDay monday = model.days().getFirst();
    assertEquals(
        List.of("Meeting of the board 10:00-11:30"),
        monday.timed().stream().map(item -> item.key().row().plainTitle()).toList());
    assertEquals(
        List.of("Report", "Rent", "Club"),
        monday.allDay().stream().map(item -> item.row().plainTitle()).toList());
    assertEquals(
        List.of("Bill"),
        model.days().getLast().deadlines().stream().map(item -> item.row().plainTitle()).toList());
    List<GridItem> all = new ArrayList<>(monday.allDay());
    monday.timed().forEach(item -> all.add(item.key()));
    all.addAll(model.days().getLast().deadlines());
    for (GridItem item : all) {
      assertEquals(Optional.of(MovableDate.Obstacle.COMPUTED), new MovableDate(item).obstacle());
      assertTrue(item.row().dates().stream().allMatch(mark -> mark.stamp().isEmpty()));
    }
  }
}
