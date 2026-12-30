package orgami.app.editor.keys;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javafx.event.EventType;
import javafx.scene.Scene;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.org.OrgSample;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.platform.OperatingSystem;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.engine.preferences.EditorPreferences.Keymap;

/**
 * An editor with its key layer in a scene, used by every row of a table.
 *
 * <p>In the texts, {@code |} is the caret and {@code «} the other end of the selection. In the
 * keys, a character is itself, {@code <C-x>} is with Control, {@code <M-x>} with Option, {@code
 * <D-x>} with Command and {@code <S-…>} with Shift; {@code <Esc>}, {@code <CR>}, {@code <BS>},
 * {@code <Space>}, {@code <Left>}… are the other keys. {@code <ime:x>} is a text that an input
 * method commits.
 */
final class KeysDriver {
  private static final Map<String, KeyCode> NAMES =
      Map.ofEntries(
          Map.entry("Esc", KeyCode.ESCAPE),
          Map.entry("CR", KeyCode.ENTER),
          Map.entry("BS", KeyCode.BACK_SPACE),
          Map.entry("Del", KeyCode.DELETE),
          Map.entry("Space", KeyCode.SPACE),
          Map.entry("Tab", KeyCode.TAB),
          Map.entry("Left", KeyCode.LEFT),
          Map.entry("Right", KeyCode.RIGHT),
          Map.entry("Up", KeyCode.UP),
          Map.entry("Down", KeyCode.DOWN),
          Map.entry("Home", KeyCode.HOME),
          Map.entry("End", KeyCode.END),
          Map.entry("Shift", KeyCode.SHIFT),
          Map.entry("F5", KeyCode.F5),
          Map.entry("/", KeyCode.SLASH),
          Map.entry("_", KeyCode.MINUS),
          Map.entry("<", KeyCode.COMMA),
          Map.entry(">", KeyCode.PERIOD),
          Map.entry("{", KeyCode.OPEN_BRACKET),
          Map.entry("}", KeyCode.CLOSE_BRACKET),
          Map.entry("[", KeyCode.OPEN_BRACKET));

  /** Characters that need Shift where the names above are the keys of an American keyboard. */
  private static final String SHIFTED = "_<>{}";

  final EditorControl editor;
  final KeyLayer layer;
  final Scene scene;
  private final Keymap keymap;

  /** The keys that nothing in the editor took, as the window gets them. */
  final List<KeyStroke> left = new ArrayList<>();

  /** The characters that nothing in the editor took. */
  final List<String> leftTyped = new ArrayList<>();

  KeysDriver(Keymap keymap) {
    this(keymap, OperatingSystem.current());
  }

  /** An editor with the keys of a system, on any host. */
  KeysDriver(Keymap keymap, OperatingSystem system) {
    this.keymap = keymap;
    editor = HeadlessFx.call(() -> new EditorControl(Messages.load(Messages.Language.ENGLISH)));
    layer =
        HeadlessFx.call(() -> {
          KeyLayer created = new KeyLayer(editor, Messages.load(Messages.Language.ENGLISH), system);
          created.use(keymap);
          return created;
        });
    scene = Snapshots.show(editor, 700, 600);
    HeadlessFx.run(() -> {
      scene.addEventHandler(KeyEvent.KEY_PRESSED, event -> left.add(KeyStroke.of(event)));
      scene.addEventHandler(KeyEvent.KEY_TYPED, event -> leftTyped.add(event.getCharacter()));
      editor.requestFocus();
    });
  }

  /** An editor of Org text, with its styles and folds, as the application sets it up. */
  static KeysDriver org(Keymap keymap) {
    KeysDriver driver = new KeysDriver(keymap);
    HeadlessFx.run(() -> OrgMode.install(driver.layer, OrgSample.SETTINGS));
    return driver;
  }

  /** Starts again on a text, with an empty clipboard and a profile that remembers nothing. */
  void start(String marked) {
    HeadlessFx.run(() -> {
      layer.use(keymap == Keymap.MACOS ? Keymap.VIM : Keymap.MACOS);
      layer.use(keymap);
      ClipboardContent nothing = new ClipboardContent();
      nothing.putString("");
      Clipboard.getSystemClipboard().setContent(nothing);
      editor.editableProperty().set(true);
      load(marked);
      left.clear();
      leftTyped.clear();
    });
    layOut();
  }

  private void load(String marked) {
    String plain = marked.replace("|", "").replace("«", "");
    editor.load(plain);
    layer.reset();
    TextDocument document = editor.document();
    int caret = marked.replace("«", "").indexOf('|');
    int anchor = marked.replace("|", "").indexOf('«');
    TextPoint at = document.pointAt(Math.max(0, caret));
    editor.select(anchor < 0 ? at : document.pointAt(anchor), at);
  }

  /**
   * Without a pulse: windows are closed after each test, and to show one again for a row is slow.
   */
  private void layOut() {
    HeadlessFx.run(() -> {
      scene.getRoot().applyCss();
      scene.getRoot().layout();
    });
  }

  /** Shows the window again, for an image. */
  void show() {
    HeadlessFx.show((Stage) HeadlessFx.call(scene::getWindow), 700, 600);
  }

