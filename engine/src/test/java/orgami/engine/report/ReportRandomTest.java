package orgami.engine.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.TypedProperty.Type;
import orgami.engine.query.ComputedDays;
import orgami.engine.query.DateField;
import orgami.engine.query.GroupKey;
import orgami.engine.query.Grouping;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;
import orgami.engine.settings.OrgFile;

/**
 * Totals of random entries against a second computation, which adds up what the test wrote in the
 * file and never reads the file.
 */
class ReportRandomTest {
  private static final String PREFERENCES =
      "[[property]]\nkey = \"Cost\"\ntype = \"decimal\"\ninherit = true\n"
          + "[[property]]\nkey = \"Time\"\ntype = \"duration\"\n";
  private static final LocalDate TODAY = LocalDate.of(2026, 4, 16);
  private static final String MISSING = "missing";

  /**
   * An entry as it is written.
   *
   * @param cents the cost in hundredths; -1 if there is none, -2 if it is not valid
   * @param seconds the time, with the same exceptions
   */
  private record Written(
      boolean done, String category, List<String> tags, LocalDate closed, int cents, int seconds) {}

  /** A sum without decimals: hundredths or seconds. */
  private record Naive(long sum, int entries, int values, int invalid) {
    private static final Naive ZERO = new Naive(0, 0, 0, 0);

    private Naive plus(int value) {
      return new Naive(
          sum + Math.max(value, 0),
          entries + 1,
          values + (value >= 0 ? 1 : 0),
          invalid + (value == -2 ? 1 : 0));
    }
  }

  @Test
  void theTotalsEqualAnIndependentComputation() {
    int groups = 0;
    for (long seed = 0; seed < 200; seed++) {
      Random random = new Random(seed);
      List<Written> entries = new ArrayList<>();
      StringBuilder text = new StringBuilder();
      int depth = 0;
      for (int i = random.nextInt(40); i > 0; i--) {
        depth = 1 + random.nextInt(depth + 1);
        entries.add(write(random, depth, text));
      }
      OrgFile file =
          Files.file("a.org", "[tags]\ninherit = false\n" + PREFERENCES, text.toString());

      groups += check(seed, file, entries, "todo:any or todo:none", _ -> true);
      groups += check(seed, file, entries, "done", Written::done);
      groups += check(seed, file, entries, "tag:x", entry -> entry.tags().contains("x"));
      groups +=
          check(
              seed,
              file,
              entries,
              "closed:last-month",
              entry -> entry.done() && entry.closed().getMonthValue() == 3);
    }
    assertTrue(groups > 1000, "too few groups: " + groups);
  }

  private static int check(
      long seed, OrgFile file, List<Written> all, String query, Predicate<Written> matches) {
    List<Written> entries = all.stream().filter(matches).toList();
    int groups = 0;
    for (Type type : List.of(Type.DECIMAL, Type.DURATION)) {
      String message = "seed " + seed + ", " + query + ", " + type;
      Function<Grouping, Report> report = grouping -> report(file, query, grouping, type);
      groups +=
          compare(
              message,
              report.apply(Grouping.CATEGORY),
              entries,
              entry -> List.of(entry.category()),
              type);
      groups +=
          compare(
              message,
              report.apply(Grouping.TAG),
              entries,
              entry -> entry.tags().isEmpty() ? List.of(MISSING) : entry.tags(),
              type);
      groups +=
          compare(
              message,
              report.apply(
                  Grouping.month(DateField.CLOSED, ComputedDays.of(Preferences.DEFAULTS, TODAY))),
              entries,
              entry -> List.of(entry.done() ? entry.closed().toString().substring(0, 7) : MISSING),
              type);
    }
    return groups;
  }

  private static int compare(
      String message,
      Report report,
      List<Written> entries,
      Function<Written, List<String>> keys,
      Type type) {
    TreeMap<String, Naive> expected = new TreeMap<>();
    Naive total = Naive.ZERO;
    for (Written entry : entries) {
      int value = type == Type.DECIMAL ? entry.cents() : entry.seconds();
      total = total.plus(value);
      for (String key : keys.apply(entry)) {
        expected.merge(key, Naive.ZERO.plus(value), (sum, _) -> sum.plus(value));
      }
    }
    TreeMap<String, Naive> found = new TreeMap<>();
    report.lines().forEach(line -> found.put(name(line.key()), naive(line.total())));

    assertEquals(expected, found, message);
    assertEquals(total, naive(report.total()), message);
    return found.size();
  }

  private static Naive naive(Total total) {
    long sum =
        (total.type() == Type.DECIMAL ? total.sum().movePointRight(2) : total.sum())
            .longValueExact();
    assertEquals(total.entries() - total.values() - total.invalid().size(), total.missing());
    return new Naive(sum, total.entries(), total.values(), total.invalid().size());
  }

  private static String name(GroupKey key) {
    return switch (key) {
      case GroupKey.Named(String name) -> name;
      case GroupKey.Month(var month) -> month.toString();
      case GroupKey.Missing _ -> MISSING;
      default -> throw new AssertionError("another key");
    };
  }

  private static Written write(Random random, int depth, StringBuilder text) {
    boolean done = random.nextBoolean();
    String category = "c" + random.nextInt(4);
    List<String> tags =
        List.of("x", "y", "z").stream().filter(_ -> random.nextInt(3) == 0).toList();
    LocalDate closed = LocalDate.of(2026, 2, 1).plusDays(random.nextInt(80));
    text.append("*".repeat(depth)).append(done ? " DONE" : " TODO").append(" entry");
    if (!tags.isEmpty()) {
      text.append(" :").append(String.join(":", tags)).append(':');
    }
    text.append('\n');
    if (done) {
      text.append("CLOSED: [" + closed + "]\n");
    }
    text.append(":PROPERTIES:\n:CATEGORY: " + category + "\n");
    int cents = random.nextInt(4) - 2;
    if (cents >= 0) {
      cents = random.nextInt(100_000);
      int rest = cents % 100;
      text.append(":Cost: " + cents / 100 + (rest < 10 ? ".0" : ".") + rest + "\n");
    } else if (cents == -2) {
      text.append(":Cost: 1,5\n");
    }
    int seconds = random.nextInt(4) - 2;
    if (seconds >= 0) {
      int hours = random.nextInt(200);
      int minutes = 10 + random.nextInt(50);
      seconds = hours * 3600 + minutes * 60;
      text.append(
          random.nextBoolean()
              ? ":Time: " + hours + ":" + minutes + "\n"
              : ":Time: " + hours + "h " + minutes + "min\n");
    } else if (seconds == -2) {
      text.append(":Time: soon\n");
    }
    text.append(":END:\n");
    return new Written(done, category, tags, closed, cents, seconds);
  }

  private static Report report(OrgFile file, String query, Grouping grouping, Type type) {
    var properties = file.settings().properties();
    var parsed = assertInstanceOf(ParsedQuery.Valid.class, QueryParser.parse(query, properties));
    return Report.of(
        List.of(FileOutline.of(file)),
        new QueryMatcher(parsed.query(), properties, TODAY, DayOfWeek.MONDAY),
        grouping,
        type == Type.DECIMAL ? "Cost" : "Time",
        type);
  }
}
