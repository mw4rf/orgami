package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.orgcore.SyntaxDump;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/** Compares where elements start and end with what Emacs reads in the same files. */
class OracleElementTest {
  @ParameterizedTest
  @MethodSource("orgami.orgcore.SyntaxDump#withElements")
  void sameElementsOnTheSameLines(SyntaxDump dump) {
    Document document = ParserChecks.parseChecked(dump.source(), dump.settings(), dump.name());

    assertEquals(dump.elements(), ElementLines.beforeFirstHeadline(document));
    List<Entry> entries = document.allEntries();
    assertEquals(dump.headlines().size(), entries.size());
    for (int i = 0; i < entries.size(); i++) {
      SyntaxDump.Headline headline = dump.headlines().get(i);
      String place = dump.name() + ":" + headline.line();
      List<String> expected = headline.elements();
      List<String> found = ElementLines.of(document, entries.get(i));
      assertEquals(expected, found, place);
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
}
