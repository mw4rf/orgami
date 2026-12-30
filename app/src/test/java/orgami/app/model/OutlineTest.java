package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.BodyLine;
import orgami.app.model.ListItem.Branch;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.FileText;
import orgami.app.model.ListItem.Notice;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.Query;
import orgami.engine.query.QueryError;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;

@ExtendWith(HeadlessFx.class)
class OutlineTest {
  private static final String TREE =
      """
      * a
      ** b
      *** c
      **** d
      ***** e
      ****** f
      ** g
      * h
      *** i
      """;

  private final Preferences preferences = SampleAgenda.preferences();
  private final Messages messages = Messages.load(Language.ENGLISH);

  private Outline outline(String text, boolean bodies) {
    return Outline.of(
        SampleAgenda.outline(preferences, text),
        new ViewRows(preferences, messages, SampleAgenda.TODAY),
        messages,
        bodies);
  }

  private Outline outline(String text) {
    return outline(text, false);
  }

  /** Returns the lines as text: the depth, the fold and the title. */
  private static String lines(AgendaList list) {
    return list.items().stream()
        .map(item ->
            switch (item) {
              case EntryRow row -> {
                Branch branch = row.branch().orElseThrow();
                yield branch.depth()
                    + switch (branch.state()) {
                      case LEAF -> " ";
                      case CLOSED -> "+";
                      case OPEN -> "-";
                    }
                    + row.plainTitle();
              }
              case BodyLine line -> line.depth() + "|" + line.plain();
              case FileText _ -> "file";
              case Notice _ -> "notice";
              default -> throw new AssertionError(item);
            })
        .collect(Collectors.joining(" / "));
  }

  private static String initially(Outline outline) {
    return lines(outline.shown(outline.initial()));
  }

