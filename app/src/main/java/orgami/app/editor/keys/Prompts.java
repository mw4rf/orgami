package orgami.app.editor.keys;

import javafx.scene.input.Clipboard;

/** What the lines under the text have in common. */
final class Prompts {
  private Prompts() {}

  /** The first line of the clipboard: a search never goes over a line break. */
  static String clipboardLine() {
    String text = Clipboard.getSystemClipboard().getString();
    return text == null ? "" : text.lines().findFirst().orElse("");
  }
}
