package orgami.app.editor;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.text.Text;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** An editor in a window of the headless screen, and what a user does with it. */
final class EditorDriver {
  static final int WIDTH = 700;
  static final int HEIGHT = 600;

  final EditorControl editor;
  final Scene scene;

  private EditorDriver(EditorControl editor, Scene scene) {
    this.editor = editor;
    this.scene = scene;
  }

  static EditorDriver show(String text) {
    EditorControl editor =
        HeadlessFx.call(() -> {
          EditorControl created = new EditorControl(Messages.load(Messages.Language.ENGLISH));
          created.load(text);
          return created;
        });
    EditorDriver driver = new EditorDriver(editor, Snapshots.show(editor, WIDTH, HEIGHT));
    driver.run(editor::requestFocus);
    return driver;
  }

  /** Runs an action, then waits for the layout that follows it. */
  void run(Runnable action) {
    HeadlessFx.run(action);
    HeadlessFx.awaitLayout(scene);
  }

  String text() {
    return HeadlessFx.call(editor::text);
  }

  Selection selection() {
    return HeadlessFx.call(editor::selection);
  }

  TextPoint caret() {
    return selection().caret();
  }

  String selectedText() {
    return HeadlessFx.call(() -> {
      Selection selection = editor.selection();
      return editor.document().text(selection.start(), selection.end());
    });
  }

  void moveTo(int line, int column) {
    run(() -> editor.moveTo(new TextPoint(line, column)));
  }

  void select(int line, int column, int endLine, int endColumn) {
    run(() -> editor.select(new TextPoint(line, column), new TextPoint(endLine, endColumn)));
  }

  void replace(int line, int column, int endLine, int endColumn, String text) {
    run(() -> editor.replace(new TextPoint(line, column), new TextPoint(endLine, endColumn), text));
  }

  // Keys

  void press(KeyCode code, Modifier... modifiers) {
    run(() -> pressNow(code, modifiers));
  }

  void pressNow(KeyCode code, Modifier... modifiers) {
    fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code, modifiers);
    fire(KeyEvent.KEY_RELEASED, KeyEvent.CHAR_UNDEFINED, code, modifiers);
  }

  /** A key that writes characters: pressed, typed and released, as the platform sends it. */
  void type(String character, KeyCode code, Modifier... modifiers) {
    run(() -> typeNow(character, code, modifiers));
  }

  void typeNow(String character, KeyCode code, Modifier... modifiers) {
    fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code, modifiers);
    fire(KeyEvent.KEY_TYPED, character, KeyCode.UNDEFINED, modifiers);
    fire(KeyEvent.KEY_RELEASED, KeyEvent.CHAR_UNDEFINED, code, modifiers);
  }

  void type(String text) {
    text.codePoints().forEach(c -> type(Character.toString(c), KeyCode.UNDEFINED));
  }

  private void fire(
      EventType<KeyEvent> type, String character, KeyCode code, Modifier... modifiers) {
    List<Modifier> held = List.of(modifiers);
    boolean mac = shortcutIsCommand();
    editor.fireEvent(
        new KeyEvent(
            type,
            character,
            "",
            code,
            held.contains(Modifier.SHIFT),
            held.contains(Modifier.CONTROL) || (!mac && held.contains(Modifier.SHORTCUT)),
            held.contains(Modifier.ALT),
            mac && held.contains(Modifier.SHORTCUT)));
  }

  /** Goes to the start of a line of the screen, with the key of the system for it. */
  void lineStart() {
    if (shortcutIsCommand()) {
      press(KeyCode.LEFT, Modifier.SHORTCUT);
    } else {
      press(KeyCode.HOME);
    }
  }

  /** Goes to the end of a line of the screen. */
  void lineEnd() {
    if (shortcutIsCommand()) {
      press(KeyCode.RIGHT, Modifier.SHORTCUT);
    } else {
      press(KeyCode.END);
    }
  }

  /** Goes to the end of the text. */
  void textEnd() {
    press(shortcutIsCommand() ? KeyCode.DOWN : KeyCode.END, Modifier.SHORTCUT);
  }

  /** False on Linux, where Control is the key of shortcuts. */
  static boolean shortcutIsCommand() {
    return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.A, false, false, false, true)
        .isShortcutDown();
  }

  // Input methods

  void compose(String composed, String committed) {
    compose(composed, committed, composed.length());
  }

  void compose(String composed, String committed, int caret) {
    List<InputMethodTextRun> runs =
        composed.isEmpty()
            ? List.of()
            : List.of(new InputMethodTextRun(composed, InputMethodHighlight.UNSELECTED_RAW));
    compose(runs, committed, caret);
  }

  void compose(List<InputMethodTextRun> runs, String committed, int caret) {
    run(() ->
        editor.fireEvent(
            new InputMethodEvent(
                InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, runs, committed, caret)));
  }

  // Mouse

  void click(Point2D at, int count, boolean shift) {
    run(() -> {
      mouse(MouseEvent.MOUSE_PRESSED, at, MouseButton.PRIMARY, count, shift);
      mouse(MouseEvent.MOUSE_RELEASED, at, MouseButton.PRIMARY, count, shift);
    });
  }

  void mouse(EventType<MouseEvent> type, Point2D at, MouseButton button, int count, boolean shift) {
    boolean down = type != MouseEvent.MOUSE_RELEASED && button == MouseButton.PRIMARY;
    boolean secondary = type != MouseEvent.MOUSE_RELEASED && button == MouseButton.SECONDARY;
    editor.fireEvent(
        new MouseEvent(
            type,
            at.getX(),
            at.getY(),
            at.getX(),
            at.getY(),
            button,
            count,
            shift,
            false,
            false,
            false,
            down,
            false,
            secondary,
            false,
            false,
            true,
            new PickResult(editor, at.getX(), at.getY())));
  }

  /** The middle of the bar before a character, where a click puts the caret there. */
  Point2D pointOf(int line, int column) {
    return HeadlessFx.call(() -> {
      Rectangle2D box =
          editor
              .viewport()
              .boundsOf(new TextPoint(line, column), new TextPoint(line, column))
              .getFirst();
      return new Point2D(box.getMinX() + 1, (box.getMinY() + box.getMaxY()) / 2);
    });
  }

  // What is displayed

  List<RowView> rows() {
    return HeadlessFx.call(() -> List.copyOf(editor.viewport().shown()));
  }

  /** The text of the visible lines. */
  List<String> displayed() {
    return HeadlessFx.call(() ->
        editor.viewport().shown().stream()
            .map(row -> runs(row).map(Text::getText).collect(Collectors.joining()))
            .toList());
  }

  /** Without the pictures, which are below the text. */
  static Stream<Text> runs(RowView row) {
    return row.getChildren().stream().filter(Text.class::isInstance).map(Text.class::cast);
  }

  Rectangle2D caretBounds() {
    return HeadlessFx.call(() -> editor.viewport().caretBounds());
  }

  double caretWidth() {
    return HeadlessFx.call(() -> editor.viewport().caretNode().getLayoutBounds().getWidth());
  }
}
