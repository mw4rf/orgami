package orgami.app.editor;

import javafx.scene.image.Image;

/** What the editor shows below a line of the text, without any place in the text. */
public sealed interface LinePicture {
  /** The text for a screen reader; one that is told is its own text. */
  String name();

  /**
   * An image.
   *
   * @param width the width that it takes, whatever that of the image is
   * @param height the height that it takes
   */
  record Drawn(Image image, double width, double height, String name) implements LinePicture {
    /** Without the name: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Drawn[" + width + ", " + height + "]";
    }
  }

  /** One line of text in the place of an image that is not there. */
  record Told(String name) implements LinePicture {
    /** Without the text: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Told[length=" + name.length() + "]";
    }
  }
}
