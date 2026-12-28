package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Drawer;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;
import orgami.orgcore.tree.Trees;

class DrawerParserTest {
  /** Each name was probed alone with Org 9.8.7: see {@code OrgCharacters.isWord}. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "a",
        "a-b_c1",
        "-",
        "A'B",
        "A%B",
        "A$B",
        "A\u00B7B",
        "A\u00B2B",
        "\u65E5\u672C\u8A9E",
        "\u00E9",
        "e\u0301",
        "\u0663",
        "\u2163",
        "\uD83D\uDE42"
      })
  void drawerNames(String name) {
    Drawer drawer = onlyDrawer(":" + name + ":\nText.\n:END:\n");

    assertEquals(Optional.of(new Span(5, 5 + name.length())), drawer.name());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "A.B",
        "A+B",
        "A@B",
        "A#B",
        "A~B",
        "A\u2019B",
        "A\u20ACB",
        "A&B",
        "A/B",
        "A B",
        "A\u2116B",
        "A\u00B0B",
        "A\u00A9B",
        "A\u00D7B",
        "A\u00AA",
        "\u00BD",
        "\u2460",
        "\uD83D"
      })
  void notDrawerNames(String name) {
    assertEquals("paragraph 1-3", ElementLines.ofBody(":" + name + ":\nText.\n:END:\n"));
  }

  @Test
  void partsOfADrawer() {
    String text = "* a\n \t:LogBook: \nx\n  :end:\t\nafter\n";
    Document document = ParserChecks.parse(text);
    Drawer drawer = Trees.all(document, Drawer.class).getFirst();

    assertEquals("LogBook", document.text().substring(7, 14));
    assertEquals(Optional.of(new Span(7, 14)), drawer.name());
    assertEquals(new Span(17, 19), drawer.contents());
    assertEquals(1, drawer.elements().size());
    assertEquals(new Span(4, 28), drawer.span());
    assertEquals(
        "WHITESPACE DELIMITER NAME DELIMITER TRAILING_WHITESPACE LINE_END"
            + " WHITESPACE DELIMITER TRAILING_WHITESPACE LINE_END",
        kinds(drawer));

    Drawer empty = onlyDrawer(":x:\n:END:");
    assertEquals(new Span(8, 8), empty.contents());
    assertEquals(List.of(), empty.elements());
  }

  /** The parts of a line of a property drawer: key, value. */
  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      ignoreLeadingAndTrailingWhitespace = false,
      value = {
        ":Key: value;Key;value",
        "  :Key:\t two words \t;Key;two words",
        ":Key:;Key;",
        ":Key:  ;Key;",
        ":a:b: c;a:b;c",
        ":a: b: c;a;b: c",
        ":KEY+: v;KEY+;v",
        ":+: v;+;v",
        "::: v;:;v",
        ":a\u000Bb: v;a\u000Bb;v",
        ":\u00E9: v;\u00E9;v",
        ":a::b;-;-",
      })
  void properties(String line, String key, String value) {
    Document document = ParserChecks.parse("* a\n:PROPERTIES:\n" + line + "\n:END:\n");
    Optional<PropertyDrawer> drawer = document.entries().getFirst().propertyDrawer();

    if (key.equals("-")) {
      assertEquals(Optional.empty(), drawer);
      return;
    }
    NodeProperty property = drawer.orElseThrow().properties().getFirst();
    assertEquals(key, text(document, property.key()));
    assertEquals(value == null ? "" : value, text(document, property.value()));
  }

  /** Lines that make of the whole an ordinary drawer. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "Text",
        "",
        ":a",
        "a:",
        "::",
        ":: v",
        ":a:v",
        ":a b: v",
        ":a:\u00A0v",
        ":a\u00A0b: v",
        ":a\fb: v",
        ":a\u2003b: v",
        ":a\u200Bb: v",
        ":a\u202Fb: v",
        ":a\u3000b: v",
        ":a\rb: v",
        "# :a: v"
      })
  void notProperties(String line) {
    Document document = ParserChecks.parse("* a\n:PROPERTIES:\n:k: v\n" + line + "\n:END:\n");

    assertEquals(Optional.empty(), document.entries().getFirst().propertyDrawer());
    assertEquals(1, Trees.all(document, Drawer.class).size());
  }

  @Test
  void propertyThatExtendsTheValue() {
    SourceText source = SourceText.of("* a\n:PROPERTIES:\n:A+: 1\n:+: 2\n:A: 3\n:END:\n");
    Entry entry = ParserChecks.parse(source.text()).entries().getFirst();
    List<NodeProperty> properties = entry.propertyDrawer().orElseThrow().properties();

    assertEquals(
        List.of(true, false, false),
        properties.stream().map(property -> property.extendsValue(source)).toList());
    assertEquals(
        List.of("A", "+", "A"),
        properties.stream().map(p -> source.text(p.name(source).orElseThrow())).toList());
    assertEquals(new Span(17, 36), entry.propertyDrawer().orElseThrow().contents());
  }

  @Test
  void legalPositionIsRightAfterTheHeadlineOrThePlanningLine() {
    String drawer = ":PROPERTIES:\n:a: b\n:END:\n";

    assertEquals("property-drawer 1-3", ElementLines.ofBody(drawer));
    assertEquals("planning 1-1; property-drawer 2-4", ElementLines.ofBody("CLOSED: x\n" + drawer));
    assertEquals("drawer 2-4; paragraph 3-3", ElementLines.ofBody("\n" + drawer));
    // Known difference: Org's parser accepts blank lines here, its command org-entry-get does not.
    assertEquals(
        "planning 1-1; drawer 3-5; paragraph 4-4", ElementLines.ofBody("CLOSED: x\n\n" + drawer));
  }

  @Test
  void drawerOfTheFile() {
    String drawer = ":PROPERTIES:\n:ID: b\n:END:\n";

    for (String before : List.of("", "\uFEFF", "\n \n", "\uFEFF\n")) {
      Document document = ParserChecks.parse(before + drawer + "* a\n");
      PropertyDrawer found = document.zerothSection().orElseThrow().propertyDrawer().orElseThrow();
      assertEquals(before.length(), found.span().start());
      assertEquals("b", text(document, found.properties().getFirst().value()));
    }
    Document afterText = ParserChecks.parse("x\n" + drawer);
    assertEquals(Optional.empty(), afterText.zerothSection().orElseThrow().propertyDrawer());
    Document second = ParserChecks.parse(drawer + drawer);
    assertEquals(1, Trees.all(second, PropertyDrawer.class).size());
    assertEquals(1, Trees.all(second, Drawer.class).size());
  }

  /** With mixed line endings the carriage return is a character of the line. */
  @Test
  void lineEndings() {
    assertFalse(Trees.all(ParserChecks.parse("* a\r\n:x:\r\n:END:\r\n"), Drawer.class).isEmpty());
    assertTrue(Trees.all(ParserChecks.parse("* a\n:x:\r\n:END:\r\n"), Drawer.class).isEmpty());
  }

  private static Drawer onlyDrawer(String body) {
    return Trees.all(ParserChecks.parse("* a\n" + body), Drawer.class).getFirst();
  }

  private static String kinds(Drawer drawer) {
    return String.join(
        " ",
        drawer.children().stream()
            .filter(Token.class::isInstance)
            .map(node -> ((Token) node).kind())
            .map(TokenKind::name)
            .toList());
  }

  private static String text(Document document, Optional<Span> span) {
    return span.map(document.source()::text).orElse("");
  }
}
