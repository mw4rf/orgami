package orgami.app.editor.keys;

import static orgami.app.editor.KeyStroke.Modifier.CONTROL;
import static orgami.app.editor.KeyStroke.Modifier.SHIFT;

import java.util.HashMap;
import java.util.Map;
import javafx.scene.input.KeyCode;
import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorAction.Move;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyTable;
import orgami.app.editor.Motion;

/**
 * The text keys of the system: the table of the editor, and on macOS the Control keys of the system
 * that it does not have. The text that Control-K takes is kept apart from the clipboard, as macOS
 * does.
 */
final class MacProfile extends Profile {
  private final Kills kills;
  private final Map<KeyStroke, EditorAction> keys;

  MacProfile(KeyLayer layer) {
    super(layer);
    kills = new Kills(editor, new KillRing(false));
    keys = keys(layer, kills);
  }

  /** The text keys of the system of a layer. */
  static Map<KeyStroke, EditorAction> keys(KeyLayer layer, Kills kills) {
    Map<KeyStroke, EditorAction> all = new HashMap<>(base(layer));
    if (layer.system().hasCommandKey()) {
      all.putAll(added(layer, kills));
    }
    return Map.copyOf(all);
  }

  static Map<KeyStroke, EditorAction> base(KeyLayer layer) {
    return KeyTable.of(layer.system()).actions();
  }

  /** The keys that are not in the table of the editor. */
  static Map<KeyStroke, EditorAction> added(KeyLayer layer, Kills kills) {
    return Map.of(
        KeyStroke.of(KeyCode.K, CONTROL), layer.action("kill-line", kills::killLine),
        KeyStroke.of(KeyCode.Y, CONTROL), layer.action("yank", kills::yank),
        KeyStroke.of(KeyCode.T, CONTROL),
            layer.action("transpose-characters", kills::transposeCharacters),
        KeyStroke.of(KeyCode.O, CONTROL), layer.action("open-line", kills::openLine),
        KeyStroke.of(KeyCode.V, CONTROL), new Move(Motion.PAGE_DOWN, false),
        KeyStroke.of(KeyCode.V, CONTROL, SHIFT), new Move(Motion.PAGE_DOWN, true));
  }

  @Override
  Map<KeyStroke, EditorAction> keys() {
    return keys;
  }

  @Override
  boolean pressed(KeyStroke stroke) {
    kills.nextCommand();
    return false;
  }

  @Override
  void mousePressed() {
    kills.forget();
  }

  @Override
  void cancel() {
    kills.forget();
  }
}
