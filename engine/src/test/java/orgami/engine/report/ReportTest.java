package orgami.engine.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.query.ComputedDays;
import orgami.engine.query.DateField;
import orgami.engine.query.GroupKey;
import orgami.engine.query.Grouping;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;
import orgami.engine.settings.OrgFile;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewProblem;
import orgami.engine.view.ViewResult;

/** Totals are written "key: sum (values/entries, invalid)". */
class ReportTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 4, 16);

  // --- The demonstration file: plan/examples/DEMO-NOTES.md §2 ----------------

  @Test
  void theDemoFileHasTheTotalsOfItsNotes() {
    assertEquals("145.5 (44/44, 0)", total(demo("prop:BILL_TIME", Grouping.NONE).total()));
    assertEquals("65 (17/17, 0)", total(demo("todo:FACTURER", Grouping.NONE).total()));
  }

  /** The expected totals of the groups come from a script that shares nothing with the engine. */
  @Test
  void theDemoFileIsAddedUpByMonthAndByLabel() {
    assertEquals(
        "2026-04: 1 (1/1, 0), 2026-05: 23 (8/8, 0), 2026-06: 13 (4/4, 0), 2026-07: 1 (1/1, 0),"
            + " 2026-08: 14 (4/4, 0), 2026-09: 14.5 (5/5, 0), 2026-10: 39 (8/8, 0),"
            + " 2026-11: 22 (6/6, 0), 2026-12: 4 (3/3, 0), missing: 14 (4/4, 0)",
        lines(
            demo(
                "prop:BILL_TIME",
                Grouping.month(DateField.CLOSED, ComputedDays.of(Preferences.DEFAULTS, TODAY)))));
    assertEquals(
        "Audience: 15 (3/3, 0), Consultation: 25 (6/6, 0), Correspondances: 4 (2/2, 0),"
            + " Ecritures: 47 (9/9, 0), Visioconférence: 12.5 (9/9, 0), missing: 42 (15/15, 0)",
        lines(demo("prop:BILL_TIME", Grouping.value("PELIKAN_BILLING_LABEL"))));
    assertEquals(
        "39 (8/8, 0)", total(demo("prop:BILL_TIME and closed:2026-10", Grouping.NONE).total()));
  }

  @Test
  void theBlockOfTheSampleAddsUpTheHoursToBill() {
    OrgFile file = Files.demo();
    Preferences sample = Files.preferences(Files.resource("/demo/preferences.toml"));

    ViewResult.Block block = evaluate(sample, 3, file).get(1);

    assertEquals("65 (17/17, 0)", total(block.sum().orElseThrow().total()));
    assertEquals("Hours", block.sum().orElseThrow().property().label());
    assertEquals(
        "ALBA-LIT/YVON: 4 (1/1, 0), ALBA-VDB: 2 (1/1, 0), ALBA/BRUNET: 9 (2/2, 0),"
            + " ALBA/ODT: 4 (1/1, 0), ALBA01: 4 (1/1, 0), ALBA01/ENQUETE_CSE: 14 (2/2, 0),"
            + " ALBA01/KERMADEC: 8 (2/2, 0), CNALBA: 3 (1/1, 0), CNALBA-Conseil: 17 (6/6, 0)",
        lines(block));
  }

  private static Report demo(String query, Grouping grouping) {
    return report(Files.demo(), query, grouping, "BILL_TIME", Type.DECIMAL);
  }

  // --- Another file with other preferences -----------------------------------

  private static final String READING = Files.resource("/synthetic/reading-log.toml");

  private static OrgFile reading() {
    return Files.file("reading.org", READING, Files.resource("/synthetic/reading-log.org"));
  }

  @Test
  void theViewOfAnotherFileAddsUpItsOwnProperties() {
    List<ViewResult.Block> blocks = evaluate(Files.preferences(READING), 0, reading());

    assertEquals("essays: 1:15 (1/2, 0), novels: 5:00 (3/4, 1)", lines(blocks.get(0)));
    assertEquals("6:15 (4/6, 1)", total(blocks.get(0).sum().orElseThrow().total()));
    // Two entries have two tags, and count once in the total.
    assertEquals(
        "fiction: 464 (4/4, 0), travel: 320 (2/2, 0), missing: 30 (1/2, 0)", lines(blocks.get(1)));
    assertEquals("494 (5/6, 0)", total(blocks.get(1).sum().orElseThrow().total()));
  }

  @Test
  void anInvalidValueIsCountedAndNamed() {
    Total total = report(reading(), "done", Grouping.NONE, "Time", Type.DURATION).total();

    assertEquals(
        List.of("Invalid values"), total.invalid().stream().map(EntryInfo::title).toList());
    assertEquals(1, total.missing());
    assertEquals(BigDecimal.valueOf((6 * 60 + 15) * 60), total.sum());
  }

  @Test
  void timeIsAddedUpByGroupsOfEveryKind() {
    assertEquals(
        "2026-03: 3:00 (2/2, 0), 2026-04: 3:15 (2/4, 1), missing: 0:45 (1/3, 0)",
        lines(
            time(
                "",
                Grouping.month(DateField.CLOSED, ComputedDays.of(Preferences.DEFAULTS, TODAY)))));
    assertEquals(
        "2026-03: 3:00 (2/2, 0), 2026-04: 3:15 (2/2, 0), spring: 0:00 (0/1, 1),"
            + " missing: 0:00 (0/1, 0)",
        lines(time("done", Grouping.month("Read_on"))));
    assertEquals(
        "paper: 3:30 (2/3, 1), screen: 2:45 (2/2, 0), missing: 0:00 (0/1, 0)",
        lines(time("done", Grouping.value("Format"))));
    // Two spellings of a duration are one value; what is no duration comes after.
    assertEquals(
        "0:45: 0:45 (1/1, 0), 1:15: 1:15 (1/1, 0), 1:30: 3:00 (2/2, 0), 2:00: 2:00 (1/1, 0),"
            + " a while: 0:00 (0/1, 1)",
        lines(time("prop:Time and prop:Time!=\"\"", Grouping.value("Time"))));
    assertEquals(
        "DONE: 6:15 (4/6, 1), TODO: 0:45 (1/1, 0)", lines(time("todo:any", Grouping.KEYWORD)));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "done closed:2026-03 | 3:00 (2/2, 0)",
        "done closed:last-month | 3:00 (2/2, 0)",
        "done closed:2026-04-01..today | 3:15 (2/3, 0)",
        "prop:Read_on=2026-04..2026-05 | 4:00 (3/3, 0)",
        "prop:Read_on<this-month | 3:00 (2/2, 0)",
        "zebra | 0:00 (0/0, 0)",
      })
  void aPeriodIsAConditionOfTheQuery(String query, String expected) {
    assertEquals(expected, total(time(query, Grouping.NONE).total()));
  }

  private static Report time(String query, Grouping grouping) {
    return report(
        reading(),
        query.isEmpty() ? "todo:any or todo:none" : query,
        grouping,
        "Time",
        Type.DURATION);
  }

  // --- Rules -----------------------------------------------------------------

  /** Each child inherits the value, which is one amount of time all the same. */
  @Test
  void anInheritedValueCountsOnce() {
    String preferences = "[[property]]\nkey = \"Cost\"\ntype = \"decimal\"\ninherit = true\n";
    OrgFile file =
        Files.file(
            "a.org",
            preferences,
            "* a\n:PROPERTIES:\n:Cost: 0.1\n:END:\n** b\n** c\n"
                + ":PROPERTIES:\n:Cost: 0.2\n:END:\n");

    assertEquals(
        "0.3 (2/3, 0)",
        total(report(file, "prop:Cost", Grouping.NONE, "cost", Type.DECIMAL).total()));
  }

  @Test
  void aTotalHasNoLimitAndLosesNothing() {
    OrgFile file =
        Files.file(
            "a.org",
            "",
            ("* a\n:PROPERTIES:\n:N: " + "9".repeat(18) + "\n:T: 100:00:33\n:END:\n").repeat(10));

    assertEquals(
        "9999999999999999990 (10/10, 0)",
        total(report(file, "a", Grouping.NONE, "N", Type.INTEGER).total()));
    assertEquals(
        "1000:05:30 (10/10, 0)",
        total(report(file, "a", Grouping.NONE, "T", Type.DURATION).total()));
  }

  @Test
  void onlyNumbersAndDurationsAddUp() {
    assertThrows(IllegalArgumentException.class, () -> Total.of("Read_on", Type.DATE, List.of()));
    ViewPreferences.Block block =
        new ViewPreferences.Block(
            "",
            "done",
            java.util.Optional.empty(),
            ViewPreferences.NamedGroup.NONE,
            List.of(),
            List.of(),
            java.util.Optional.of("Format"));

    ViewResult.Block result =
        new ViewEvaluator(Files.preferences(READING), (_, _, _, _) -> List.of())
            .evaluate(
                new ViewPreferences("V", java.util.Optional.empty(), List.of(block)),
                List.of(FileOutline.of(reading())),
                TODAY)
            .blocks()
            .getFirst();

    assertEquals(List.of(new ViewProblem.NotSummable("Format")), result.problems());
    assertEquals(6, result.groups().getFirst().rows().size());
  }

  // --- Helpers ---------------------------------------------------------------

  private static List<ViewResult.Block> evaluate(Preferences preferences, int view, OrgFile file) {
    List<ViewResult.Block> blocks =
        new ViewEvaluator(preferences, (_, _, _, _) -> List.of())
            .evaluate(preferences.views().get(view), List.of(FileOutline.of(file)), TODAY)
            .blocks();
    blocks.forEach(block -> assertEquals(List.of(), block.problems()));
    return blocks;
  }

  private static Report report(
      OrgFile file, String query, Grouping grouping, String property, Type type) {
    var properties = file.settings().properties();
    var parsed =
        assertInstanceOf(ParsedQuery.Valid.class, QueryParser.parse(query, properties), query);
    return Report.of(
        List.of(FileOutline.of(file)),
        new QueryMatcher(parsed.query(), properties, TODAY, DayOfWeek.MONDAY),
        grouping,
        property,
        type);
  }

  private static String lines(Report report) {
    return report.lines().stream()
        .map(line -> name(line.key()) + ": " + total(line.total()))
        .collect(Collectors.joining(", "));
  }

  private static String lines(ViewResult.Block block) {
    return block.groups().stream()
        .map(group -> name(group.key()) + ": " + total(group.total().orElseThrow()))
        .collect(Collectors.joining(", "));
  }

  private static String total(Total total) {
    return total.format()
        + " ("
        + total.values()
        + "/"
        + total.entries()
        + ", "
        + total.invalid().size()
        + ")";
  }

  private static String name(GroupKey key) {
    return switch (key) {
      case GroupKey.Month(java.time.YearMonth month) -> month.toString();
      case GroupKey.Value(orgami.engine.properties.TypedValue value) -> value.format();
      case GroupKey.Named(String name) -> name;
      case GroupKey.Missing _ -> "missing";
      default -> throw new AssertionError(key);
    };
  }
}
