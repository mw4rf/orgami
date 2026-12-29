package orgami.app.editor;

import java.util.Optional;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;

/**
 * The text of the clipboard of the system, with lines that end with {@code \n}. A carriage return
 * alone is the line break of some old applications; in what an editor of orgami has copied it is a
 * character of the text, and stays.
 */
public final class TextClipboard {
  /** What was put there last, or null. */
  private static String own;

  private TextClipboard() {}

  public static boolean put(String text) {
    String lines = text.replace("\r\n", "\n");
    ClipboardContent content = new ClipboardContent();
    content.putString(lines);
    own = lines;
    return Clipboard.getSystemClipboard().setContent(content);
  }

  /** What is there; empty if there is no text. */
  public static Optional<String> text() {
    return Optional.ofNullable(Clipboard.getSystemClipboard().getString())
        .filter(text -> !text.isEmpty());
  }

  /** The same text with its line breaks as {@code \n}. */
  public static String lines(String text) {
    return text.equals(own) ? text : text.replace("\r\n", "\n").replace('\r', '\n');
  }
}
