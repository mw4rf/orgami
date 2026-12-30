package orgami.app.editor.keys;

import java.util.Map;
import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextDocument;

/**
 * One of the three ways to use the keys, with what it remembers of the keys before. Commands of one
 * key are in {@link #keys}; those of several keys, and those told by their character, go through
 * {@link #pressed} and {@link #typed}.
 */
abstract class Profile {
  final KeyLayer layer;
  final EditorControl editor;
  final TextDocument document;

  Profile(KeyLayer layer) {
    this.layer = layer;
    this.editor = layer.editor();
    this.document = editor.document();
  }

  /** The keys at the moment. The same object as long as nothing changed. */
  abstract Map<KeyStroke, EditorAction> keys();

  KeyMode mode() {
    return KeyMode.TEXT;
  }

  /** The keys of a command that is not complete; empty if there is none. */
  String pending() {
    return "";
  }

  /** Whether characters go to {@link #typed} instead of the text. */
  boolean takesText() {
    return false;
  }

  void start() {}

  /** Leaves the editor as another profile expects it. */
  void stop() {}

  /** Goes back to the state of the start. */
  void cancel() {}

  /**
   * Sees each key before the table of the editor.
   *
   * @return whether the key is done with; its character is then dropped
   */
  boolean pressed(KeyStroke stroke) {
    return false;
  }

  /**
   * Whether a key with Control is the profile's where Control is also the key of the shortcuts of
   * the window. Every key of its table is its own in any case.
   */
  boolean takesControl(KeyStroke stroke) {
    return false;
  }

  /** Gets one character, an emoji with its modifiers included. */
  void typed(String character) {}

  void mousePressed() {}

  void selected(Selection selection) {}

  void changed(TextChange change) {}
}
