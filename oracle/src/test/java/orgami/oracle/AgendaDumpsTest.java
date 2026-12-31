package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.oracle.AgendaDump.Day;
import orgami.oracle.AgendaDump.Item;
import orgami.oracle.AgendaDump.Kind;
import orgami.oracle.EntriesDump.Entry;
import orgami.oracle.EntriesDump.LogMark;
import orgami.oracle.EntriesDump.Property;
import orgami.oracle.EntriesDump.Sequence;

/** The dumps of the agenda family are readable and complete. Needs no Emacs. */
class AgendaDumpsTest {
  private static final String ENTRIES = "source: x.org\nprofile: p\nactive: A\ndone:\n";
  private static final String ENTRY = "\nentry: 1\ncategory: c\npriority: 0\n";
  private static final String AGENDA =
      "source: x.org\nprofile: p\nnow: 2024-02-14 10:00\nzone: UTC\noffsets: +0000 +0100\nfirst: 2024-02-13\ndays: 3\n";
  private static final String DAY = "\nday: 2024-02-14\n";

  @Test
  void readsEveryFieldOfTheEntries() {
    EntriesDump dump =
        EntriesDump.parse(
            "# comment\nsource: x.org\nprofile: p\nsetting: org-a (\"b\" c)\nactive: A B\ndone: C\n"
                + "sequence: type A B | C\nlog: A none time\nfile-tags: :x:\noffered-tags: { a b }\n"
                + "\nentry: 3\nkeyword: C\nstate: done\ncategory: a\\\\b\npriority: -1000\n"
                + "tags: :é:f:\ninherited-tags: :x:\narchived: yes\ncommented: yes\n"
                + "property: P 0 one two\nproperty: Q 3\n"
                + "\nentry: 9\ncategory:\npriority: 0\n");

    assertEquals(
        new EntriesDump(
            "x.org",
            "p",
            Map.of("org-a", "(\"b\" c)"),
            List.of("A", "B"),
            List.of("C"),
            List.of(new Sequence("type", List.of("A", "B"), List.of("C"))),
            List.of(new LogMark("A", "none", "time")),
            List.of("x"),
            "{ a b }",
            List.of(
                new Entry(
                    3,
                    Optional.of("C"),
                    true,
                    "a\\b",
                    -1000,
                    List.of("é", "f"),
                    List.of("x"),
                    true,
                    true,
                    Map.of("P", new Property(0, "one two"), "Q", new Property(3, ""))),
                new Entry(
                    9,
                    Optional.empty(),
                    false,
                    "",
                    0,
                    List.of(),
                    List.of(),
                    false,
                    false,
                    Map.of()))),
        dump);
  }

