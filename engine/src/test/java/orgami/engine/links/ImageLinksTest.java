package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.engine.links.ImageLink.Width;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;

/** What the comparison with Emacs does not have; see {@link AttachmentsDumpTest}. */
class ImageLinksTest {
  private static ImageLinks links(String text) {
    return new ImageLinks(OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS), Map.of());
  }

  /** The image goes below the line where its link ends. */
  @Test
  void aLinkOnTwoLinesIsOnTheSecondOne() {
    ImageLinks links = links("One\n[[file:a\nb.png]] two\nthree\n");

    assertEquals(List.of(), links.endingOn(1));
    assertEquals("a b.png", links.endingOn(2).getFirst().path());
    assertEquals(List.of(), links.endingOn(3));
  }

  @Test
  void aWidthThatNoScreenHasIsAWidthStill() {
    assertEquals(
        Optional.of(new Width.Points(Integer.MAX_VALUE)), ImageLinks.width("99999999999999"));
    assertEquals(Optional.of(new Width.Share(3)), ImageLinks.width("300%"));
    assertEquals(Optional.empty(), ImageLinks.width("%"));
    assertEquals(Optional.empty(), ImageLinks.width("0.0"));
  }

  @Test
  void thePathIsNotInItsDescription() {
    ImageLink link = links("[[file:secret.png]]\n").all().getFirst();

    assertEquals("ImageLink[span=" + link.span() + ", attached=false]", link.toString());
  }

  @Test
  void anEmptyTextHasNone() {
    assertEquals(List.of(), links("").all());
    assertEquals(List.of(), links("").endingOn(0));
  }
}
