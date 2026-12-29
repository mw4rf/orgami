package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.Fixtures;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Trees;

class OrgParserTest {
  @ParameterizedTest
  @MethodSource("orgami.orgcore.Fixtures#all")
  void fixturesRoundTripAndTile(String path) {
    ParserChecks.parseChecked(Fixtures.source(path), SyntaxSettings.DEFAULTS, path);
    ParserChecks.parseChecked(Fixtures.source(path), ParserChecks.DEMO_SETTINGS, path);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "\n",
        "\r",
        "\r\n",
        " ",
        "\uFEFF",
        "\uFEFF\n",
        "\uFEFF\uFEFF* a",
        "*",
        "* ",
        "* \n",
        "a",
        "a\n\n",
        "\n\na",
        "* a\n\n",
        "* a\r\n\r\nb",
        "\uD800",
        "* \uDC00\n\uD800"
      })
  void smallestTexts(String text) {
    ParserChecks.parseChecked(SourceText.of(text), SyntaxSettings.DEFAULTS, "case");
  }

  @Test
  void entriesNestByLevel() {
    assertEquals(
        "1(3 2(4)) 1 2",
        outline(ParserChecks.parse("* a\n*** b\n** c\n**** d\n* e\n").entries())
            + " "
            + outline(ParserChecks.parse("** a\n").entries()));
    // The first headline need not be the highest.
    assertEquals("3 2 1(2)", outline(ParserChecks.parse("*** a\n** b\n* c\n** d").entries()));
  }

  private static String outline(List<Entry> entries) {
    return entries.stream()
        .map(e -> e.level() + (e.entries().isEmpty() ? "" : "(" + outline(e.entries()) + ")"))
        .collect(Collectors.joining(" "));
  }

  @Test
  void textBeforeTheFirstHeadlineIsTheZerothSection() {
    Document document = ParserChecks.parse("a\n\n* b\nc\n");

    assertEquals(new Span(0, 3), document.zerothSection().orElseThrow().span());
    assertEquals(new Span(3, 9), document.entries().getFirst().span());
    assertEquals(new Span(7, 9), document.entries().getFirst().section().orElseThrow().span());
    assertEquals(Optional.empty(), ParserChecks.parse("* b\n").zerothSection());
    assertEquals(Optional.empty(), ParserChecks.parse("* b\n").entries().getFirst().section());
  }

  @Test
  void headlineLikeLinesStartEntriesEverywhere() {
    Document document =
        ParserChecks.parseChecked(
            Fixtures.source("/synthetic/headline-inside-block-and-drawer.org"),
            SyntaxSettings.DEFAULTS,
            "headline-inside-block-and-drawer");

    assertEquals(List.of(0, 3, 8), headlineLines(document));
    assertEquals("1(2(3))", outline(document.entries()));
  }

  @Test
  void headlineMayFollowAByteOrderMark() {
    Document document =
        ParserChecks.parse(Fixtures.source("/synthetic/byte-order-mark.org").text());

    assertEquals(new Span(0, 1), document.byteOrderMark().orElseThrow().span());
    assertEquals(Optional.empty(), document.zerothSection());
    assertEquals(new Span(1, document.text().length()), document.entries().getFirst().span());
    assertTrue(document.entries().getFirst().headline().keyword().isPresent());
  }

  /** The figures of plan/examples/DEMO-NOTES.md §2. */
  @Test
  void headlinesOfTheDemoFile() {
    Document document = demo();
    List<Entry> entries = document.allEntries();

    assertEquals("{1=8, 2=27, 3=57, 4=163, 5=14}", count(entries.stream().map(Entry::level)));
    assertEquals(
        "{=70, AWAITING=1, CANCELLED=6, DONE=164, EVENT=6, FACTURER=17, IMPERATIF=3, ONGOING=1,"
            + " TODO=1}",
        count(entries.stream().map(e -> text(document, e.headline().keyword()))));
    assertEquals(
        "{=262, [#A]=6, [#B]=1}",
        count(entries.stream().map(e -> text(document, e.headline().priority()))));
    assertEquals(
        "{PE=22, PT=12, audience=23, client=9, conseil=1, courrier=7, délai=5, important=5,"
            + " procédure=27, rdv=5, recherches=1, visio=16, écritures=4}",
        count(entries.stream().flatMap(e -> e.headline().tagNames(document.source()).stream())));
  }

  @Test
  void cookieAfterATitleWordOfTheDemoFileStaysInTheTitle() {
    Document document = demo();
    Entry entry = entryOnLine(document, 516);

    assertEquals("DONE", text(document, entry.headline().keyword()));
    assertEquals("[#A]", text(document, entry.headline().priority()));
    assertFalse(entry.headline().priorityIsFirst());
    assertTrue(text(document, entry.headline().title()).startsWith("FACTURER [#A] "));
  }

  /**
   * DEMO-NOTES.md §3 names one headline with a trailing space (line 1394); the other trailing space
   * it names is on a body line (936).
   */
  @Test
  void trailingWhitespaceOfTheDemoFileKeepsItsSpan() {
    Document document = demo();
    SourceText source = document.source();

    List<Entry> trailing =
        document.allEntries().stream()
            .filter(entry -> entry.headline().trailingWhitespace().isPresent())
            .toList();

    assertEquals(
        List.of(1393),
        trailing.stream().map(e -> source.positionAt(e.span().start()).line()).toList());
    int contentEnd = source.lineContentEnd(1393);
    assertEquals(
        Optional.of(new Span(contentEnd - 1, contentEnd)),
        trailing.getFirst().headline().trailingWhitespace());
  }

  /** The figures of plan/examples/DEMO-NOTES.md §2 on drawers and properties. */
  @Test
  void drawersOfTheDemoFile() {
    Document document = demo();
    SourceText source = document.source();
    List<Entry> entries = document.allEntries();

    assertEquals(269, entries.stream().filter(entry -> entry.propertyDrawer().isPresent()).count());
    assertEquals(269, Trees.all(document, PropertyDrawer.class).size());
    assertEquals(
        "{LOGBOOK=3, PROPERTIES=1}",
        count(
            Trees.all(document, Drawer.class).stream()
                .map(drawer -> source.text(drawer.name().orElseThrow()))));
    assertEquals(
        List.of(420),
        Trees.all(document, Drawer.class).stream()
            .filter(drawer -> source.text(drawer.name().orElseThrow()).equals("PROPERTIES"))
            .map(drawer -> source.positionAt(drawer.span().start()).line() + 1)
            .toList());

    List<NodeProperty> properties = Trees.all(document, NodeProperty.class);
    assertEquals(
        "{BILL_TIME=44, CATEGORY=27, ID=269, PELIKAN_BILLING_DESCRIPTION=29,"
            + " PELIKAN_BILLING_LABEL=29, PELIKAN_CASE_ID=16, PELIKAN_INSTANCE_ID=7}",
        count(properties.stream().map(property -> source.text(property.key().orElseThrow()))));
    assertEquals(
        18,
        properties.stream()
            .filter(property -> source.text(property.key().orElseThrow()).equals("ID"))
            .map(property -> source.text(property.value().orElseThrow()))
            .filter(id -> id.equals(id.toUpperCase(Locale.ROOT)))
            .count());
  }

  /** The alphabet is made of what the parser looks at, so that short texts have structure. */
  @Test
  void randomTextsRoundTripAndTile() {
    String[] alphabet = {
      "*",
      "* ",
      "** ",
      "\n",
      "\n",
      "\r\n",
      "\r",
      " ",
      "\t",
      ":",
      ":a:",
      "[#A]",
      "[#1",
      "]",
      "[",
      "<",
      ">",
      "-",
      "+",
      "#",
      "TODO",
      "DONE ",
      "COMMENT",
      "SCHEDULED:",
      "DEADLINE: ",
      "CLOSED:",
      "<2026-12-02 Wed>",
      "[2026-12-02",
      " 13:00",
      "-18:00",
      " +1w",
      " -3d",
      "--",
      "<%%(a)",
      "9",
      ":PROPERTIES:",
      "\n:PROPERTIES:\n",
      "\n:END:\n",
      ":END:",
      "\n:K+: v",
      "\n:DRAWER:\n",
      "\nCLOCK: [2026-12-02]",
      " =>  1:00",
      "\n#+begin_quote",
      "\n#+end_quote",
      "\n#+begin_src",
      "\n#+end_src\n",
      "\n#+begin_verse\n",
      "\n#+end_verse\n",
      "\n#+K: v",
      "\n#+TBLFM: ",
      "\n- ",
      "\n  - [ ] ",
      "\n 1. [@2]",
      " :: ",
      "\n|",
      "|-",
      "\n[fn:1]",
      "\n# ",
      "\n: ",
      "\n-----",
      "é",
      "e\u0301",
      "\u00A0",
      "\uFEFF",
      "\uD83D\uDE00",
      "\uD83D",
      "\uDE00",
      "\u05D0",
      "\0",
      "x"
    };
    for (int seed = 0; seed < 20_000; seed++) {
      Random random = new Random(seed);
      StringBuilder text = new StringBuilder();
      for (int i = random.nextInt(30); i > 0; i--) {
        text.append(alphabet[random.nextInt(alphabet.length)]);
      }
      ParserChecks.parseChecked(
          SourceText.of(text.toString()), SyntaxSettings.DEFAULTS, "seed " + seed);
    }
  }

  /** Lines on which a scan that starts again at each character would take hours. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "*",
        "* ",
        ":",
        ":a",
        " :",
        "\t",
        "x ",
        "TODO ",
        "[#A] ",
        "[#a",
        "COMMENT ",
        "* :a: ",
        "\r",
        "DEADLINE:",
        "DEADLINE: <2026-12-02 ",
        "DEADLINE: <%%(",
        "SCHEDULED: <2026-12-02 Wed>--",
        "SCHEDULED: <2026-12-02 <%%(a",
        "CLOSED: [2026-12-02 [",
        "CLOSED: [2026-12-02 x +1",
        ":D:\n",
        ":D:\n\n",
        ":PROPERTIES:\n",
        ":PROPERTIES:\n:a: b\n",
        "* a\n:PROPERTIES:\n",
        ":END:\n",
        "CLOCK: ",
        "CLOCK: [2026-12-02]--",
        "CLOCK: => 1:0",
        "- ",
        "1. [@",
        "- a :: ",
        "| ",
        "|-",
        "#+",
        "#+a",
        "#+begin_",
        "#+a: ",
        "[fn:",
        "[fn:a",
        "# ",
        "-----"
      })
  void longLinesTakeLinearTime(String unit) {
    int length = 2_000_000;
    String line = unit.repeat(length / unit.length());

    for (String text : List.of("* " + line, "* a\n" + line, "* a\nDEADLINE: " + line + ">")) {
      assertTimeout(
          Duration.ofSeconds(10),
          () -> OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS));
    }
  }

  @Test
  void deepOutlineNeedsNoStack() {
    int depth = 5_000;
    StringBuilder text = new StringBuilder();
    for (int level = 1; level <= depth; level++) {
      text.repeat("*", level).append(" a\n");
    }

    Document document =
        ParserChecks.parseChecked(
            SourceText.of(text.toString()), SyntaxSettings.DEFAULTS, "deep outline");

    assertEquals(depth, document.allEntries().size());
    assertEquals(depth, Trees.all(document, Entry.class).getLast().level());
  }

  private static Document demo() {
    return ParserChecks.parseChecked(
        Fixtures.source(Fixtures.DEMO), ParserChecks.DEMO_SETTINGS, Fixtures.DEMO);
  }

  private static Entry entryOnLine(Document document, int lineNumber) {
    return document.entryAt(document.source().lineStart(lineNumber - 1)).orElseThrow();
  }

  private static List<Integer> headlineLines(Document document) {
    return document.allEntries().stream()
        .map(entry -> document.source().positionAt(entry.span().start()).line())
        .toList();
  }

  private static String text(Document document, Optional<Span> span) {
    return span.map(document.source()::text).orElse("");
  }

  private static String count(Stream<?> values) {
    return values
        .collect(Collectors.groupingBy(Object::toString, TreeMap::new, Collectors.counting()))
        .toString();
  }
}