  @Test
  void readsEveryFieldOfTheAgenda() {
    AgendaDump dump =
        AgendaDump.parse(
            AGENDA
                + "log-mode: closed\nsetting: org-a t\n"
                + DAY
                + "item: scheduled-reminder entry=1 line=2 date=2024-02-12 days=2 time=25:30"
                + " minutes=-60 keyword=A state=done diary=yes habit=yes\n"
                + "item: range entry=3 line=4 part=2/3 inactive=yes\n"
                + "item: sexp entry=5 line=6 diary=yes\ntext: Said\\u0009so\n");

    assertEquals(
        new AgendaDump(
            "x.org",
            "p",
            LocalDateTime.of(2024, 2, 14, 10, 0),
            "UTC",
            List.of("+0000", "+0100"),
            LocalDate.of(2024, 2, 13),
            3,
            List.of("closed"),
            Map.of("org-a", "t"),
            List.of(
                new Day(
                    LocalDate.of(2024, 2, 14),
                    List.of(
                        new Item(
                            Kind.SCHEDULED_REMINDER,
                            1,
                            2,
                            Optional.of(LocalDate.of(2024, 2, 12)),
                            Optional.of(2),
                            Optional.empty(),
                            Optional.of("25:30"),
                            Optional.of(-60),
                            Optional.of("A"),
                            true,
                            true,
                            true,
                            false,
                            Optional.empty()),
                        new Item(
                            Kind.RANGE,
                            3,
                            4,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.of("2/3"),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            false,
                            false,
                            false,
                            true,
                            Optional.empty()),
                        new Item(
                            Kind.SEXP,
                            5,
                            6,
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            Optional.empty(),
                            false,
                            true,
                            false,
                            false,
                            Optional.of("Said\tso")))))),
        dump);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\nentry: 1\n",
        "\nentry: x\ncategory: c\npriority: 0\n",
        "\nentry: 1\nkeyword: A\ncategory: c\npriority: 0\n",
        "\nentry: 1\nkeyword: A\nstate: open\ncategory: c\npriority: 0\n",
        ENTRY + "tags: x\n",
        ENTRY + "archived: no\n",
        ENTRY + "property: P\n",
        ENTRY + "unknown: x\n",
        ENTRY + "\n",
        "sequence: A B\n",
        "log: A time\n",
        "file-tags: \\x\n",
        "\nentry: 1\ncategory: c\npriority: 0",
      })
  void refusesUnknownEntries(String text) {
    assertThrows(IllegalArgumentException.class, () -> EntriesDump.parse(ENTRIES + text));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        DAY,
        "\nday: 2024-02-30\nitem: range entry=1 line=1\n",
        DAY + "item: other entry=1 line=1\n",
        DAY + "item: range entry=1\n",
        DAY + "item: range entry=1 line=1 line=2\n",
        DAY + "item: range entry=1 line=1 unknown=1\n",
        DAY + "item: range entry=1 line=1 word\n",
        DAY + "item: range entry=1 line=1 time=30:00\n",
        DAY + "item: range entry=1 line=1 time=9:00\n",
        "setting: org-a\n",
      })
  void refusesUnknownItems(String text) {
    assertThrows(IllegalArgumentException.class, () -> AgendaDump.parse(AGENDA + text));
  }

  @Test
  void everyRunHasOneDumpAndEveryDumpHasARun() throws IOException {
    List<String> names = AgendaRun.all().stream().map(AgendaRun::dumpName).toList();

    assertTrue(names.contains("fixtures/demo/demo.org.entries"));
    assertTrue(names.contains("fixtures/demo/demo.org.agenda"));
    assertEquals(names.size(), new TreeSet<>(names).size(), "two runs write the same dump");
    assertEquals(
        new TreeSet<>(names),
        new TreeSet<>(AgendaRun.dumped()),
        "run ./og oracle --update (oracle/README.md)");
  }

  @ParameterizedTest
  @MethodSource("orgami.oracle.AgendaRun#entriesRuns")
  void entriesAreComplete(AgendaRun run) throws IOException {
    EntriesDump dump = run.entriesDump();

    assertEquals(run.source(), dump.source());
    assertEquals(run.profile(), dump.profile());
    assertEquals(headlines(run), dump.entries().stream().map(Entry::line).toList());
    for (Entry entry : dump.entries()) {
      entry
          .keyword()
          .ifPresent(keyword ->
              assertTrue((entry.done() ? dump.done() : dump.active()).contains(keyword)));
    }
  }

  /** The items are in the days asked for and point at timestamps of the entries they name. */
  @ParameterizedTest
  @MethodSource("orgami.oracle.AgendaRun#agendaRuns")
  void agendaIsConsistentWithItsSource(AgendaRun run) throws IOException {
    AgendaDump dump = run.agendaDump();
    List<Integer> headlines = headlines(run);
    String[] lines = lines(run);
    LocalDate today = dump.now().toLocalDate();

    assertEquals(run.source(), dump.source());
    assertEquals(run.profile(), dump.profile());
    LocalDate previous = dump.first().minusDays(1);
    for (Day day : dump.days()) {
      assertTrue(day.date().isAfter(previous), "days in order");
      assertTrue(day.date().isBefore(dump.first().plusDays(dump.length())));
      previous = day.date();
      for (Item item : day.items()) {
        assertEquals(
            headlines.stream().filter(line -> line <= item.line()).reduce((a, b) -> b),
            Optional.of(item.entry()));
        assertTrue(lines[item.line() - 1].matches("(?s).*(<|\\[\\d{4}-|%%\\().*"), "a timestamp");
        item.distance()
            .ifPresent(distance -> {
              assertEquals(today, day.date(), "reminders are for today");
              assertEquals(
                  (long) distance, Math.abs(ChronoUnit.DAYS.between(item.date().get(), today)));
            });
      }
    }
    assertFalse(dump.days().isEmpty() && !run.source().startsWith("hidden"), "an empty agenda");
  }

  /**
   * Returns the lines of the headlines. A line that starts with stars and a space is a headline
   * wherever it is (plan/ORG-FORMAT.md §1), so finding them needs no parser.
   */
  private static List<Integer> headlines(AgendaRun run) throws IOException {
    String[] lines = lines(run);
    List<Integer> found = new ArrayList<>();
    for (int i = 0; i < lines.length; i++) {
      if (lines[i].matches("(?s)\\*+ .*")) {
        found.add(i + 1);
      }
    }
    return found;
  }

  private static String[] lines(AgendaRun run) throws IOException {
    return Files.readString(run.file(), StandardCharsets.UTF_8)
        .replaceFirst("^\\uFEFF", "")
        .split("\n", -1);
  }
}
