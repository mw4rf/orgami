package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.orgcore.SyntaxDump;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/** Compares where elements start and end with what Emacs reads in the same files. */
class OracleElementTest {
  /** The elements read so far; the others are paragraphs until M1-T07. */
  private static final Set<String> TYPES = Set.of("planning", "property-drawer", "drawer", "clock");

  /** Headlines, by source and line, below which orgami does not read what Emacs reads. */
  private static final Set<String> KNOWN_DIFFERENCES =
      Set.of(
          // V-07: "deadline:" in lower case is no planning line for orgami.
          "planning.org:19",
          // Blocks: M1-T07.
          "drawers.org:98");

  @ParameterizedTest
  @MethodSource("orgami.orgcore.SyntaxDump#withElements")
  void sameElementsOnTheSameLines(SyntaxDump dump) {
    Document document = ParserChecks.parseChecked(dump.source(), dump.settings(), dump.name());

    assertEquals(ofTypes(dump.elements()), ofTypes(ElementLines.beforeFirstHeadline(document)));
    List<Entry> entries = document.allEntries();
    assertEquals(dump.headlines().size(), entries.size());
    for (int i = 0; i < entries.size(); i++) {
      SyntaxDump.Headline headline = dump.headlines().get(i);
      String place = dump.name() + ":" + headline.line();
      List<String> expected = ofTypes(headline.elements());
      List<String> found = ofTypes(ElementLines.of(document, entries.get(i)));
      if (KNOWN_DIFFERENCES.contains(place)) {
        assertFalse(expected.equals(found), place + " does not differ any more");
      } else {
        assertEquals(expected, found, place);
      }
    }
  }

  /** The keys of the property drawers, fixtures included. */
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
      assertEquals(
          dump.headlines().get(i).field("properties"),
          found,
          dump.name() + ":" + dump.headlines().get(i).line());
    }
  }

  @Test
  void knownDifferencesNameHeadlines() {
    Set<String> headlines = new HashSet<>();
    for (SyntaxDump dump : SyntaxDump.withElements()) {
      dump.headlines().forEach(headline -> headlines.add(dump.name() + ":" + headline.line()));
    }

    assertTrue(headlines.containsAll(KNOWN_DIFFERENCES));
  }

  private static List<String> ofTypes(List<String> elements) {
    return elements.stream().filter(e -> TYPES.contains(e.substring(0, e.indexOf(' ')))).toList();
  }
}
