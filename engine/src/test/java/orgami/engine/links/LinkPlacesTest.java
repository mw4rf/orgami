package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.TextPosition;

/** The places where a text that looks like a link is one: those where Emacs opens it. */
class LinkPlacesTest {
  private static final Path DIRECTORY =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.oracle.directory")))
          .resolve("cases/links");
  private static final String PLACE = "place: places.org ";

  /**
   * Where orgami sees a link and Emacs none: the parser takes the lines of these for text (see
   * {@code SectionParser}).
   */
  private static final Map<String, String> DEVIATIONS =
      Map.of("93:10", "a diary expression", "96:1", "a LaTeX environment");

  @Test
  void aLinkIsWhereEmacsOpensIt() throws Exception {
    Map<String, Boolean> expected = new TreeMap<>();
    for (String block : Files.readString(DIRECTORY.resolve("places.places")).split("\n\n")) {
      if (block.startsWith(PLACE)) {
        String place = block.substring(PLACE.length()).split(" ")[0];
        boolean opens =
            Arrays.stream(block.split("\n")).anyMatch(line -> line.startsWith("opens: other.org"));
        expected.put(place, opens || DEVIATIONS.containsKey(place));
      }
    }
    assertEquals(63, expected.size());

    SourceText source =
        SourceText.of(Files.readString(DIRECTORY.resolve("places").resolve("places.org")));
    FileOutline outline =
        FileOutline.of(
            new SettingsReader(Preferences.DEFAULTS)
                .read(Path.of("places.org").toAbsolutePath(), source));
    Map<String, Boolean> actual = new TreeMap<>();
    expected.keySet().forEach(place -> actual.put(place, false));
    for (LinkPlace place : LinkPlace.all(outline)) {
      if (place.link().kind() == Link.Kind.FILE) {
        actual.put(place(source, place.link().span().start()), true);
      }
    }
    assertEquals(expected, actual);
  }

  private static String place(SourceText source, int offset) {
    TextPosition position = source.positionAt(offset);
    String before = source.text(new Span(offset - position.column(), offset));
    return (position.line() + 1) + ":" + (before.length() + 1);
  }
}
