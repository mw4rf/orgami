package orgami.app.spike.editor;

import java.util.Map;
import java.util.Optional;
import javafx.event.Event;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import orgami.app.spike.editor.text.OrgTable;
import orgami.app.spike.editor.text.TextPoint;

/**
 * Key maps on top of any {@link OrgEditor}. Event filters on the node that has the focus run before
 * everything the component does with a key, its own bindings included: this class sees every key
 * and every input method event, and the component gets only those that it lets through.
 */
public final class KeyLayer {
  private final OrgEditor editor;
  private KeyProfile profile = KeyProfile.MACOS;
  private boolean insertMode = true;

  /** True after a key was handled: the character that it types must not reach the component. */
  private boolean swallowTyped;

  private int seen;

  public KeyLayer(OrgEditor editor) {
    this.editor = editor;
    editor.keyTarget().addEventFilter(KeyEvent.ANY, this::key);
    editor
        .keyTarget()
        .addEventFilter(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, this::composition);
  }

  public void setProfile(KeyProfile newProfile) {
    profile = newProfile;
    setInsertMode(newProfile != KeyProfile.VIM);
  }

  /** Number of key events that went through this layer. */
  public int seen() {
    return seen;
  }

  private void setInsertMode(boolean insert) {
    insertMode = insert;
    editor.setBlockCaret(!insert);
  }

  private void key(KeyEvent event) {
    seen++;
    if (event.getEventType() == KeyEvent.KEY_PRESSED) {
      swallowTyped = pressed(event);
      consumeIf(swallowTyped, event);
    } else if (event.getEventType() == KeyEvent.KEY_TYPED) {
      consumeIf(swallowTyped || (!insertMode && !event.isShortcutDown()), event);
    }
  }

  /** Text composed by an input method, or typed with a dead key, does not come as a key. */
  private void composition(InputMethodEvent event) {
    consumeIf(!insertMode, event);
  }

  private static void consumeIf(boolean handled, Event event) {
    if (handled) {
      event.consume();
    }
  }

  private boolean pressed(KeyEvent event) {
    if (event.getCode() == KeyCode.TAB && insertMode) {
      Optional<TextPoint> cell =
          OrgTable.neighbour(
              editor::line, editor.lineCount(), editor.caret(), !event.isShiftDown());
      cell.ifPresent(editor::moveTo);
      return cell.isPresent();
    }
    return switch (profile) {
      case MACOS -> false;
      case EMACS -> emacs(event);
      case VIM -> vim(event);
    };
  }

  private boolean emacs(KeyEvent event) {
    if (!event.isControlDown()) {
      return false;
    }
    return switch (event.getCode()) {
      case F -> move(0, 1);
      case B -> move(0, -1);
      case N -> move(1, 0);
      case P -> move(-1, 0);
      case A -> column(0);
      case E -> column(Integer.MAX_VALUE);
      case K -> killLine();
      case SLASH -> undo();
      default -> false;
    };
  }

  private boolean vim(KeyEvent event) {
    if (event.isShortcutDown()) {
      return false;
    }
    if (insertMode) {
      if (event.getCode() == KeyCode.ESCAPE) {
        setInsertMode(false);
        return true;
      }
      return false;
    }
    Map<KeyCode, Runnable> commands =
        Map.of(
            KeyCode.H, () -> move(0, -1),
            KeyCode.J, () -> move(1, 0),
            KeyCode.K, () -> move(-1, 0),
            KeyCode.L, () -> move(0, 1),
            KeyCode.DIGIT0, () -> column(0),
            KeyCode.X, this::deleteCharacter,
            KeyCode.U, this::undo,
            KeyCode.I, () -> setInsertMode(true));
    commands.getOrDefault(event.getCode(), () -> {}).run();
    // Nothing reaches the component in normal mode, not even Enter or the arrows.
    return true;
  }

  private boolean move(int lines, int columns) {
    TextPoint caret = editor.caret();
    int line = caret.line() + lines;
    while (line > 0 && line < editor.lineCount() && editor.isHidden(line)) {
      line += lines < 0 ? -1 : 1;
    }
    if (line >= 0 && line < editor.lineCount()) {
      int column = Math.clamp(caret.column() + (long) columns, 0, editor.line(line).length());
      editor.moveTo(new TextPoint(line, column));
    }
    return true;
  }

  private boolean column(int column) {
    int line = editor.caret().line();
    editor.moveTo(new TextPoint(line, Math.min(column, editor.line(line).length())));
    return true;
  }

  private boolean killLine() {
    TextPoint caret = editor.caret();
    editor.replace(caret, new TextPoint(caret.line(), editor.line(caret.line()).length()), "");
    return true;
  }

  private void deleteCharacter() {
    TextPoint caret = editor.caret();
    if (caret.column() < editor.line(caret.line()).length()) {
      editor.replace(caret, new TextPoint(caret.line(), caret.column() + 1), "");
    }
  }

  private boolean undo() {
    editor.undo();
    return true;
  }
}
