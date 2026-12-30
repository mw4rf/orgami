package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.calendar.SampleGrid.stamp;
import static orgami.app.calendar.SampleMonth.MARCH;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.control.MenuItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.SampleAgenda;
import orgami.engine.agenda.DueRepeat;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.WorkspaceAgenda;

/**
 * A late date whose repeat is due today, in the three views of the calendar. The agenda has only a
 * reminder of it.
 */
class CalendarDueTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 3, 11);

  /** On today, and less urgent than anything late. */
  private static final String OTHERS =
      "* Early\n"
          + stamp(TODAY, "08:00")
          + "\n* Whole\n"
          + stamp(TODAY, "")
          + "\n* Noon\n"
          + stamp(TODAY, "12:00")
          + "\n* TODO Due early\nDEADLINE: "
          + stamp(TODAY, "07:00")
          + "\n* TODO Due noon\nDEADLINE: "
          + stamp(TODAY, "13:00")
          + "\n* TODO Due\nDEADLINE: "
          + stamp(TODAY, "")
          + "\n";

  static Stream<Arguments> late() {
    List<Arguments> cases = new ArrayList<>();
    for (String keyword : List.of("SCHEDULED", "DEADLINE")) {
      for (String repeater : List.of("+1w", "++1w", ".+1w")) {
        for (String time : List.of("", "09:30", "09:30-11:00")) {
          cases.add(Arguments.of(keyword, repeater, time, true));
          cases.add(Arguments.of(keyword, repeater, time, false));
        }
      }
    }
    return cases.stream();
  }

  private static String late(String keyword, String repeater, String time, boolean due) {
    String date = stamp(TODAY.minusDays(due ? 7 : 8), time);
    return "* TODO Late\n" + keyword + ": " + date.replace(">", " " + repeater + ">") + "\n";
  }

  private static List<AgendaItem> agenda(String text) {
    List<FileOutline> files = List.of(SampleAgenda.outline(Preferences.DEFAULTS, text));
    return WorkspaceAgenda.of(files, Preferences.DEFAULTS.agenda())
        .items(files, TODAY, TODAY, TODAY);
  }

  private static Optional<AgendaItem> reminder(String text) {
    return agenda(text).stream().filter(item -> item.entry().title().equals("Late")).findFirst();
  }

  private static List<String> titles(List<GridItem> items) {
    return items.stream().map(item -> item.row().plainTitle()).toList();
  }

  private static void assertIsRepeat(GridItem item, String time, String lead) {
    assertTrue(item.isRepeat());
    assertFalse(item.reason().repeat());
    assertEquals(Optional.of(MovableDate.Obstacle.REPEAT), new MovableDate(item).obstacle());
    assertEquals(
        "TODO, Late, "
            + lead
            + "Wednesday 11 March 2026, "
            + time
            + "repeat of Wednesday 4 March 2026, demo",
        item.description());
  }

  @ParameterizedTest
  @MethodSource("late")
  void theTimeGridHasItWhereTheRepeatBelongs(
      String keyword, String repeater, String time, boolean due) {
    String text = late(keyword, repeater, time, due) + OTHERS;
    assertEquals(
        due ? Optional.of(!time.isEmpty()) : Optional.empty(),
        reminder(text).orElseThrow().due().map(DueRepeat::time).map(Optional::isPresent));
    GridDay day = SampleGrid.model(text, TODAY, 1, TODAY).days().getFirst();
    boolean deadline = keyword.equals("DEADLINE");
    boolean timed = !time.isEmpty();

    assertEquals(
        due && !deadline && !timed ? List.of("Whole", "Late") : List.of("Whole"),
        titles(day.allDay()));
    assertEquals(
        !due || !deadline
            ? List.of("Due early", "Due noon", "Due")
            : timed
                ? List.of("Due early", "Late", "Due noon", "Due")
                : List.of("Due early", "Due noon", "Due", "Late"),
        titles(day.deadlines()));
    var hours =
        day.timed().stream()
            .filter(occurrence -> occurrence.key().row().plainTitle().equals("Late"))
            .toList();
    assertEquals(due && !deadline && timed ? 1 : 0, hours.size());
    if (!hours.isEmpty()) {
      assertEquals(TODAY.atTime(9, 30), hours.getFirst().start());
      assertEquals(
          time.length() > 5 ? Optional.of(TODAY.atTime(LocalTime.of(11, 0))) : Optional.empty(),
          hours.getFirst().end());
    }
    day.items()
        .filter(item -> item.row().plainTitle().equals("Late"))
        .forEach(item -> assertIsRepeat(item, said(time), deadline ? "deadline, " : lead(timed)));
  }

  private static String said(String time) {
    return time.isEmpty() ? "" : time.replace("09", "9").replace('-', '–') + ", ";
  }

  private static String lead(boolean timed) {
    return timed ? "" : "all day, ";
  }

  @ParameterizedTest
  @MethodSource("late")
  void theMonthHasItAtItsTimeOrLastAndTheYearCountsIt(
      String keyword, String repeater, String time, boolean due) {
    String text = late(keyword, repeater, time, due) + OTHERS;
    MonthGridModel month = SampleMonth.model(text, MARCH, DayOfWeek.MONDAY, TODAY);
    List<GridItem> items = month.days().get(month.indexOf(TODAY)).items();
    boolean timed = !time.isEmpty();

    List<String> expected =
        new ArrayList<>(List.of("Due early", "Early", "Noon", "Due noon", "Due", "Whole"));
    if (due) {
      expected.add(timed ? 2 : expected.size(), "Late");
    }
    assertEquals(expected, titles(items));
    items.stream()
        .filter(item -> item.row().plainTitle().equals("Late"))
        .forEach(item -> {
          assertEquals(timed ? "9:30" : "", item.time());
          assertIsRepeat(item, said(time), keyword.equals("DEADLINE") ? "deadline, " : lead(timed));
        });

    YearModel year = YearRequestTest.model(text, Year.of(2026), DayOfWeek.MONDAY, TODAY);
    assertEquals(expected.size(), year.count(TODAY));
  }

  /** The list behind "+N" has the end of the time, and says that it is a deadline. */
  @Test
  void theMenuOfADaySaysTheSame() {
    MonthGridModel month =
        SampleMonth.model(
            late("DEADLINE", "+1w", "09:30-11:00", true), MARCH, DayOfWeek.MONDAY, TODAY);

    assertEquals(
        List.of("9:30–11:00  Deadline  TODO  Late"),
        EntryMenu.lines(
                month.days().get(month.indexOf(TODAY)).items(),
                Messages.load(Language.ENGLISH),
                _ -> {})
            .stream()
            .map(MenuItem::getText)
            .toList());
  }

  /** With another time, as while it is moved, an item stays what it is. */
  @ParameterizedTest
  @CsvSource({
    "SCHEDULED: <2026-03-04 Wed 09:30 +1w>, true",
    "DEADLINE: <2026-03-04 Wed 09:30 .+1w>, true",
    "<2026-03-04 Wed 09:30 +1w>, true",
    "SCHEDULED: <2026-03-11 Wed 09:30 +1w>, false"
  })
  void anotherTimeDoesNotMakeARepeatADate(String date, boolean repeat) {
    GridItem item =
        SampleGrid.model("* TODO Late\n" + date + "\n", TODAY, 1, TODAY)
            .days()
            .getFirst()
            .items()
            .findFirst()
            .orElseThrow();
    GridItem moved = item.at("10:00");

    assertEquals("10:00", moved.time());
    assertEquals(item.description(), moved.description());
    assertEquals(repeat, moved.description().contains("repeat of Wednesday 4 March 2026"));
    assertEquals(repeat, item.isRepeat());
    assertEquals(repeat, moved.isRepeat());
    assertEquals(
        repeat ? Optional.of(MovableDate.Obstacle.REPEAT) : Optional.empty(),
        new MovableDate(moved).obstacle());
  }

  @Test
  void otherRemindersStayOut() {
    String text =
        "* TODO Late\nSCHEDULED: "
            + stamp(TODAY.minusDays(7), "09:00")
            + "\n* TODO Overdue\nDEADLINE: "
            + stamp(TODAY.minusDays(7), "")
            + "\n* TODO Soon\nDEADLINE: "
            + stamp(TODAY.plusDays(3), "").replace(">", " +3d>")
            + "\n";

    assertEquals(3, agenda(text).size());
    assertEquals(0, SampleGrid.model(text, TODAY, 1, TODAY).days().getFirst().count());
    assertEquals(
        0, YearRequestTest.model(text, Year.of(2026), DayOfWeek.MONDAY, TODAY).count(TODAY));
  }

  @Test
  void everyObstacleHasItsWords() {
    for (MovableDate.Obstacle obstacle : MovableDate.Obstacle.values()) {
      assertTrue(
          Messages.load(Messages.Language.ENGLISH).find(obstacle.key()).isPresent(),
          obstacle.name());
    }
  }
}
