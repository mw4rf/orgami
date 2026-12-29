package orgami.engine.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.query.DateField;
import orgami.engine.query.DateTest;
import orgami.engine.query.GroupKey;
import orgami.engine.report.Report;
import orgami.engine.report.Total;

/**
 * The period of a block and the clocked time, against a second computation that adds up what the
 * test wrote and never reads the file. 2026-04-16 is a Thursday.
 */
class ViewPeriodTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 4, 16);
  private static final AgendaSource NO_AGENDA =
      (_, _, _, _) -> {
        throw new AssertionError("no block asks for the agenda");
      };
  private static final DateTimeFormatter STAMP =
      DateTimeFormatter.ofPattern("'['yyyy-MM-dd EEE HH:mm']'", Locale.ENGLISH);

  private record Clocked(LocalDateTime start, int minutes) {}

  private record Written(
      String category,
      Optional<LocalDate> scheduled,
      Optional<LocalDate> closed,
      List<Clocked> clocks) {
    /** Counts minute by minute, which leaves no room for a mistake about midnight. */
    private long minutes(Predicate<LocalDate> days) {
      long minutes = 0;
      for (Clocked clock : clocks) {
        for (int i = 0; i < clock.minutes(); i++) {
          minutes += days.test(clock.start().plusMinutes(i).toLocalDate()) ? 1 : 0;
        }
      }
      return minutes;
    }
  }

  private record Naive(long seconds, int entries, int values) {}

  // --- The language ------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(
      strings = {
        "closed:last-month",
        "sched:this-week",
        "dead:2026-12-02",
        "date:2026-01-01..2026-03-31",
        "clocked:..today",
        "clocked:-7d.."
      })
  void aPeriodIsReadAndPrinted(String text) {
    ViewPeriod period = ViewPeriod.parse(text).orElseThrow();
    assertEquals(Optional.of(period), ViewPeriod.parse(period.print()));
    assertEquals(text.substring(0, text.indexOf(':')), period.print().split(":")[0]);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "closed",
        "last-month",
        ":last-month",
        "closed:",
        "closed:any",
        "closed:none",
        "clocked:any",
        "todo:last-month",
        "Closed:last-month",
        "not closed:last-month",
        "closed:last-month done"
      })
  void anythingElseIsNoPeriodAndListsNothing(String text) {
    assertEquals(Optional.empty(), ViewPeriod.parse(text));
    if (!text.isEmpty()) {
      ViewResult.Block block = evaluate("* DONE a\nCLOSED: [2026-03-02 Mon]\n", text, "");
      assertEquals(List.of(new ViewProblem.BadPeriod(text)), block.problems());
      assertEquals(List.of(), block.groups());
      assertEquals(Optional.empty(), block.report());
    }
  }

  @Test
  void thePresenceOfADateIsNoPeriod() {
    DateTest any = DateTest.parse("any").orElseThrow();
    assertThrows(
        IllegalArgumentException.class, () -> new ViewPeriod(Optional.of(DateField.CLOSED), any));
  }

  // --- Totals --------------------------------------------------------------------

  @Test
  void theTotalsEqualAnIndependentComputation() {
    Predicate<LocalDate> march = day -> YearMonth.from(day).equals(YearMonth.of(2026, 3));
    Predicate<LocalDate> week =
        day -> !day.isBefore(LocalDate.of(2026, 4, 13)) && !day.isAfter(LocalDate.of(2026, 4, 19));
    Predicate<LocalDate> before = day -> !day.isAfter(LocalDate.of(2026, 3, 9));
    Predicate<LocalDate> after = day -> !day.isBefore(LocalDate.of(2026, 3, 9));
    Predicate<LocalDate> always = _ -> true;
    int groups = 0;
    for (long seed = 0; seed < 150; seed++) {
      Random random = new Random(seed);
      List<Written> entries = new ArrayList<>();
      StringBuilder text = new StringBuilder();
      int depth = 0;
      for (int i = random.nextInt(30); i > 0; i--) {
        depth = 1 + random.nextInt(depth + 1);
        entries.add(write(random, depth, text));
      }
      String org = text.toString();
      groups += check(org, entries, "clocked:last-month", e -> e.minutes(march) > 0, march);
      groups += check(org, entries, "clocked:this-week", e -> e.minutes(week) > 0, week);
      groups += check(org, entries, "clocked:..2026-03-09", e -> e.minutes(before) > 0, before);
      groups += check(org, entries, "clocked:2026-03-09..", e -> e.minutes(after) > 0, after);
      // A date chooses the entries, and all of their time counts.
      groups +=
          check(
              org, entries, "closed:last-month", e -> e.closed().filter(march).isPresent(), always);
      groups +=
          check(
              org, entries, "sched:this-week", e -> e.scheduled().filter(week).isPresent(), always);
      groups += check(org, entries, "", _ -> true, always);
    }
    assertTrue(groups > 1500, "too few groups: " + groups);
  }

  private static int check(
      String org,
      List<Written> all,
      String period,
      Predicate<Written> listed,
      Predicate<LocalDate> counted) {
    TreeMap<String, Naive> expected = new TreeMap<>();
    Naive whole = new Naive(0, 0, 0);
    for (Written entry : all) {
      if (listed.test(entry)) {
        long minutes = entry.minutes(counted);
        Naive one = new Naive(minutes * 60, 1, minutes > 0 ? 1 : 0);
        expected.merge(entry.category(), one, ViewPeriodTest::plus);
        whole = plus(whole, one);
      }
    }
    ViewResult.Block block = evaluate(org, period, "sum = \"CLOCKSUM\"\n");
    assertEquals(List.of(), block.problems());
    Report report = block.report().orElseThrow();
    TreeMap<String, Naive> found = new TreeMap<>();
    report
        .lines()
        .forEach(line -> found.put(((GroupKey.Named) line.key()).name(), naive(line.total())));
    assertEquals(expected, found, period);
    assertEquals(whole, naive(report.total()), period);
    return found.size();
  }

  private static Naive plus(Naive a, Naive b) {
    return new Naive(a.seconds() + b.seconds(), a.entries() + b.entries(), a.values() + b.values());
  }

  private static Naive naive(Total total) {
    assertEquals(Type.DURATION, total.type());
    assertEquals(List.of(), total.invalid());
    return new Naive(total.sum().longValueExact(), total.entries(), total.values());
  }

  private static Written write(Random random, int depth, StringBuilder text) {
    String category = "c" + random.nextInt(3);
    LocalDate first = LocalDate.of(2026, 2, 15);
    Optional<LocalDate> scheduled =
        Optional.of(first.plusDays(random.nextInt(75))).filter(_ -> random.nextBoolean());
    Optional<LocalDate> closed =
        Optional.of(first.plusDays(random.nextInt(75))).filter(_ -> random.nextBoolean());
    text.append("*".repeat(depth)).append(closed.isPresent() ? " DONE" : " TODO").append(" e\n");
    if (scheduled.isPresent() || closed.isPresent()) {
      text.append(
              String.join(
                      " ",
                      List.of(
                          closed.map(day -> "CLOSED: [" + day + "]").orElse(""),
                          scheduled.map(day -> "SCHEDULED: <" + day + ">").orElse("")))
                  .strip())
          .append('\n');
    }
    text.append(":PROPERTIES:\n:CATEGORY: ").append(category).append("\n:END:\n");
    List<Clocked> clocks = new ArrayList<>();
    if (random.nextInt(3) > 0) {
      text.append(":LOGBOOK:\n");
      for (int i = random.nextInt(4); i > 0; i--) {
        LocalDateTime start =
            first.plusDays(random.nextInt(75)).atTime(random.nextInt(24), random.nextInt(60));
        int minutes = random.nextInt(random.nextInt(8) == 0 ? 3000 : 200);
        clocks.add(new Clocked(start, minutes));
        text.append("CLOCK: ")
            .append(STAMP.format(start))
            .append("--")
            .append(STAMP.format(start.plusMinutes(minutes)))
            .append(String.format(Locale.ROOT, " => %2d:%02d\n", minutes / 60, minutes % 60));
      }
      text.append(":END:\n");
    }
    return new Written(category, scheduled, closed, clocks);
  }

  // --- With the rest of a block ----------------------------------------------------

  /** The period and the query hold together, whatever the query has inside. */
  @Test
  void thePeriodNarrowsTheWholeQuery() {
    String org = "* DONE a\nCLOSED: [2026-03-02]\n* DONE b\nCLOSED: [2026-04-02]\n* TODO c\n";
    ViewResult.Block block =
        evaluate(org, "closed:last-month", "query = \"todo:TODO or todo:DONE\"\n");
    assertEquals(List.of(1), lines(block));
    assertEquals(Optional.of(ViewPeriod.parse("closed:last-month").orElseThrow()), block.period());
  }

  /** The day of the group is that of the period, not the scheduled one. */
  @Test
  void theDaysOfTheGroupsAreThoseOfThePeriod() {
    ViewResult.Block block =
        evaluate(
            "* DONE a\nCLOSED: [2026-03-02] SCHEDULED: <2026-01-05>\n",
            "closed:last-month",
            "group_by = \"month\"\n");
    assertEquals(
        List.of(new GroupKey.Month(YearMonth.of(2026, 3))),
        block.groups().stream().map(ViewResult.Group::key).toList());
  }

  @Test
  void aRangeThatEndsBeforeItStartsHasNoEntry() {
    String org =
        "* a\nCLOCK: [2026-03-02 Mon 10:00]--[2026-03-02 Mon 11:00] =>  1:00\n"
            + "* DONE b\nCLOSED: [2026-03-02]\n";
    for (String field : List.of("clocked", "closed")) {
      assertEquals(List.of(), lines(evaluate(org, field + ":2026-03-05..2026-03-01", "")), field);
    }
  }

  /** The time of an entry is not in that of the entry that contains it. */
  @Test
  void theTimeOfAChildCountsOnceAndARunningClockNotAtAll() {
    String org =
        "* a\nCLOCK: [2026-03-02 Mon 10:00]--[2026-03-02 Mon 11:00] =>  1:00\n"
            + "** b\nCLOCK: [2026-03-02 Mon 12:00]--[2026-03-02 Mon 12:30] =>  0:30\n"
            + "* c\nCLOCK: [2026-03-02 Mon 13:00]\n";
    Total total = evaluate(org, "", "sum = \"clocksum\"\n").report().orElseThrow().total();
    assertEquals(BigDecimal.valueOf(90 * 60), total.sum());
    assertEquals(2, total.values());
    assertEquals(1, total.missing());
  }

  @Test
  void thePeriodOfAnAgendaBlockHoldsToo() {
    Preferences preferences =
        Files.preferences(
            "[[view]]\nname = \"V\"\n[[view.block]]\nagenda = 2\nperiod = \"closed:last-month\"\n");
    AgendaSource nothing = (_, _, _, _) -> List.of();
    ViewResult.Block block =
        new ViewEvaluator(preferences, nothing)
            .evaluate(preferences.views().getFirst(), List.of(), TODAY)
            .blocks()
            .getFirst();
    assertTrue(block.period().isPresent());
  }

  private static List<Integer> lines(ViewResult.Block block) {
    return block.groups().stream()
        .flatMap(group -> group.rows().stream())
        .map(row -> row.entry().line() + 1)
        .toList();
  }

  private static ViewResult.Block evaluate(String org, String period, String more) {
    Preferences preferences =
        Files.preferences(
            "[agenda]\nweek_start = \""
                + DayOfWeek.MONDAY.name().toLowerCase(Locale.ROOT)
                + "\"\n[[view]]\nname = \"V\"\n[[view.block]]\n"
                + (more.contains("query") ? "" : "query = \"todo:any or todo:none\"\n")
                + (more.contains("group_by") ? "" : "group_by = \"category\"\n")
                + (period.isEmpty() ? "" : "period = \"" + period + "\"\n")
                + more);
    return new ViewEvaluator(preferences, NO_AGENDA)
        .evaluate(
            preferences.views().getFirst(),
            List.of(FileOutline.of(Files.file("a.org", "", org))),
            TODAY)
        .blocks()
        .getFirst();
  }
}
