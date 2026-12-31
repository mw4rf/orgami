package orgami.engine.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.journal.DayLinks.Row;
import orgami.engine.links.Backlinks;
import orgami.engine.links.FoundLink;
import orgami.engine.links.LinkIndex;
import orgami.engine.links.LinkResolver;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.Preferences;

class DayLinksTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();
  private static final LocalDate DAY = LocalDate.of(2024, 2, 14);
  private static final String TREE = "notes.daily.mode = \"datetree\"\n";

  private static final String OTHER =
      """
      Before [2024-02-14 Wed] and [2024-02-14 Wed].
      * TODO [#A] Call of [2024-02-14 Wed] :tag:
        Again on [2024-02-14 Wed].
      * Meeting
      CLOSED: [2024-02-14 Wed 09:00]
      :LOGBOOK:
      - State "DONE"       from "TODO"       [2024-02-14 Wed 09:00]
      :END:
         What was said on [2024-02-14 Wed 10:00], in short.\s\s
      * Done
      CLOSED: [2024-02-14 Wed 09:00]
      :PROPERTIES:
      :LAST_REPEAT: [2024-02-14 Wed 09:00]
      :END:
      :LOGBOOK:
      - Note taken on [2024-02-14 Wed 09:00]
      CLOCK: [2024-02-14 Wed 08:00]--[2024-02-14 Wed 09:00] =>  1:00
      :END:
      * Linking
      See [[id:the-day][that day]] and id:the-day.
      As 2024-02-14 shows.
      """;

  private static final String FILE =
      """
      :PROPERTIES:
      :ID: the-day
      :END:
      #+title: 2024-02-14
      My own [2024-02-14 Wed] and id:the-day.
      """;

  @Test
  void aNoteOfItsOwnFileHasTheThreeLists() {
    DayLinks found = find("", Map.of("a.org", OTHER, "journal/2024-02-14.org", FILE), DAY);

    assertEquals(
        List.of("a.org:20 Linking | See [[id:the-day][that day]] and id:the-day."),
        lines(found.links()));
    assertEquals(
        List.of(
            "a.org:1 file | Before [2024-02-14 Wed] and [2024-02-14 Wed].",
            "a.org:2 Call | Call of [2024-02-14 Wed]",
            "a.org:9 Meeting | What was said on [2024-02-14 Wed 10:00], in short."),
        lines(found.dates()));
    assertEquals(List.of("a.org:21 Linking | As 2024-02-14 shows."), lines(found.mentions()));
    assertEquals(1, found.mentioned());
    Row row = found.links().getFirst();
    assertEquals(ROOT.resolve("a.org"), row.path());
    assertEquals(OTHER.indexOf("[[id:"), row.offset());
  }

  /** What is under the heading of the day is its note; the rest of the file is not. */
  @Test
  void aDayOfADateTreeIsItsHeading() {
    String journal =
        """
        * 2024
        ** 2024-02 February
        *** 2024-02-14 Wednesday
        :PROPERTIES:
        :ID: the-day
        :END:
        Own [2024-02-14 Wed].
        **** Below id:the-day [2024-02-14 Wed]
        *** 2024-02-15 Thursday
        As on [2024-02-14 Wed], id:the-day.
        """;
    DayLinks found = find(TREE, Map.of("a.org", OTHER, "journal.org", journal), DAY);

    assertEquals(
        List.of(
            "a.org:20 Linking | See [[id:the-day][that day]] and id:the-day.",
            "journal.org:10 2024-02-15 | As on [2024-02-14 Wed], id:the-day."),
        lines(found.links()));
    assertEquals(4, found.dates().size());
    assertEquals(
        "journal.org:10 2024-02-15 | As on [2024-02-14 Wed], id:the-day.",
        lines(found.dates()).getLast());
  }

  @Test
  void aDayWithoutANoteHasTheDatesOnlyAndTheLinksOfTheCaller() {
    Map<String, String> texts = Map.of("a.org", OTHER);
    WorkspaceIndex index = index(texts);
    List<FoundLink> links =
        FoundLink.all(index.file(ROOT.resolve("a.org")).orElseThrow().outline());

    DayLinks without = find("", index, DAY, List.of());
    assertEquals(List.of(), without.links());
    assertEquals(List.of(), without.mentions());
    assertEquals(3, without.dates().size());

    // In any order, and also beside the links to the note.
    assertEquals(
        List.of("a.org:20 Linking | See [[id:the-day][that day]] and id:the-day."),
        lines(find("", index, DAY, links.reversed()).links()));
    WorkspaceIndex both = index(Map.of("a.org", OTHER, "journal/2024-02-14.org", FILE));
    assertEquals(1, find("", both, DAY, links).links().size());
  }

  @Test
  void thePreferencesChooseTheLists() {
    Map<String, String> texts = Map.of("a.org", OTHER, "journal/2024-02-14.org", FILE);

    assertEquals("1 0 0", sizes(find("ui.journal.linked = [\"links\"]", texts, DAY)));
    assertEquals("0 3 0", sizes(find("ui.journal.linked = [\"dates\"]", texts, DAY)));
    assertEquals("0 0 1", sizes(find("ui.journal.linked = [\"mentions\"]", texts, DAY)));
    assertTrue(find("ui.journal.linked = []", texts, DAY).isEmpty());
    assertEquals("1 3 0", sizes(find("links.mentions = false", texts, DAY)));
    // Then the file of the day is one among others.
    assertEquals("0 4 0", sizes(find("notes.daily.mode = \"off\"", texts, DAY)));
  }

  @Test
  void aDroppedQuestionHasNoAnswer() {
    WorkspaceIndex index = index(Map.of("a.org", OTHER));
    Preferences preferences = Preferences.DEFAULTS;

    assertTrue(
        DayLinks.of(
                index,
                backlinks(index),
                DAY,
                new NoteWriter(preferences, () -> "x").daily(index, List.of(ROOT), DAY),
                List.of(),
                preferences,
                () -> true)
            .isEmpty());
  }

  @Test
  void theDescriptionsHaveNoContent() {
    DayLinks found = find("", Map.of("a.org", "* MARKER [2024-02-14 Wed]\n"), DAY);

    assertEquals("DayLinks[links=0, dates=1, mentions=0]", found.toString());
    assertFalse(found.dates().toString().contains("MARKER"));
  }

  /** 10,000 entries of 20 files, with 2,000 inactive dates over 100 days. */
  @Test
  void aLargeWorkspaceIsFast() {
    List<String> texts = IntStream.range(0, 20).mapToObj(DayLinksTest::large).toList();
    List<orgami.engine.settings.OrgFile> files =
        IntStream.range(0, 20)
            .mapToObj(i -> Files.file(ROOT.resolve(i + ".org").toString(), "", texts.get(i)))
            .toList();
    double build = 0;
    double one = 0;
    double days = 0;
    double all = 0;
    WorkspaceIndex index = WorkspaceIndex.EMPTY;
    for (int round = 0; round < 15; round++) {
      long start = System.nanoTime();
      index = WorkspaceIndex.of(files.stream().map(FileIndex::of).toList());
      build = millis(start);
      start = System.nanoTime();
      index = index.with(FileIndex.of(files.getFirst()));
      one = millis(start);
      start = System.nanoTime();
      WorkspaceIndex asked = index;
      long named =
          asked.files().stream()
              .mapToLong(file -> orgami.engine.index.NamedDayMeasure.count(file))
              .sum();
      days = millis(start);
      assertEquals(2_000, named);
      Backlinks backlinks = backlinks(index);
      start = System.nanoTime();
      DayLinks found = find("", index, DAY, List.of(), backlinks);
      all = millis(start);
      assertEquals(20, found.dates().size());
    }
    System.out.printf(
        Locale.ROOT,
        "MEASURE index of 10,000 entries: %.1f ms, of which its days: %.1f ms; one file of 500:"
            + " %.1f ms; what is linked to a day: %.1f ms%n",
        build,
        days,
        one,
        all);
    assertTrue(all < 500, "" + all);
  }

  private static double millis(long start) {
    return (System.nanoTime() - start) / 1e6;
  }

  private static String large(int file) {
    StringBuilder text = new StringBuilder("#+title: File " + file + "\n");
    for (int entry = 0; entry < 500; entry++) {
      text.append("* TODO Entry ").append(entry).append("\nSome words of a text.\n");
      if (entry % 5 == 0) {
        text.append("Said on [" + DAY.plusDays(entry / 5) + " Wed].\n");
      }
    }
    return text.toString();
  }

  private static String sizes(DayLinks found) {
    return found.links().size() + " " + found.dates().size() + " " + found.mentions().size();
  }

  private static List<String> lines(List<Row> rows) {
    return rows.stream()
        .map(row ->
            ROOT.relativize(row.path()).toString().replace('\\', '/')
                + ":"
                + (row.file().file().document().source().positionAt(row.offset()).line() + 1)
                + " "
                + row.entry().map(entry -> entry.title().split(" ")[0]).orElse("file")
                + " | "
                + row.text())
        .toList();
  }

  private static DayLinks find(String preferences, Map<String, String> texts, LocalDate day) {
    return find(preferences, index(texts), day, List.of());
  }

  private static DayLinks find(
      String preferences, WorkspaceIndex index, LocalDate day, Collection<FoundLink> toDay) {
    return find(preferences, index, day, toDay, backlinks(index));
  }

  private static DayLinks find(
      String preferences,
      WorkspaceIndex index,
      LocalDate day,
      Collection<FoundLink> toDay,
      Backlinks backlinks) {
    Preferences read = Files.preferences(preferences);
    return DayLinks.of(
        index,
        backlinks,
        day,
        new NoteWriter(read, () -> "x").daily(index, List.of(ROOT), day),
        toDay,
        read,
        () -> false);
  }

  private static Backlinks backlinks(WorkspaceIndex index) {
    return Backlinks.of(
        new LinkResolver(
            LinkIndex.of(index), List.of(ROOT), Path.of("/home/anna").toAbsolutePath()));
  }

  private static WorkspaceIndex index(Map<String, String> texts) {
    return WorkspaceIndex.of(
        texts.entrySet().stream()
            .map(text ->
                FileIndex.of(
                    Files.file(ROOT.resolve(text.getKey()).toString(), "", text.getValue())))
            .toList());
  }
}