  /** The text with the caret and the other end of the selection. */
  String state() {
    return HeadlessFx.call(() -> {
      Selection selection = editor.selection();
      StringBuilder text = new StringBuilder(editor.text());
      int caret = editor.document().offsetOf(selection.caret());
      int anchor = editor.document().offsetOf(selection.anchor());
      if (anchor != caret) {
        text.insert(Math.max(anchor, caret), anchor > caret ? "«" : "|");
        text.insert(Math.min(anchor, caret), anchor > caret ? "|" : "«");
      } else {
        text.insert(caret, "|");
      }
      return text.toString();
    });
  }

  String text() {
    return HeadlessFx.call(editor::text);
  }

  void run(Runnable action) {
    HeadlessFx.run(action);
  }

  String clipboard() {
    return HeadlessFx.call(() -> Clipboard.getSystemClipboard().getString());
  }

  void copyElsewhere(String text) {
    HeadlessFx.run(() -> {
      ClipboardContent content = new ClipboardContent();
      content.putString(text);
      Clipboard.getSystemClipboard().setContent(content);
    });
  }

  /** The line under the text. */
  String shown() {
    return HeadlessFx.call(layer::shown);
  }

  void keys(String keys) {
    HeadlessFx.run(() -> {
      int at = 0;
      while (at < keys.length()) {
        int close = keys.charAt(at) == '<' ? keys.indexOf('>', at + 2) : -1;
        if (close > 0 && keys.startsWith(">", close + 1) && keys.charAt(close - 1) == '-') {
          close++;
        }
        if (close > 0) {
          named(keys.substring(at + 1, close));
          at = close + 1;
        } else {
          String character = Character.toString(keys.codePointAt(at));
          boolean letter = character.matches("[a-zA-Z]");
          boolean capital = character.matches("[A-Z]");
          press(
              letter ? KeyCode.valueOf(character.toUpperCase(Locale.ROOT)) : KeyCode.UNDEFINED,
              character,
              capital ? Set.of(Modifier.SHIFT) : Set.of());
          at += character.length();
        }
      }
    });
    layOut();
  }

  private void named(String name) {
    if (name.startsWith("ime:")) {
      commit(name.substring(4));
      return;
    }
    if (name.startsWith("alt:")) {
      press(KeyCode.UNDEFINED, name.substring(4), Set.of(Modifier.ALT));
      return;
    }
    String rest = name;
    Set<Modifier> modifiers = new HashSet<>();
    while (rest.length() > 2 && rest.charAt(1) == '-') {
      modifiers.add(
          switch (rest.charAt(0)) {
            case 'C' -> Modifier.CONTROL;
            case 'M' -> Modifier.ALT;
            case 'D' -> Modifier.SHORTCUT;
            case 'S' -> Modifier.SHIFT;
            default -> throw new IllegalArgumentException("Unknown key " + name);
          });
      rest = rest.substring(2);
    }
    if (SHIFTED.contains(rest)) {
      modifiers.add(Modifier.SHIFT);
    }
    KeyCode code = NAMES.get(rest);
    if (code == null) {
      code = KeyCode.valueOf(rest.toUpperCase(Locale.ROOT));
    }
    // What the platform types with it: a control character, or a sign that nobody expects.
    String character =
        switch (code) {
          case ESCAPE -> "\u001b";
          case ENTER -> "\r";
          case BACK_SPACE -> "\b";
          case TAB -> "\t";
          case SPACE -> " ";
          default ->
              code.isArrowKey()
                      || code.isNavigationKey()
                      || code.isFunctionKey()
                      || code.isModifierKey()
                  ? ""
                  : modifiers.contains(Modifier.CONTROL)
                      ? "\u0001"
                      : modifiers.contains(Modifier.ALT) ? "ƒ" : rest;
        };
    press(code, character, modifiers);
  }

  /** One event of the key of a letter or a digit, typing it whatever is held down. */
  void fire(EventType<KeyEvent> type, String character, Set<Modifier> modifiers) {
    boolean typed = type == KeyEvent.KEY_TYPED;
    HeadlessFx.run(() ->
        fire(
            type,
            typed ? character : KeyEvent.CHAR_UNDEFINED,
            typed ? KeyCode.UNDEFINED : KeyCode.getKeyCode(character.toUpperCase(Locale.ROOT)),
            modifiers));
  }

  private void press(KeyCode code, String character, Set<Modifier> modifiers) {
    fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code, modifiers);
    if (!character.isEmpty()) {
      fire(KeyEvent.KEY_TYPED, character, KeyCode.UNDEFINED, modifiers);
    }
    fire(KeyEvent.KEY_RELEASED, KeyEvent.CHAR_UNDEFINED, code, modifiers);
  }

  private void fire(
      EventType<KeyEvent> type, String character, KeyCode code, Set<Modifier> modifiers) {
    editor.fireEvent(
        new KeyEvent(
            type,
            character,
            "",
            code,
            modifiers.contains(Modifier.SHIFT),
            modifiers.contains(Modifier.CONTROL)
                || !isMac() && modifiers.contains(Modifier.SHORTCUT),
            modifiers.contains(Modifier.ALT),
            isMac() && modifiers.contains(Modifier.SHORTCUT)));
  }

  /** What an input method sends while it composes. */
  void compose(String composed) {
    HeadlessFx.run(() ->
        editor.fireEvent(
            new InputMethodEvent(
                InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                List.of(new InputMethodTextRun(composed, InputMethodHighlight.UNSELECTED_RAW)),
                "",
                composed.length())));
  }

  private void commit(String committed) {
    editor.fireEvent(
        new InputMethodEvent(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, List.of(), committed, 0));
  }

  static boolean isMac() {
    return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.A, false, false, false, true)
        .isShortcutDown();
  }
}
