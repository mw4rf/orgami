package orgami.app.note;

import static orgami.app.editor.KeyStroke.Modifier.ALT;
import static orgami.app.editor.KeyStroke.Modifier.CONTROL;
import static orgami.app.editor.KeyStroke.Modifier.SHIFT;

import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javafx.scene.input.KeyCode;
import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.keys.KeyLayer;
import orgami.app.editor.keys.KeyMode;
import orgami.app.platform.OperatingSystem;
import orgami.engine.preferences.EditorPreferences.Keymap;

/**
 * Which key runs which command of the text. Those of the first group are the same in the three key
 * maps, but for the arrows to the left and right; where their command does not apply, the key does
 * what the map has for it. Shift-Enter is left alone: it always begins a line and nothing else.
 * Emacs also has the keys of Org that begin with C-c, and Vim has {@code <<}, {@code >>} and {@code
 * gx}. The commands of the menu have the shortcuts of the application, in every map.
 */
final class CommandKeys {
  private record Bound(String id, BooleanSupplier command) implements EditorAction {
    @Override
    public boolean perform(EditorControl editor) {
      return command.getAsBoolean();
    }
  }

  /** What the keys run. */
  interface Commands {
    /** Runs a command; false if it does not apply, and the key has its other meaning. */
    boolean run(TextCommand command);

    /** Runs a command for a key that has no other meaning. */
    void runHere(TextCommand command);

    void cycleState();

    void insertTimestamp(boolean active);

    void insertDrawer();

    void followLink();

    /** Follows the link at the caret for Enter, if the preferences say so and there is one. */
    boolean followLinkByReturn();

    void insertLink();

    void toggleImages();
  }

  private final KeyLayer layer;
  private final Commands commands;

  private CommandKeys(KeyLayer layer, Commands commands) {
    this.layer = layer;
    this.commands = commands;
  }

  static void bind(KeyLayer layer, Commands commands) {
    CommandKeys keys = new CommandKeys(layer, commands);
    keys.bindEverywhere();
    keys.bindEmacs();
    keys.bindVim();
  }

  private void bindEverywhere() {
    layer.bind(
        KeyStroke.of(KeyCode.ENTER),
        new Bound(
            "follow-link-by-return", () -> layer.mode().writes() && commands.followLinkByReturn()));
    // In the normal mode of Vim, Enter writes nothing and Tab only goes from cell to cell.
    onKey(KeyStroke.of(KeyCode.ENTER), TextCommand.CONTINUE, KeyMode::writes);
    onKey(KeyStroke.of(KeyCode.TAB), TextCommand.FORWARD, KeyMode::writes);
    onKey(KeyStroke.of(KeyCode.TAB, SHIFT), TextCommand.BACK, KeyMode::writes);
    onKey(KeyStroke.of(KeyCode.TAB), TextCommand.NEXT_CELL, mode -> mode == KeyMode.NORMAL);
    onKey(
        KeyStroke.of(KeyCode.TAB, SHIFT),
        TextCommand.PREVIOUS_CELL,
        mode -> mode == KeyMode.NORMAL);
    onKey(KeyStroke.of(KeyCode.ENTER, ALT), TextCommand.NEW_ITEM, KeyMode::writes);
    onKey(KeyStroke.of(KeyCode.ENTER, ALT, SHIFT), TextCommand.NEW_CHECKBOX, KeyMode::writes);
    onKey(KeyStroke.of(KeyCode.UP, ALT), TextCommand.UP, _ -> true);
    onKey(KeyStroke.of(KeyCode.DOWN, ALT), TextCommand.DOWN, _ -> true);
    onKey(KeyStroke.of(KeyCode.UP, ALT, SHIFT), TextCommand.FAR_UP, _ -> true);
    onKey(KeyStroke.of(KeyCode.DOWN, ALT, SHIFT), TextCommand.FAR_DOWN, _ -> true);
    sideways(KeyCode.LEFT, TextCommand.LEFT, TextCommand.FAR_LEFT);
    sideways(KeyCode.RIGHT, TextCommand.RIGHT, TextCommand.FAR_RIGHT);
  }

  /**
   * Org has these on Meta and an arrow. In the map of macOS, Option and an arrow go by words
   * everywhere, as in every text field there, and the commands also need Control. On the other
   * systems words go with Control, and Alt is free.
   */
  private void sideways(KeyCode key, TextCommand command, TextCommand far) {
    Predicate<KeyMode> words =
        _ -> layer.keymap() == Keymap.MACOS && layer.system() == OperatingSystem.MACOS;
    onKey(KeyStroke.of(key, ALT), command, words.negate());
    onKey(KeyStroke.of(key, ALT, SHIFT), far, words.negate());
    onKey(KeyStroke.of(key, CONTROL, ALT), command, words);
    onKey(KeyStroke.of(key, CONTROL, ALT, SHIFT), far, words);
  }

  private void onKey(KeyStroke stroke, TextCommand command, Predicate<KeyMode> modes) {
    layer.bind(
        stroke, new Bound(id(command), () -> modes.test(layer.mode()) && commands.run(command)));
  }

  private static String id(TextCommand command) {
    return command.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  private void bindEmacs() {
    after(Keymap.EMACS, "C-c C-c", TextCommand.ALIGN_OR_CHECK);
    after(Keymap.EMACS, "C-c C-x C-b", TextCommand.TOGGLE_CHECKBOX);
    after(Keymap.EMACS, "C-c *", TextCommand.TOGGLE_HEADING);
    after(Keymap.EMACS, "C-c -", TextCommand.RULE_OR_BULLET);
    after(Keymap.EMACS, "C-c RET", TextCommand.INSERT_RULE_AND_MOVE);
    after("C-c C-t", "cycle-state", commands::cycleState);
    after("C-c .", "insert-timestamp", () -> commands.insertTimestamp(true));
    after("C-c !", "insert-inactive-timestamp", () -> commands.insertTimestamp(false));
    after("C-c C-x d", "insert-drawer", commands::insertDrawer);
    after("C-c C-o", "follow-link", commands::followLink);
    after("C-c C-l", "insert-link", commands::insertLink);
    after("C-c C-x C-v", "toggle-images", commands::toggleImages);
  }

  private void bindVim() {
    after(Keymap.VIM, "< <", TextCommand.SHIFT_LEFT);
    after(Keymap.VIM, "> >", TextCommand.SHIFT_RIGHT);
    layer.bind(Keymap.VIM, "g x", bound("follow-link", commands::followLink));
  }

  private void after(Keymap keymap, String keys, TextCommand command) {
    layer.bind(keymap, keys, bound(id(command), () -> commands.runHere(command)));
  }

  private void after(String keys, String id, Runnable command) {
    layer.bind(Keymap.EMACS, keys, bound(id, command));
  }

  private static Bound bound(String id, Runnable command) {
    return new Bound(
        id,
        () -> {
          command.run();
          return true;
        });
  }
}
