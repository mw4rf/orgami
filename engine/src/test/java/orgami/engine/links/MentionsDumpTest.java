package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.oracle.LinksDump;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.TextPosition;

/**
 * Words are a mention only where Emacs reads the link that takes their place: the workspace {@code
 * mentions} of {@code oracle/cases/links} has the links, and this test takes them away again.
 */
class MentionsDumpTest {
  private static final String LINK = "[[id:walk][walk]]";
  private static final String WORDS = "walk";

  /** Emacs reads a link there, and orgami leaves the words out; by the title of the entry. */
  static final Set<String> LEFT_OUT =
      Set.of(
          "call in a cell",
          "command that is a symbol",
          "command with options",
          "dollar before the words",
          "dollars before a backslash",
          "dollars before a hyphen",
          "dollars before an underscore",
          "environment after a bullet",
          "environment beyond a quote",
          "environment in a line",
          "source in a cell",
          "source in a word");

  @ParameterizedTest
  @ValueSource(strings = {"places.org", "crlf.org"})
  void aMentionIsWhereEmacsReadsALink(String name) {
    LinksDump dump = LinksDump.read("mentions");
    WorkspaceIndex linked = dump.index();
    String text = source(linked, dump, name).text();
    WorkspaceIndex index =
        linked.with(
            FileIndex.of(
                Files.file(dump.root().resolve(name).toString(), "", text.replace(LINK, WORDS))));
    FileOutline outline = index.file(dump.root().resolve(name)).orElseThrow().outline();
    EntryInfo target =
        index.file(dump.root().resolve("target.org")).orElseThrow().outline().entries().getFirst();
    Set<Integer> found = new TreeSet<>();
    Mentions.of(index, target, Integer.MAX_VALUE, () -> false)
        .first()
        .forEach(mention -> found.add(mention.words().start()));
    Set<String> read = new TreeSet<>();
    dump.links().stream()
        .filter(link -> link.file().equals(name))
        .forEach(link -> read.add(link.place()));

    List<String> expected = new ArrayList<>();
    List<String> actual = new ArrayList<>();
    Set<String> leftOut = new TreeSet<>();
    int links = 0;
    for (int at = text.indexOf(LINK); at >= 0; at = text.indexOf(LINK, at + 1)) {
      int start = at - links++ * (LINK.length() - WORDS.length());
      String place = place(source(linked, dump, name), at);
      boolean isRead = read.contains(place);
      boolean isFound = found.contains(start);
      if (isRead && !isFound) {
        leftOut.add(entry(outline, start).title());
      }
      expected.add(place + " " + (isRead && isFound));
      actual.add(place + " " + isFound);
      assertEquals(isFound, isWritten(outline, start), place + ": writing says something else");
    }
    assertEquals(String.join("\n", expected), String.join("\n", actual));
    assertEquals(
        new TreeSet<>(name.equals("places.org") ? LEFT_OUT : Set.of()), leftOut, "left out");
    assertTrue(read.size() > 1 && read.size() < links, "both are there");
  }

  /** Asks for the link whatever the search says of the place. */
  private static boolean isWritten(FileOutline outline, int start) {
    Span words = new Span(start, start + WORDS.length());
    EntryInfo entry = entry(outline, start);
    Span title = entry.entry().headline().title().orElseThrow();
    boolean inTitle = title.start() <= start && start < title.end();
    Mention mention = new Mention(outline, Optional.of(entry), words, inTitle ? title : words);
    return MentionLink.writing(mention, LINK).isPresent();
  }

  private static EntryInfo entry(FileOutline outline, int at) {
    return outline.entries().stream()
        .filter(
            entry -> entry.entry().ownSpan().start() <= at && at < entry.entry().ownSpan().end())
        .findFirst()
        .orElseThrow();
  }

  private static SourceText source(WorkspaceIndex index, LinksDump dump, String name) {
    return index.file(dump.root().resolve(name)).orElseThrow().outline().file().document().source();
  }

  private static String place(SourceText source, int offset) {
    TextPosition position = source.positionAt(offset);
    return (position.line() + 1) + ":" + (position.column() + 1);
  }
}
