package orgami.app.editor;

import java.util.List;
import orgami.app.editor.text.TextDocument;

/**
 * Gives the pictures that the editor shows below a line. It is asked again for every visible line
 * at every layout, so for each key typed: it answers from what it knows, and calls {@link
 * EditorControl#restyle} when it knows more.
 */
@FunctionalInterface
public interface LinePictures {
  LinePictures NONE = (document, line, width) -> List.of();

  /**
   * @param width that of the text, which no picture is wider than
   */
  List<LinePicture> of(TextDocument document, int line, double width);
}
