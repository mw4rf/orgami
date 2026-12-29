package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.TypedTitle.Kind;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.tree.PlanningKeyword;

class TypedTitleTest {
  /** A Thursday. */
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);

  private static final TypedDates DATES = new TypedDates(Messages.load(Language.FRENCH), TODAY);
  private static final TodoKeywords KEYWORDS =
      new SettingsReader(Preferences.DEFAULTS)
          .read(Path.of("a.org"), SourceText.of("#+TODO: TODO WAIT(w@) | DONE\n"))
          .settings()
          .keywords();

  private static TypedTitle parse(String line) {
    return TypedTitle.parse(line, KEYWORDS, DATES);
  }

  private static String day(Optional<PlannedDate> date) {
    return date.map(
            planned -> {
              var when = planned.when();
              return when.date().toLocalDate().orElseThrow()
                  + when.start().map(TypedTitleTest::time).orElse("")
                  + when.end().map(TypedTitleTest::time).orElse("");
            })
        .orElse("none");
  }

  private static String time(ClockTime time) {
    return " " + time.hour() + ":" + time.minute();
  }

  @Test
  void aLineIsTakenApart() {
    TypedTitle typed =
        parse("  WAIT [#B] Call  the sched:\"ven 14:00\" garden dead:+3d :a:b_2:a: ");
    assertEquals("Call  the garden", typed.title());
    assertEquals(Optional.of("WAIT"), typed.keyword());
    assertEquals(Optional.of("B"), typed.priority());
    assertEquals(List.of("a", "b_2"), typed.tags());
    assertEquals("2024-03-01 14:0", day(typed.scheduled()));
    assertEquals("2024-03-03", day(typed.deadline()));
    assertEquals(Optional.empty(), typed.problem());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "Call sched:ven back | Call back",
        "sched:ven Call | Call",
        "Call sched:\"ven 14:00\" | Call",
        "Call dead:+3d sched:xyz back sched:ven | Call dead:+3d back",
        "Call unsched:ven | Call unsched:ven",
      })
  void theDatesOfAWordAreTakenOut(String line, String left) {
    assertEquals(left, TypedTitle.without(line, PlanningKeyword.SCHEDULED));
    assertEquals(Optional.empty(), TypedTitle.date(left, PlanningKeyword.SCHEDULED, DATES));
  }

  /** What Org does not read as a state, a priority or tags stays in the title, to the letter. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "Call WAIT",
        "todo call",
        "TODOs of the week",
        "Call [#A] back",
        "[#a] Call",
        "[#65] Call",
        "[#A]Call",
        "Meet at 10:30:",
        "a:b:",
        "Call :a b:",
        "Call :a::b:",
        "resched:fri",
        "Call #garden"
      })
  void anythingElseIsTheTitle(String line) {
    TypedTitle typed = parse(line);
    assertEquals(line, typed.title());
    assertEquals(Optional.empty(), typed.keyword());
    assertEquals(Optional.empty(), typed.priority());
    assertEquals(List.of(), typed.tags());
    assertEquals(Optional.empty(), typed.problem());
  }

  @Test
  void onlyTheFirstWordIsAState() {
    TypedTitle typed = parse("TODO TODO x");
    assertEquals(Optional.of("TODO"), typed.keyword());
    assertEquals("TODO x", typed.title());
    assertTrue(parse("TODO :a:").title().isEmpty());
  }

  @ParameterizedTest
  @CsvSource({
    "Call sched:,NO_DATE",
    "sched: fri Call,NO_DATE",
    "Call dead:soon,NOT_A_DATE",
    "Call dead:\"fri at noon\",NOT_A_DATE",
    "Call sched:fri sched:sat,TWICE"
  })
  void aDateThatIsNoneIsAProblem(String line, Kind kind) {
    assertEquals(Optional.of(kind), parse(line).problem().map(TypedTitle.Problem::kind));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "2026-12-02|2026-12-02",
        " 2026-12-02  9:05 |2026-12-02 9:5",
        "today|2024-02-29",
        "Aujourd'hui|2024-02-29",
        "aujourd’hui|2024-02-29",
        "tomorrow|2024-03-01",
        "Demain 14:00-15:30|2024-03-01 14:0 15:30",
        "hier|2024-02-28",
        "+3d|2024-03-03",
        "-1w|2024-02-22",
        "+1y|2025-02-28",
        "thu|2024-02-29",
        "Wednesday|2024-03-06",
        "mercredi|2024-03-06",
        "MER.|none",
        "mer|2024-03-06",
        "14:00|2024-02-29 14:0",
        "2024-02-30|none",
        "fri 14|none",
        "14:00 fri|none",
        "2024-03|none",
        "0999-01-01|none",
        "+9000y|none",
        "''|none"
      })
  void theFormsOfADate(String text, String expected) {
    assertEquals(expected, day(DATES.parse(text)));
  }

  @Test
  void nothingOfTheTextIsInTheDescription() {
    assertEquals("TypedTitle[length=6, tags=1]", parse("Secret :hidden:").toString());
  }
}
