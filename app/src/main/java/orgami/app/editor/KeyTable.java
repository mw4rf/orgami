package orgami.app.editor;

import static orgami.app.editor.KeyStroke.Modifier.ALT;
import static orgami.app.editor.KeyStroke.Modifier.CONTROL;
import static orgami.app.editor.KeyStroke.Modifier.SHIFT;
import static orgami.app.editor.KeyStroke.Modifier.SHORTCUT;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javafx.scene.input.KeyCode;
import orgami.app.editor.EditorAction.Command;
import orgami.app.editor.EditorAction.Delete;
import orgami.app.editor.EditorAction.Move;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.platform.OperatingSystem;

/**
 * What each key does in the editor. Immutable; the editor takes another one at any time, and knows
 * no key by itself.
 *
 * @param actions the keys with an action; the others go to the rest of the window
 * @param typing whether the characters of the other keys, and the text that input methods compose,
 *     go in the document; false for the command mode of a modal key map
 */
public record KeyTable(Map<KeyStroke, EditorAction> actions, boolean typing) {
  private static final KeyTable MACOS = macosKeys();
  private static final KeyTable ELSEWHERE = keysElsewhere();

  public KeyTable {
    actions = Map.copyOf(actions);
  }

  public Optional<EditorAction> action(KeyStroke stroke) {
    return Optional.ofNullable(actions.get(stroke));
  }

  /** The same table with one key changed. */
  public KeyTable with(KeyStroke stroke, EditorAction action) {
    Map<KeyStroke, EditorAction> changed = new HashMap<>(actions);
    changed.put(stroke, action);
    return new KeyTable(changed, typing);
  }

  /** The text-editing keys of a system. */
  public static KeyTable of(OperatingSystem system) {
    return system.hasCommandKey() ? MACOS : ELSEWHERE;
  }

  /** The text-editing keys of macOS, where {@code SHORTCUT} is Command. */
  public static KeyTable macos() {
    return MACOS;
  }

  private static KeyTable macosKeys() {
    Map<KeyStroke, EditorAction> keys = new HashMap<>();
    move(keys, KeyCode.LEFT, Motion.CHARACTER_BACK);
    move(keys, KeyCode.RIGHT, Motion.CHARACTER_FORWARD);
    move(keys, KeyCode.LEFT, Motion.WORD_BACK, ALT);
    move(keys, KeyCode.RIGHT, Motion.WORD_FORWARD, ALT);
    move(keys, KeyCode.LEFT, Motion.VISUAL_LINE_START, SHORTCUT);
    move(keys, KeyCode.RIGHT, Motion.VISUAL_LINE_END, SHORTCUT);
    move(keys, KeyCode.UP, Motion.UP);
    move(keys, KeyCode.DOWN, Motion.DOWN);
    move(keys, KeyCode.UP, Motion.LINE_BACK, ALT);
    move(keys, KeyCode.DOWN, Motion.LINE_FORWARD, ALT);
    move(keys, KeyCode.UP, Motion.DOCUMENT_START, SHORTCUT);
    move(keys, KeyCode.DOWN, Motion.DOCUMENT_END, SHORTCUT);
    move(keys, KeyCode.HOME, Motion.VISUAL_LINE_START);
    move(keys, KeyCode.END, Motion.VISUAL_LINE_END);
    move(keys, KeyCode.PAGE_UP, Motion.PAGE_UP);
    move(keys, KeyCode.PAGE_DOWN, Motion.PAGE_DOWN);
    move(keys, KeyCode.B, Motion.CHARACTER_BACK, CONTROL);
    move(keys, KeyCode.F, Motion.CHARACTER_FORWARD, CONTROL);
    move(keys, KeyCode.P, Motion.UP, CONTROL);
    move(keys, KeyCode.N, Motion.DOWN, CONTROL);
    move(keys, KeyCode.A, Motion.LINE_START, CONTROL);
    move(keys, KeyCode.E, Motion.LINE_END, CONTROL);
    keys.put(KeyStroke.of(KeyCode.PAGE_UP, ALT), Command.SCROLL_PAGE_UP);
    keys.put(KeyStroke.of(KeyCode.PAGE_DOWN, ALT), Command.SCROLL_PAGE_DOWN);

    keys.put(KeyStroke.of(KeyCode.BACK_SPACE, ALT), new Delete(Motion.WORD_BACK));
    keys.put(KeyStroke.of(KeyCode.DELETE, ALT), new Delete(Motion.WORD_FORWARD));
    keys.put(KeyStroke.of(KeyCode.BACK_SPACE, SHORTCUT), new Delete(Motion.VISUAL_LINE_START));
    keys.put(KeyStroke.of(KeyCode.DELETE, SHORTCUT), new Delete(Motion.VISUAL_LINE_END));
    keys.put(KeyStroke.of(KeyCode.H, CONTROL), new Delete(Motion.CHARACTER_BACK));
    keys.put(KeyStroke.of(KeyCode.D, CONTROL), new Delete(Motion.CHARACTER_FORWARD));

    keys.put(KeyStroke.of(KeyCode.TAB, CONTROL), Command.FOCUS_NEXT);
    keys.put(KeyStroke.of(KeyCode.TAB, CONTROL, SHIFT), Command.FOCUS_PREVIOUS);
    putCommon(keys);
    return new KeyTable(keys, true);
  }

