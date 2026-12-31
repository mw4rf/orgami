package orgami.engine.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;

/** The index from a day to the inactive timestamps that name it. */
class NamedDayTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 14);

  private static final String TEXT =
      """
      #+title: Not here [2024-02-14 Wed]
      Before [2024-02-14 Wed].
      * Title [2024-02-14 Wed 10:00]
      CLOSED: [2024-02-14 Wed 11:00]
      :PROPERTIES:
      :CREATED:  [2024-02-14 Wed]
      :LAST_REPEAT: [2024-02-14 Wed 11:00]
      :END:
      :LOGBOOK:
      - State "DONE"       from "TODO"       [2024-02-14 Wed 11:00] \\\\
        As said on [2024-02-14 Wed].
      - Rescheduled from "[2024-02-14 Wed]" on [2024-02-14 Wed 12:00]
      - Seen again [2024-02-14 Wed]
      CLOCK: [2024-02-14 Wed 14:00]--[2024-02-14 Wed 15:30] =>  1:30
      :END:
      - Paid on [2024-02-14 Wed]
      - Note taken on [2024-02-14 Wed 10:00]
      - State "DONE"       from "TODO"       [2024-02-14 Wed 11:00]
      ** Child <2024-02-14 Wed> [2024-02-13 Tue +1d]
      | cell | [2024-02-12 Mon]--[2024-02-16 Fri] |
      #+begin_src text
      [2024-02-14 Wed]
      #+end_src
      * Wrong [2024-02-30 Fri] [2024-02-16 Fri]--[2024-02-14 Wed]
      """;

  @Test
  void whatNamesADayIsFoundAndWhatOrgWroteIsKnown() {
    FileIndex index = index("a.org", TEXT);

    assertEquals(
        List.of(
            "2 file",
            "3 Title",
            "6 Title",
            "7 Title logged",
            "10 Title logged",
            "11 Title",
            "12 Title logged",
            "12 Title logged",
            "13 Title logged",
            "16 Title",
            "17 Title logged",
            "18 Title logged",
            "20 Child"),
        lines(index, DAY));
    // A repeater adds no day, and a range that ends before it starts has its first day.
    assertEquals(List.of("19 Child", "20 Child"), lines(index, DAY.minusDays(1)));
    assertEquals(List.of("20 Child", "24 Wrong"), lines(index, DAY.plusDays(2)));
    assertEquals(List.of(), lines(index, DAY.plusDays(3)));
  }

  @Test
  void aLongRangeIsOnEachOfItsDays() {
    FileIndex index = index("a.org", "* A\n[1000-01-01 Wed]--[9999-12-31 Fri]\n");

    assertEquals(List.of("2 A"), lines(index, LocalDate.of(1000, 1, 1)));
    assertEquals(List.of("2 A"), lines(index, DAY));
    assertEquals(List.of("2 A"), lines(index, LocalDate.of(9999, 12, 31)));
  }

  /** A changed file is indexed again; the others are the same objects. */
  @Test
  void aDateComesAndGoesWithItsFile() {
    FileIndex other = index("b.org", "* B [2024-02-14 Wed]\n");
    WorkspaceIndex index = WorkspaceIndex.of(List.of(index("a.org", "* A\n"), other));
    assertEquals(List.of("b.org"), paths(index));

    index = index.with(index("a.org", "* A\nSee [2024-02-14 Wed].\n"));
    assertEquals(List.of("a.org", "b.org"), paths(index));
    assertSame(other, index.file(Path.of("b.org")).orElseThrow());

    index = index.with(index("a.org", "* A\nSee .\n"));
    assertEquals(List.of("b.org"), paths(index));
    assertEquals(List.of(), paths(index.without(Path.of("b.org"))));
  }

  /** The search {@code inactive:} looks at the entries themselves, and finds what the index has. */
  @Test
  void theIndexHasTheEntriesOfTheSearch() throws IOException {
    List<FileIndex> files = new ArrayList<>(List.of(index("a.org", TEXT)));
    Path cases = Path.of(System.getProperty("orgami.agenda.directory"));
    for (String name : List.of("places", "times", "ranges", "log")) {
      String file = "inactive-" + name + ".org";
      files.add(index(file, java.nio.file.Files.readString(cases.resolve(file))));
    }
    int count = 0;
    for (int i = -10; i < 20; i++) {
      LocalDate day = DAY.plusDays(i);
      QueryMatcher matcher =
          new QueryMatcher(
              assertInstanceOf(
                      ParsedQuery.Valid.class, QueryParser.parse("inactive:" + day, List.of()))
                  .query(),
              List.of(),
              DAY,
              DayOfWeek.MONDAY);
      for (FileIndex file : files) {
        List<EntryInfo> held =
            file.naming(day).stream().flatMap(named -> named.entry().stream()).distinct().toList();
        count += held.size();
        assertEquals(
            file.outline().entries().stream().filter(matcher).toList(),
            held,
            file.outline().file().path() + " " + day);
      }
    }
    assertTrue(count > 50, "" + count);
  }

  @Test
  void theDescriptionHasNoContent() {
    NamedDay named = index("a.org", "* MARKER [2024-02-14 Wed]\n").naming(DAY).getFirst();

    assertFalse(named.toString().contains("MARKER"));
    assertTrue(named.names(DAY));
  }

  private static FileIndex index(String path, String text) {
    return FileIndex.of(Files.file(path, "", text));
  }

  private static List<String> paths(WorkspaceIndex index) {
    return index.naming(DAY).stream()
        .map(named -> named.entry().orElseThrow().file().path().toString())
        .toList();
  }

  private static List<String> lines(FileIndex index, LocalDate day) {
    var source = index.outline().file().document().source();
    return index.naming(day).stream()
        .map(named ->
            (source.positionAt(named.stamp().start()).line() + 1)
                + " "
                + named.entry().map(entry -> entry.title().split(" ")[0]).orElse("file")
                + (named.logged() ? " logged" : ""))
        .toList();
  }
}