  /** The levels count stars, as in Org: i has three, although only one entry is around it. */
  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '"',
      textBlock =
          """
          overview,       0+a / 0+h
          fold,           0+a / 0+h
          show2levels,    0-a / 1+b / 1 g / 0+h
          show3levels,    0-a / 1-b / 2+c / 1 g / 0-h / 1 i
          show4levels,    0-a / 1-b / 2-c / 3+d / 1 g / 0-h / 1 i
          show5levels,    0-a / 1-b / 2-c / 3-d / 4+e / 1 g / 0-h / 1 i
          content,        0-a / 1-b / 2-c / 3-d / 4-e / 5 f / 1 g / 0-h / 1 i
          showall,        0-a / 1-b / 2-c / 3-d / 4-e / 5 f / 1 g / 0-h / 1 i
          showeverything, 0-a / 1-b / 2-c / 3-d / 4-e / 5 f / 1 g / 0-h / 1 i
          """)
  void theFirstFoldingIsThatOfTheFile(String option, String expected) {
    assertEquals(expected, initially(outline("#+STARTUP: " + option + "\n" + TREE)));
  }

  @Test
  void aPropertyAndTheArchiveTagFoldAnEntryOnItsOwn() {
    String text =
        """
        * folded
        :PROPERTIES:
        :VISIBILITY: folded
        :END:
        ** a
        * children
        :PROPERTIES:
        :VISIBILITY: children
        :END:
        ** b
        *** c
        * everything
        :PROPERTIES:
        :VISIBILITY: all
        :END:
        ** d
        *** e
        * old :ARCHIVE:
        ** f
        """;
    String all = "0+folded / 0-children / 1+b / 0-everything / 1-d / 2 e / 0+old";
    assertEquals(all, initially(outline("#+STARTUP: showall\n" + text)));
    assertEquals(all, initially(outline("#+STARTUP: overview\n" + text)));
    // As in Org.
    assertEquals(
        "0-folded / 1 a / 0-children / 1-b / 2 c / 0-everything / 1-d / 2 e / 0-old / 1 f",
        initially(outline("#+STARTUP: showeverything\n" + text)));
  }

  @Test
  void anEntryIsFoldedAloneOrWithWhatIsInIt() {
    Outline outline = outline(TREE);
    EntryInfo a = outline.file().orElseThrow().entries().get(0);
    EntryInfo d = outline.file().orElseThrow().entries().get(3);
    BitSet all = outline.everything();

    BitSet once = outline.with(all, a, false, false);
    assertEquals("0+a / 0-h / 1 i", lines(outline.shown(once)));
    assertEquals(
        lines(outline.shown(all)), lines(outline.shown(outline.with(once, a, true, false))));
    BitSet deep = outline.with(all, a, false, true);
    assertEquals(
        "0-a / 1+b / 1 g / 0-h / 1 i", lines(outline.shown(outline.with(deep, a, true, false))));

    assertSame(d, outline.inSight(all, d));
    assertSame(a, outline.inSight(deep, d));
    assertSame(
        outline.file().orElseThrow().entries().get(1),
        outline.inSight(outline.with(deep, a, true, false), d));
  }

  @Test
  void anotherStateOfTheFileKeepsWhatIsUnfolded() {
    Outline before = outline("#+STARTUP: overview\n" + TREE);
    List<EntryInfo> entries = before.file().orElseThrow().entries();
    BitSet open = before.with(before.initial(), entries.get(0), true, false);
    open = before.with(open, entries.get(7), true, false);

    Outline after =
        outline("#+STARTUP: overview\n* new\n** inside\n" + TREE.replace("** b\n", "** b\ntext\n"));
    int[] places = after.placesOf(before);
    assertArrayEquals(new int[] {2, 3, 4, 5, 6, 7, 8, 9, 10}, places);
    assertEquals(
        "0+new / 0-a / 1+b / 1 g / 0-h / 1 i", lines(after.shown(after.carried(open, places))));
  }

  @Test
  void textIsShownWithoutItsSyntaxAndWithoutDrawers() {
    String text =
        """
        #+TITLE: T
        # a comment

        Words *before* the entries.

        * TODO a
        SCHEDULED: <2026-12-02 Wed>
        :PROPERTIES:
        :ID: x
        :END:
        :LOGBOOK:
        - State "TODO" from "DONE" [2026-12-02 Wed 11:15]
        :END:

        First *line* and a [[https://example.org][link]].
        - item
          - nested
        | table |
        * b
        ** c
        only one
        """;
    assertEquals(
        "file / 0|Words before the entries. / 0 a / 0-b / 1 c", initially(outline(text, false)));
    Outline outline = outline(text, true);
    assertEquals(
        "file / 0|Words before the entries. / 0 a"
            + " / 0|First line and a link. / 0|- item / 0|  - nested …"
            + " / 0-b / 1 c / 1|only one",
        initially(outline));
    AgendaList shown = outline.shown(outline.initial());
    assertEquals(3, shown.rows());
    assertFalse(shown.isRow(1));

    assertEquals("notice", initially(outline("#+TITLE: T\n")));
    assertEquals("file / 0|text / notice", initially(outline("text\n")));
  }

  @Test
  void structureHasNoStateAndTheColumnsDoNotMove() {
    Outline outline =
        outline("* H\n** TODO [#A] Call :visio:\nDEADLINE: <2026-12-04 Fri>\n*** Part\n");
    AgendaList closed = outline.shown(new BitSet());
    EntryRow heading = (EntryRow) closed.items().getFirst();
    assertTrue(heading.keyword().isEmpty() && heading.dates().isEmpty());
    assertEquals("H, level 1, folded, 1 entry inside", heading.description());
    AgendaList open = outline.shown(outline.everything());
    assertEquals(open.dates(), closed.dates());
    assertEquals(open.keywords(), closed.keywords());
    EntryRow call = (EntryRow) open.items().get(1);
    assertEquals("A", call.priority().orElseThrow().text());
    assertEquals("Friday", call.dates().getFirst().text());
    assertEquals("visio", call.tags().getFirst().name());
    // A row that is folded otherwise does not look the same.
    assertFalse(heading.looksLike((EntryRow) open.items().getFirst()));
  }

  @Test
  void descriptionsHaveNoContent() {
    Outline outline = outline("secret\n* secret\nsecret\n** secret\n", true);
    assertFalse((outline + "" + outline.shown(outline.everything()).items()).contains("secret"));
  }

  // --- Filter ----------------------------------------------------------------

  private Outline filtered(Outline outline, String query) {
    Query parsed =
        switch (QueryParser.parse(query, preferences.properties())) {
          case ParsedQuery.Valid(Query valid) -> valid;
          case ParsedQuery.Invalid(QueryError error) -> throw new AssertionError(error);
        };
    return outline.filtered(
        new QueryMatcher(
            parsed, preferences.properties(), SampleAgenda.TODAY, preferences.agenda().weekStart()),
        messages);
  }

  private static List<EntryRow> rows(AgendaList list) {
    return list.items().stream()
        .filter(EntryRow.class::isInstance)
        .map(EntryRow.class::cast)
        .toList();
  }

  private static boolean isContext(EntryRow row) {
    return row.branch().orElseThrow().context();
  }

  /**
   * What stays is the result of the same query in Search, for this file alone, with what these
   * entries are in and nothing else.
   */
  @Test
  void aFilterLeavesTheResultOfTheQueryAndWhatItIsIn() {
    Random random = new Random(20_261_202);
    List<String> queries =
        List.of(
            "todo:TODO",
            "todo:any",
            "todo:none",
            "done",
            "tag:x",
            "tag:x and not tag:y",
            "word",
            "word or done",
            "prio:A",
            "sched:any",
            "sched:<=today",
            "not (todo:any or tag:y)");
    int around = 0;
    int left = 0;
    for (int run = 0; run < 400; run++) {
      FileOutline file = SampleAgenda.outline(preferences, generated(random));
      Outline outline =
          Outline.of(
              file, new ViewRows(preferences, messages, SampleAgenda.TODAY), messages, false);
      String query = queries.get(random.nextInt(queries.size()));
      Set<EntryInfo> found = Collections.newSetFromMap(new IdentityHashMap<>());
      SampleAgenda.evaluate(SampleAgenda.view(query, NamedGroup.NONE), file)
          .blocks()
          .getFirst()
          .groups()
          .forEach(group -> group.rows().forEach(row -> found.add(row.entry())));
      Set<EntryInfo> expected = Collections.newSetFromMap(new IdentityHashMap<>());
      for (EntryInfo entry : found) {
        for (Optional<EntryInfo> at = Optional.of(entry); at.isPresent(); at = at.get().parent()) {
          expected.add(at.get());
        }
      }

      Outline filtered = filtered(outline, query);
      List<EntryRow> rows = rows(filtered.shown(filtered.everything()));

      // In the order of the file.
      assertEquals(
          file.entries().stream().filter(expected::contains).toList(),
          rows.stream().map(EntryRow::entry).toList());
      assertEquals(
          file.entries().stream().filter(found::contains).toList(),
          rows.stream().filter(row -> !isContext(row)).map(EntryRow::entry).toList());
      assertEquals(found.size(), filtered.matches());
      for (EntryInfo entry : file.entries()) {
        assertEquals(expected.contains(entry), filtered.contains(entry));
      }
      around += (int) rows.stream().filter(OutlineTest::isContext).count();
      left += file.entries().size() - rows.size();
    }
    assertTrue(around > 200 && left > 2000, around + " around, " + left + " left out");
  }

  /** Levels are skipped, as Org allows, and some entries are archived or commented. */
  private static String generated(Random random) {
    StringBuilder text = new StringBuilder(random.nextBoolean() ? "#+FILETAGS: :z:\nword\n" : "");
    int entries = random.nextInt(25);
    for (int i = 0; i < entries; i++) {
      text.repeat("*", 1 + random.nextInt(5));
      text.append(pick(random, "", "", " TODO", " WAIT", " DONE"));
      text.append(pick(random, "", "", "", " [#A]", " [#C]"));
      text.append(pick(random, "", "", "", "", "", "", " COMMENT"));
      text.append(" entry ").append(i).append(pick(random, "", "", "", " word"));
      text.append(pick(random, "", "", "", " :x:", " :y:", " :x:y:", " :ARCHIVE:")).append('\n');
      text.append(
          pick(
              random,
              "",
              "",
              "",
              "SCHEDULED: <2026-12-02 Wed>\n",
              "SCHEDULED: <2026-12-09 Wed +1w>\n",
              "Some text with a word.\n"));
    }
    return text.toString();
  }

  private static String pick(Random random, String... choices) {
    return choices[random.nextInt(choices.length)];
  }

  @Test
  void whatIsAroundAnEntryFoundIsMarked() {
    Outline outline =
        outline(
            "Before\n* a\nBody of a.\n** b\n*** TODO c\nBody of c.\n**** d\n** e\n* TODO f\n** g\n",
            true);
    Outline filtered = filtered(outline, "todo:TODO");
    BitSet all = filtered.everything();

    // What is in c does not stay, so there is nothing to unfold in it.
    assertEquals("0-a / 1-b / 2 c / 2|Body of c. / 0 f", lines(filtered.shown(all)));
    assertEquals(
        List.of(true, true, false, false),
        rows(filtered.shown(all)).stream().map(OutlineTest::isContext).toList());
    assertEquals(
        List.of(
            "level 1, unfolded, contains an entry found",
            "level 2, unfolded, contains an entry found",
            "level 3",
            "level 1"),
        rows(filtered.shown(all)).stream()
            .map(row -> row.branch().orElseThrow().description())
            .toList());
    assertEquals(2, filtered.matches());

    EntryInfo a = rows(filtered.shown(all)).getFirst().entry();
    assertEquals("0+a / 0 f", lines(filtered.shown(filtered.with(all, a, false, false))));
    assertEquals("notice", lines(filtered(outline, "tag:none").shown(new BitSet())));
    // The columns stay where they are.
    assertEquals(outline.shown(all).keywords(), filtered.shown(all).keywords());
    // The whole outline is what it was.
    assertEquals("file / 0|Before / 0+a / 0|Body of a. / 0+f", lines(outline.shown(new BitSet())));
  }
}
