package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeout;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Block;
import orgami.orgcore.tree.CheckboxState;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.FileKeyword;
import orgami.orgcore.tree.FootnoteDefinition;
import orgami.orgcore.tree.KeywordLine;
import orgami.orgcore.tree.ListItem;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.PlainList;
import orgami.orgcore.tree.Table;
import orgami.orgcore.tree.TableRow;
import orgami.orgcore.tree.Trees;

/**
 * Where elements start and end. In the bodies of the tables below, {@code /} ends a line. The
 * expectations are what Org 9.8.7 reads, except where a comment says otherwise.
 */
class SectionParserTest {
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "#+begin_quote/a//- b/#+end_quote;"
            + "quote-block 1-5, paragraph 2-2, plain-list 4-4, item 4-4, paragraph 4-4",
        "#+begin_src java/- a/#+END_SRC;src-block 1-3",
        "#+begin_comment/- a/#+end_comment;comment-block 1-3",
        "#+begin_export html/- a/#+end_export;export-block 1-3",
        "#+begin_example/- a/#+end_example;example-block 1-3",
        "#+begin_verse/- a//b/#+end_verse;verse-block 1-5",
        "#+begin_foo/| a |/#+end_foo;special-block 1-3, table 2-2, table-row 2-2",
        "#+begin_center/#+end_center;center-block 1-2",
        "#+begin_quote/a//- b;paragraph 1-2, plain-list 4-4, item 4-4, paragraph 4-4",
        "#+begin_quote/a/#+end_src;paragraph 1-3",
        "#+begin_quote/#+begin_quote/a/#+end_quote/#+end_quote;"
            + "quote-block 1-4, paragraph 2-3, paragraph 5-5",
        "#+begin_a/#+begin_b/a/#+end_b/#+end_a;special-block 1-5, special-block 2-4, paragraph 3-3",
        "#+begin_a/#+begin_b/a/#+end_a/#+end_b;special-block 1-4, paragraph 2-3, paragraph 5-5",
        "#+begin_a/#+end_a text;paragraph 1-2",
        "#+begin_a:/a/#+end_a:;special-block 1-3, paragraph 2-2",
        "#+begin_/a/#+end_;paragraph 1-3",
        "#+begin_quote/:NAME:/#+end_quote/:END:;quote-block 1-3, paragraph 2-2, paragraph 4-4",
        ":NAME:/#+begin_quote/:END:/#+end_quote;drawer 1-3, paragraph 2-2, paragraph 4-4",
        // Known difference: Emacs reads a dynamic block here.
        "#+BEGIN: x/| a |/#+END:;keyword 1-1, table 2-2, table-row 2-2, keyword 3-3",
      })
  void blocks(String body, String expected) {
    check(body, expected);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "- a/- b/+ c;list 1-3, item 1-1, item 2-2, item 3-3",
        "- a/  - b/    - c/  - d/- e;list 1-5, item 1-4, list 2-4, item 2-3, list 3-3, item 3-3,"
            + " item 4-4, item 5-5",
        "+   - a;list 1-1, item 1-1",
        "- a/ text/text;list 1-2, item 1-2, paragraph 3-3",
        "- a//- b///- c;list 1-3, item 1-1, item 3-3, list 6-6, item 6-6",
        "- a//  text//text;list 1-3, item 1-3, paragraph 3-3, paragraph 5-5",
        "- a/  - b//- c;list 1-4, item 1-2, list 2-2, item 2-2, item 4-4",
        "- a/  - b///  text;list 1-2, item 1-2, list 2-2, item 2-2, paragraph 5-5",
        "- a/  - b/ text/  - c;list 1-4, item 1-4, list 2-2, item 2-2, paragraph 3-3, list 4-4,"
            + " item 4-4",
        "1. a/2) b/10. c;list 1-3, item 1-1, item 2-2, item 3-3",
        "a. d/A) e/1.x/-x;paragraph 1-4",
        "-/-;list 1-2, item 1-1, item 2-2",
        "-/  | a |;list 1-2, item 1-2, table 2-2, table-row 2-2",
        "- :NAME:/  :END:;list 1-2, item 1-2",
        "- | a |/  | b |;list 1-2, item 1-2, table 2-2, table-row 2-2",
        "- a/  #+begin_quote/- b/#+end_quote/  c/- d;list 1-6, item 1-5, quote-block 2-4,"
            + " list 3-3, item 3-3, paragraph 5-5, item 6-6",
        "- a/  :NAME:/- b/  :END:/- c;list 1-5, item 1-4, drawer 2-4, list 3-3, item 3-3, item 5-5",
        "- a/  #+begin_quote/- b;list 1-3, item 1-2, item 3-3",
        "- a/:NAME:/- b/:END:;list 1-1, item 1-1, drawer 2-4, list 3-3, item 3-3",
      })
  void lists(String body, String expected) {
    check(
        body,
        expected.replace("list ", "plain-list "),
        // The text on the line of a bullet.
        line -> line.startsWith("paragraph") && isItemText(body, line));
  }

  private static boolean isItemText(String body, String line) {
    int first = Integer.parseInt(line.split("[ -]")[1]);
    return body.split("/", -1)[first - 1].matches("([ ]*[-+]|\\d+[.)])[ ].*");
  }

  @Test
  void dedentedItemsStartOtherLists() {
    assertEquals(
        "plain-list 1-1; item 1-1; paragraph 1-1; plain-list 2-2; item 2-2; paragraph 2-2;"
            + " plain-list 3-3; item 3-3; paragraph 3-3",
        ElementLines.ofBody("   - a\n  - b\n - c\n"));
  }

  @Test
  void tabsGoToMultiplesOfEight() {
    Document document = ParserChecks.parse("x\n- a\n\t- b\n        - c\n");
    List<PlainList> lists = Trees.all(document, PlainList.class);

    assertEquals(List.of(1, 2), lists.stream().map(list -> list.items().size()).toList());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      nullValues = "-",
      value = {
        // Bullet, counter, checkbox, term, and the text that follows.
        "- a;-;-;-;a",
        "- [ ] a;-;EMPTY;-;a",
        "- [X] a;-;CHECKED;-;a",
        "- [-] a;-;PARTIAL;-;a",
        "- [ ];-;EMPTY;-;''",
        "- [x] a;-;-;-;[x] a",
        "- [ ]a;-;-;-;[ ]a",
        "- [@5] [ ] a;[@5];EMPTY;-;a",
        "1. [@start:12] a;[@start:12];-;-;a",
        "a) [@b] a;-;-;-;-",
        "- [@] a;-;-;-;[@] a",
        "- t :: a;-;-;t;a",
        "- t u :: v :: a;-;-;t u :: v;a",
        "- [ ] t ::;-;EMPTY;t;''",
        "- t::a :: b;-;-;t::a;b",
        "- t ::a;-;-;-;t ::a",
        "- :: a;-;-;-;:: a",
        "1. t :: a;-;-;-;t :: a",
      })
  void partsOfAnItem(
      String line, String counter, CheckboxState checkbox, String term, String contents) {
    SourceText source = SourceText.of("x\n" + line);
    List<ListItem> items = Trees.all(ParserChecks.parse(source.text()), ListItem.class);
    if (contents == null) {
      assertEquals(List.of(), items);
      return;
    }
    ListItem item = items.getFirst();

    assertEquals(line.substring(0, line.indexOf(' ')), source.text(item.bullet()));
    assertEquals(line.charAt(0) == '1', item.ordered(source));
    assertEquals(Optional.ofNullable(counter), item.counter().map(source::text));
    assertEquals(Optional.ofNullable(checkbox), item.checkboxState(source));
    assertEquals(Optional.ofNullable(term), item.term().map(source::text));
    assertEquals(contents, source.text(item.contents()));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "| a |/|---|/  | b/#+TBLFM: $1=1/#+tblfm: $2=1/a;"
            + "table 1-5, table-row 1-1, table-row 2-2, table-row 3-3, paragraph 6-6",
        "a/| a |/b/|;paragraph 1-1, table 2-2, table-row 2-2, paragraph 3-3, table 4-4,"
            + " table-row 4-4",
        "| a |//#+TBLFM: $1=1;table 1-1, table-row 1-1, keyword 3-3",
        "+---+/a;paragraph 1-2",
        "#+title: x/#+title:x/#+title x/#+:x/#+: x/#+a:b: c/  #+b: x;"
            + "keyword 1-1, keyword 2-2, paragraph 3-5, keyword 6-6, keyword 7-7",
        "a/#+title x/#+title: x/a;paragraph 1-2, keyword 3-3, paragraph 4-4",
        // Known difference: for Emacs the first line is a part of the table.
        "#+name: x/| a |;keyword 1-1, table 2-2, table-row 2-2",
        "# a/#/#b/  # c/#\td/a/# d;"
            + "comment 1-2, paragraph 3-3, comment 4-4, paragraph 5-6, comment 7-7",
        ": a/:/  : b/:c/:\td/a/: e;fixed-width 1-3, paragraph 4-6, fixed-width 7-7",
        "-----/  ------  /----/----- x/a/-----/a;"
            + "horizontal-rule 1-1, horizontal-rule 2-2, paragraph 3-5, horizontal-rule 6-6,"
            + " paragraph 7-7",
        "[fn:1] a/b//c/- d//[fn:2] e;footnote-definition 1-5, paragraph 1-2, paragraph 4-4,"
            + " plain-list 5-5, item 5-5, paragraph 5-5, footnote-definition 7-7, paragraph 7-7",
        "[fn:1] a///b;footnote-definition 1-1, paragraph 1-1, paragraph 4-4",
        "[fn:3]/[fn:4]//a;footnote-definition 1-1, footnote-definition 2-4, paragraph 4-4",
        "[fn:5] a/#+begin_quote/[fn:6] b/#+end_quote/ [fn:7] c;"
            + "footnote-definition 1-2, paragraph 1-2, footnote-definition 3-5, paragraph 3-5",
        "[fn:9:a] x/[fn::a] x/[fn:a.b] x/[fn:];paragraph 1-4",
      })
  void otherElements(String body, String expected) {
    check(body, expected);
  }

  private static void check(String body, String expected) {
    check(body, expected, _ -> false);
  }

  private static void check(String body, String expected, Predicate<String> leftOut) {
    List<String> found = List.of(ElementLines.ofBody(body.replace('/', '\n')).split("; "));

    assertEquals(expected, String.join(", ", found.stream().filter(leftOut.negate()).toList()));
  }

  @Test
  void partsOfABlock() {
    SourceText source =
        SourceText.of(" #+BEGIN_src java  :a b \n- a\n\n#+end_SRC \n#+begin_a\n#+end_a");
    List<Block> blocks = Trees.all(ParserChecks.parse(source.text()), Block.class);
    Block code = blocks.getFirst();
    Block empty = blocks.getLast();

    assertEquals(Optional.of("src"), code.name().map(source::text));
    assertEquals(Optional.of("java  :a b"), code.parameters().map(source::text));
    assertEquals("- a\n\n", source.text(code.contents()));
    assertEquals(List.of(), code.elements());
    assertEquals(Optional.empty(), empty.parameters());
    assertEquals("", source.text(empty.contents()));
    Block verse =
        Trees.all(ParserChecks.parse("#+begin_verse\n- a\n\nb\n#+end_verse"), Block.class)
            .getFirst();
    assertEquals(List.of(new Paragraph(new Span(14, 21))), verse.elements());
  }

  @Test
  void partsOfATable() {
    SourceText source = Fixtures.source("/synthetic/tables.org");
    Table table = Trees.all(ParserChecks.parse(source.text()), Table.class).getFirst();

    assertEquals(
        List.of(false, true, false, false), table.rows().stream().map(TableRow::isRule).toList());
    assertEquals(
        List.of(List.of("Name", "Count"), List.of(), List.of("a", "1"), List.of("", "2")),
        table.rows().stream().map(row -> row.cells().stream().map(source::text).toList()).toList());
    assertEquals(
        List.of("@>$2=vsum(@I..@II)"),
        table.formulas().stream().map(line -> source.text(line.value().orElseThrow())).toList());
  }

  @Test
  void settingsOfTheFile() {
    SourceText source = Fixtures.source("/synthetic/keyword-lines.org");
    Document document = ParserChecks.parse(source.text());

    assertEquals("Keyword lines", settings(document, FileKeyword.TITLE));
    assertEquals("example", settings(document, FileKeyword.CATEGORY));
    assertEquals("show2levels", settings(document, FileKeyword.STARTUP));
    assertEquals("TODO WAIT | DONE", settings(document, FileKeyword.TODO));
    assertEquals(":one:two:", settings(document, FileKeyword.FILETAGS));
    assertEquals("", settings(document, FileKeyword.LINK));
    KeywordLine empty = Trees.all(document, KeywordLine.class).getLast();
    assertEquals(Optional.of("empty"), empty.key().map(source::text));
    assertEquals(Optional.empty(), empty.value());
    assertEquals(Optional.empty(), empty.fileKeyword(source));
  }

  private static String settings(Document document, FileKeyword keyword) {
    return String.join(
        "\n",
        document.fileKeywords(keyword).stream()
            .map(line -> document.source().text(line.value().orElseThrow()))
            .toList());
  }

  @Test
  void labelOfAFootnote() {
    SourceText source = Fixtures.source("/synthetic/footnote-definitions.org");
    var definitions = Trees.all(ParserChecks.parse(source.text()), FootnoteDefinition.class);

    assertEquals(
        List.of("1", "note"),
        definitions.stream().map(node -> source.text(node.name().orElseThrow())).toList());
  }

  /** The fixtures of this task, element by element. */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "blocks;quote-block 2-6, paragraph 3-3, plain-list 5-5, item 5-5, paragraph 5-5,"
            + " src-block 7-9, verse-block 10-13, special-block 14-16, paragraph 15-15,"
            + " paragraph 17-20",
        "tables;table 2-6, table-row 2-2, table-row 3-3, table-row 4-4, table-row 5-5,"
            + " paragraph 7-7, table 8-8, table-row 8-8",
        "keyword-lines;paragraph 7-7, keyword 8-8, paragraph 9-9, keyword 10-10",
        "footnote-definitions;paragraph 2-2, footnote-definition 4-7, paragraph 4-5,"
            + " plain-list 7-7, item 7-7, paragraph 7-7, footnote-definition 9-9, paragraph 9-9,"
            + " paragraph 12-14",
        "comments-fixed-width-rules;comment 2-3, paragraph 4-4, fixed-width 5-6, paragraph 7-7,"
            + " horizontal-rule 8-8, paragraph 9-10, comment 11-11, fixed-width 12-12,"
            + " horizontal-rule 13-13",
        "lists;plain-list 2-17, item 2-6, paragraph 2-2, plain-list 3-4, item 3-4, paragraph 3-4,"
            + " paragraph 6-6, item 7-7, paragraph 7-7, item 8-8, paragraph 8-8, item 9-9,"
            + " paragraph 9-9, item 10-10, paragraph 10-10, item 12-12, paragraph 12-12,"
            + " item 13-17, paragraph 13-13, quote-block 14-16, plain-list 15-15, item 15-15,"
            + " paragraph 15-15, plain-list 17-17, item 17-17, paragraph 17-17, paragraph 18-18,"
            + " plain-list 21-21, item 21-21, paragraph 21-21",
      })
  void fixtures(String name, String expected) {
    Document document = ParserChecks.parse(Fixtures.source("/synthetic/" + name + ".org").text());

    assertEquals(
        expected, String.join(", ", ElementLines.of(document, document.entries().getFirst())));
  }

  /** A headline ends whatever is open. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "#+begin_quote\n* b\n#+end_quote",
        ":D:\n* b\n:END:",
        "- a\n* b",
        "[fn:1] a\n* b",
        "| a |\n* b"
      })
  void headlinesWin(String body) {
    assertEquals(2, ParserChecks.parse("* a\n" + body).entries().size());
  }

  /** Nesting is limited by the memory alone. */
  @Test
  void deepNestingNeedsNoStack() {
    int depth = 20_000;
    StringBuilder blocks = new StringBuilder();
    StringBuilder ends = new StringBuilder();
    for (int i = 0; i < depth; i++) {
      blocks.append("#+begin_b").append(i).append("\n");
      ends.insert(0, "#+end_b" + i + "\n");
    }
    Document nestedBlocks =
        ParserChecks.parseChecked(
            SourceText.of(blocks.append(ends).toString()), SyntaxSettings.DEFAULTS, "blocks");
    assertEquals(depth, Trees.all(nestedBlocks, Block.class).size());

    StringBuilder lists = new StringBuilder();
    for (int i = 0; i < 3_000; i++) {
      lists.repeat(" ", i).append("- a\n");
    }
    Document nestedLists =
        ParserChecks.parseChecked(
            SourceText.of(lists.toString()), SyntaxSettings.DEFAULTS, "lists");
    assertEquals(3_000, Trees.all(nestedLists, PlainList.class).size());
  }

  /** Many lines, on which a search that starts again at each line would take hours. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "#+begin_a\n",
        "#+end_a\n",
        "#+begin_a\n#+begin_b\n#+end_a\n",
        "- #+begin_a\n",
        "- a\n #+begin_a\n",
        "- a\n #+begin_a\n- b\n #+end_a\n",
        "- a\n :D:\n- b\n",
        "- a\n\n",
        "-\n",
        "[fn:1] a\n",
        "[fn:1]\n\n",
        "[fn:1] a\n#+begin_a\n",
        "| a |\n",
        "|\n#+tblfm: \n",
        "#+a: b\n",
        "# a\n\n",
        ": a\n:b:\n",
        "a\n",
        "\n",
        "-----\n",
        "1. a :: b\n",
        "      - a\n     - a\n    - a\n   - a\n  - a\n - a\n- a\n"
      })
  void manyLinesTakeLinearTime(String unit) {
    String text = "* a\n" + unit.repeat(1_000_000 / unit.length());

    assertTimeout(
        Duration.ofSeconds(10),
        () -> OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS));
  }

  /** Each item is less indented than the one before, so each starts a list. */
  @Test
  void dedentingItemsTakeLinearTime() {
    StringBuilder text = new StringBuilder("* a\n");
    for (int i = 3_000; i > 0; i--) {
      text.repeat(" ", i).append("- a\n");
    }

    assertTimeout(
        Duration.ofSeconds(10),
        () -> OrgParser.parse(SourceText.of(text.toString()), SyntaxSettings.DEFAULTS));
  }

  /** The figures of plan/examples/DEMO-NOTES.md §2. */
  @Test
  void elementsOfTheDemoFile() {
    Document document =
        ParserChecks.parseChecked(
            Fixtures.source(Fixtures.DEMO), ParserChecks.DEMO_SETTINGS, Fixtures.DEMO);
    SourceText source = document.source();
    List<Block> blocks = Trees.all(document, Block.class);

    assertEquals(1, blocks.size());
    assertEquals(359, source.positionAt(blocks.getFirst().span().start()).line());
    assertEquals(new Span(source.lineStart(359), source.lineEnd(369)), blocks.getFirst().span());
    assertEquals(5, Trees.all(document, ListItem.class).size());
    assertEquals(1, document.fileKeywords(FileKeyword.TITLE).size());
    assertEquals(1, document.fileKeywords(FileKeyword.CATEGORY).size());
    assertEquals("show2levels", settings(document, FileKeyword.STARTUP));
    assertEquals(List.of(), Trees.all(document, Table.class));
  }
}
