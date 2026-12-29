package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.orgcore.SyntaxDump;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/** Compares where elements start and end, and the keys of properties, with what Emacs reads. */
class OracleElementTest {
  /**
   * A headline below which orgami does not read what Emacs does.
   *
   * @param elements what orgami reads
   */
  private record Difference(String source, String title, String elements) {
    private String place() {
      return source + ".org " + title;
    }
  }

  /** What orgami keeps as text, or as the lines of the element that it looks like. */
  private static final List<Difference> PRESERVED =
      Stream.of(
              // An affiliated keyword is a line of its own, not a part of the next element.
              "Affiliated keyword before a paragraph|keyword 2-2, paragraph 3-3",
              "Affiliated keywords before a table"
                  + "|keyword 5-5, keyword 6-6, table 7-7, table-row 7-7",
              "Affiliated keyword before a block|keyword 9-9, src-block 10-11",
              "Affiliated keyword before a list"
                  + "|keyword 13-13, plain-list 14-14, item 14-14, paragraph 14-14",
              "Affiliated keyword with a second value|keyword 16-16, fixed-width 17-17",
              "Affiliated keyword before a keyword|keyword 32-32, keyword 33-33",
              "Affiliated keyword before a footnote"
                  + "|footnote-definition 37-39, paragraph 37-37, keyword 39-39,"
                  + " footnote-definition 40-40, paragraph 40-40",
              // Tables of table.el.
              "Table of table.el"
                  + "|paragraph 42-42, table 43-43, table-row 43-43, paragraph 44-44",
              "Table of table.el with text in between"
                  + "|paragraph 46-46, table 47-47, table-row 47-47, paragraph 48-49",
              // latex-environment.
              "LaTeX environment|paragraph 51-53",
              "LaTeX environment with a blank line and an item"
                  + "|paragraph 55-55, plain-list 56-56, item 56-56, paragraph 56-56,"
                  + " paragraph 58-59",
              "LaTeX environment after text|paragraph 64-68",
              // dynamic-block.
              "Dynamic block|keyword 70-70, paragraph 71-71, keyword 72-72",
              "Dynamic block without an end|keyword 74-74, paragraph 75-75",
              // diary-sexp.
              "Diary expression|paragraph 77-78",
              "Diary expression after text|paragraph 82-83",
              // babel-call.
              "Call|keyword 85-85")
          .map(line -> line.split("\\|"))
          .map(parts -> new Difference("preserved-elements", parts[0], parts[1]))
          .toList();

  private static final List<Difference> OTHERS =
      List.of(
          // Emacs has a paragraph of blank lines, or one that starts with them.
          new Difference("blocks", "Blank line alone in a block", "quote-block 34-36"),
          new Difference(
              "blocks", "Blank line at the start of a block", "quote-block 38-41, paragraph 40-40"),
          // A clock for Emacs, which lets any text that ends with a bracket follow the timestamp.
          new Difference("clocks", "Bracket after the clock", "paragraph 31-31"),
          // The parser of Emacs has a property drawer that org-entry-get and org-entry-put ignore:
          // the second makes another one above it.
          new Difference(
              "drawer-after-blank-line",
              "Planning line, blank line, drawer",
              "planning 2-2, drawer 4-6, paragraph 5-5"),
          new Difference(
              "drawer-after-blank-line",
              "Planning line, two blank lines, drawer",
              "planning 8-8, drawer 11-13, paragraph 12-12"),
          // Text for both, but a paragraph of its own for Emacs.
          new Difference(
              "lines", "Results with a value between brackets after text", "paragraph 35-36"),
          // A preserved element that would keep the item open.
          new Difference(
              "lists",
              "Dynamic block in an item",
              "plain-list 121-122, item 121-122, paragraph 121-121, keyword 122-122,"
                  + " paragraph 123-123, keyword 124-124, plain-list 125-125, item 125-125,"
                  + " paragraph 125-125"),
          // Emacs reads the formula twice: in a table that goes past the end of its item, and
          // alone.
          new Difference(
              "tables",
              "Formula that is not in the item of its table",
              "plain-list 49-50, item 49-50, paragraph 49-49, table 50-50, table-row 50-50,"
                  + " keyword 51-51"));

  private static final Map<String, Difference> DIFFERENCES =
      Stream.concat(PRESERVED.stream(), OTHERS.stream())
          .collect(Collectors.toMap(Difference::place, difference -> difference));

  @ParameterizedTest
  @MethodSource("orgami.orgcore.SyntaxDump#withElements")
  void sameElementsOnTheSameLines(SyntaxDump dump) {
    Document document = ParserChecks.parseChecked(dump.source(), dump.settings(), dump.name());

    assertEquals(dump.elements(), ElementLines.beforeFirstHeadline(document), dump.name());
    List<Entry> entries = document.allEntries();
    assertEquals(dump.headlines().size(), entries.size());
    for (int i = 0; i < entries.size(); i++) {
      List<String> found = ElementLines.of(document, entries.get(i));
      List<String> expected = dump.headlines().get(i).elements();
      Difference difference = DIFFERENCES.get(place(dump, i));
      if (difference == null) {
        assertEquals(expected, found, place(dump, i));
      } else {
        assertEquals(difference.elements(), String.join(", ", found), place(dump, i));
        assertNotEquals(expected, found, place(dump, i) + " does not differ any more");
      }
    }
  }

  /** The keys of the property drawers, the demonstration file included. */
  @ParameterizedTest
  @MethodSource("orgami.orgcore.SyntaxDump#all")
  void samePropertyKeys(SyntaxDump dump) {
    SourceText source = dump.source();
    Document document = ParserChecks.parseChecked(source, dump.settings(), dump.name());

    List<Entry> entries = document.allEntries();
    assertEquals(dump.headlines().size(), entries.size());
    for (int i = 0; i < entries.size(); i++) {
      Optional<String> found =
          entries
              .get(i)
              .propertyDrawer()
              .map(drawer ->
                  String.join(
                      " ",
                      drawer.properties().stream()
                          .map(property -> source.text(property.key().orElseThrow()))
                          .toList()));
      Optional<String> expected = dump.headlines().get(i).field("properties");
      // The drawers after a blank line, see above.
      assertEquals(
          DIFFERENCES.containsKey(place(dump, i)) ? Optional.empty() : expected,
          found,
          place(dump, i));
    }
  }

  @Test
  void everyDifferenceNamesOneHeadline() {
    List<String> places = new ArrayList<>();
    for (SyntaxDump dump : SyntaxDump.withElements()) {
      for (int i = 0; i < dump.headlines().size(); i++) {
        places.add(place(dump, i));
      }
    }
    for (String place : DIFFERENCES.keySet()) {
      assertEquals(1, places.stream().filter(place::equals).count(), place);
    }
  }

  static boolean differs(SyntaxDump dump, int headline) {
    return DIFFERENCES.containsKey(place(dump, headline));
  }

  private static String place(SyntaxDump dump, int headline) {
    return dump.name() + " " + dump.headlines().get(headline).field("title").orElseThrow();
  }
}