  /** The keys of a text field on Windows and on Linux, where {@code SHORTCUT} is Control. */
  private static KeyTable keysElsewhere() {
    Map<KeyStroke, EditorAction> keys = new HashMap<>();
    move(keys, KeyCode.LEFT, Motion.CHARACTER_BACK);
    move(keys, KeyCode.RIGHT, Motion.CHARACTER_FORWARD);
    move(keys, KeyCode.LEFT, Motion.WORD_BACK, SHORTCUT);
    move(keys, KeyCode.RIGHT, Motion.WORD_FORWARD, SHORTCUT);
    move(keys, KeyCode.UP, Motion.UP);
    move(keys, KeyCode.DOWN, Motion.DOWN);
    move(keys, KeyCode.UP, Motion.LINE_BACK, SHORTCUT);
    move(keys, KeyCode.DOWN, Motion.LINE_FORWARD, SHORTCUT);
    move(keys, KeyCode.HOME, Motion.VISUAL_LINE_START);
    move(keys, KeyCode.END, Motion.VISUAL_LINE_END);
    move(keys, KeyCode.HOME, Motion.DOCUMENT_START, SHORTCUT);
    move(keys, KeyCode.END, Motion.DOCUMENT_END, SHORTCUT);
    move(keys, KeyCode.PAGE_UP, Motion.PAGE_UP);
    move(keys, KeyCode.PAGE_DOWN, Motion.PAGE_DOWN);
    keys.put(KeyStroke.of(KeyCode.PAGE_UP, ALT), Command.SCROLL_PAGE_UP);
    keys.put(KeyStroke.of(KeyCode.PAGE_DOWN, ALT), Command.SCROLL_PAGE_DOWN);
    keys.put(KeyStroke.of(KeyCode.BACK_SPACE, SHORTCUT), new Delete(Motion.WORD_BACK));
    keys.put(KeyStroke.of(KeyCode.DELETE, SHORTCUT), new Delete(Motion.WORD_FORWARD));
    keys.put(KeyStroke.of(KeyCode.TAB, SHORTCUT), Command.FOCUS_NEXT);
    keys.put(KeyStroke.of(KeyCode.TAB, SHORTCUT, SHIFT), Command.FOCUS_PREVIOUS);
    putCommon(keys);
    keys.put(KeyStroke.of(KeyCode.Y, SHORTCUT), Command.REDO);
    keys.put(KeyStroke.of(KeyCode.DELETE, SHIFT), Command.CUT);
    keys.put(KeyStroke.of(KeyCode.INSERT, SHORTCUT), Command.COPY);
    keys.put(KeyStroke.of(KeyCode.INSERT, SHIFT), Command.PASTE);
    return new KeyTable(keys, true);
  }

  /** Those that every system has, with its own shortcut key. */
  private static void putCommon(Map<KeyStroke, EditorAction> keys) {
    for (Modifier[] shift : new Modifier[][] {{}, {SHIFT}}) {
      keys.put(KeyStroke.of(KeyCode.ENTER, shift), Command.NEW_LINE);
      keys.put(KeyStroke.of(KeyCode.BACK_SPACE, shift), new Delete(Motion.CHARACTER_BACK));
      keys.put(KeyStroke.of(KeyCode.DELETE, shift), new Delete(Motion.CHARACTER_FORWARD));
    }
    keys.put(KeyStroke.of(KeyCode.TAB), Command.TAB);
    keys.put(KeyStroke.of(KeyCode.X, SHORTCUT), Command.CUT);
    keys.put(KeyStroke.of(KeyCode.C, SHORTCUT), Command.COPY);
    keys.put(KeyStroke.of(KeyCode.V, SHORTCUT), Command.PASTE);
    keys.put(KeyStroke.of(KeyCode.A, SHORTCUT), Command.SELECT_ALL);
    keys.put(KeyStroke.of(KeyCode.Z, SHORTCUT), Command.UNDO);
    keys.put(KeyStroke.of(KeyCode.Z, SHORTCUT, SHIFT), Command.REDO);
  }

  /** Binds a motion, and with Shift the same motion that extends the selection. */
  private static void move(
      Map<KeyStroke, EditorAction> keys, KeyCode key, Motion motion, Modifier... modifiers) {
    keys.put(KeyStroke.of(key, modifiers), new Move(motion, false));
    Set<Modifier> withShift = new HashSet<>(Set.of(modifiers));
    withShift.add(SHIFT);
    keys.put(new KeyStroke(key, withShift), new Move(motion, true));
  }
}
