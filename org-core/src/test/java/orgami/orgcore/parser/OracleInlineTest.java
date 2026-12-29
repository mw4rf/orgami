package orgami.orgcore.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.orgcore.SyntaxDump;
import orgami.orgcore.inline.ObjectLines;
import orgami.orgcore.inline.ObjectLines.Comparison;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.Node;
import orgami.orgcore.tree.Paragraph;
import orgami.orgcore.tree.Trees;

/** Compares the objects in titles and paragraphs with those that Emacs finds in the same files. */
class OracleInlineTest {
  /** What orgami finds where it does not read what Emacs does, by source and title. */
  private static final Map<String, List<String>> DIFFERENCES =
      Map.of(
          // The oracle runs Org as it starts, which does not know this type yet.
          "links.org Attachments, known to Org once it has loaded org-attach",
          List.of("link 16:1-16:16 bracket attachment a"),
          // Emacs ends the timestamp at the bracket, inside an expression that it reads whole.
          "objects.org Diary expression that holds a bracket",
          List.of("timestamp 8:1-8:10"),
          // See TimestampParser: this keeps the search linear.
          "objects.org Diary expression that holds the start of another",
          List.of("timestamp 10:7-10:13"),
          "objects.org Timestamp that holds the start of another",
          List.of("timestamp 19:17-19:32"),
          // Emacs reads the occurrence of the radio target first, and then no timestamp.
          "radio-targets.org Occurrence in a timestamp",
          List.of("radio-target 14:1-14:11", "timestamp 14:13-14:19"));

  @ParameterizedTest
  @MethodSource("orgami.orgcore.SyntaxDump#withElements")
  void sameObjects(SyntaxDump dump) {
    SourceText source = dump.source();
    Document document = OrgParser.parse(source, dump.settings());

    List<Span> zeroth = new ArrayList<>();
    document.zerothSection().ifPresent(section -> addParagraphs(section, zeroth));
    Comparison before = ObjectLines.compare(dump.objects(), source, zeroth);
    assertEquals(before.emacs(), before.orgami(), dump.name());

    List<Entry> entries = document.allEntries();
    assertEquals(dump.headlines().size(), entries.size());
    for (int i = 0; i < entries.size(); i++) {
      if (OracleElementTest.differs(dump, i)) {
        // The paragraphs are not the same.
        continue;
      }
      SyntaxDump.Headline headline = dump.headlines().get(i);
      Comparison found = ObjectLines.compare(headline.objects(), source, texts(source, entries, i));
      String place = dump.name() + " " + headline.field("title").orElseThrow();
      List<String> difference = DIFFERENCES.get(place);
      if (difference == null) {
        assertEquals(found.emacs(), found.orgami(), place);
      } else {
        assertEquals(difference, found.orgami(), place);
        assertTrue(!found.emacs().equals(found.orgami()), place + " does not differ any more");
      }
    }
  }

  private static List<Span> texts(SourceText source, List<Entry> entries, int index) {
    Entry entry = entries.get(index);
    List<Span> texts = new ArrayList<>();
    OracleHeadlineTest.titleAfterCookie(source, entry.headline()).ifPresent(texts::add);
    entry.section().ifPresent(section -> addParagraphs(section, texts));
    return texts;
  }

  private static void addParagraphs(Node section, List<Span> texts) {
    Trees.all(section, Paragraph.class).forEach(paragraph -> texts.add(paragraph.span()));
  }

  @Test
  void everyDifferenceNamesOneHeadline() {
    List<String> places =
        SyntaxDump.withElements().stream()
            .flatMap(dump ->
                dump.headlines().stream()
                    .map(headline -> dump.name() + " " + headline.field("title").orElseThrow()))
            .toList();
    for (String place : DIFFERENCES.keySet()) {
      assertEquals(1, places.stream().filter(place::equals).count(), place);
    }
  }

  /** Nothing that Emacs finds is left out in silence. */
  @Test
  void unknownTypesAreRefused() {
    SourceText source = SourceText.of("a");
    assertThrows(
        IllegalArgumentException.class,
        () -> ObjectLines.compare(List.of("novelty 1:1-1:1"), source, List.of()));
  }

  /** The sources show every type of object of Emacs, those that orgami leaves alone included. */
  @Test
  void everyTypeIsInTheSources() {
    Set<String> types = new TreeSet<>();
    for (SyntaxDump dump : SyntaxDump.withElements()) {
      types.addAll(dump.objects().stream().map(OracleInlineTest::type).toList());
      dump.headlines()
          .forEach(headline ->
              types.addAll(headline.objects().stream().map(OracleInlineTest::type).toList()));
    }
    assertEquals(ObjectLines.types(), types);
  }

  private static String type(String line) {
    return line.substring(0, line.indexOf(' '));
  }
}
