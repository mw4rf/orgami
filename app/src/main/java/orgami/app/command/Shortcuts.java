package orgami.app.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyCombination.Modifier;
import javafx.scene.input.KeyEvent;
import orgami.app.platform.OperatingSystem;

/**
 * Reads the shortcuts of the preferences: modifiers and one key, joined by hyphens, such as {@code
 * Cmd-Shift-S} or {@code Cmd-,}; a function key needs no modifier. {@code Cmd} is Control on
 * systems without that key, where both names mean the same.
 *
 * <p>The result is always made of a key code: JavaFX 27 fails on combinations made of a character
 * on the headless platform (plan/TESTING.md §8).
 */
public final class Shortcuts {
  private static final Map<String, KeyCode> KEYS =
      Map.ofEntries(
          Map.entry(",", KeyCode.COMMA),
          Map.entry(".", KeyCode.PERIOD),
          Map.entry("/", KeyCode.SLASH),
          Map.entry(";", KeyCode.SEMICOLON),
          Map.entry("=", KeyCode.EQUALS),
          Map.entry("-", KeyCode.MINUS),
          Map.entry("[", KeyCode.OPEN_BRACKET),
          Map.entry("]", KeyCode.CLOSE_BRACKET),
          Map.entry("enter", KeyCode.ENTER),
          Map.entry("space", KeyCode.SPACE),
          Map.entry("tab", KeyCode.TAB),
          Map.entry("escape", KeyCode.ESCAPE),
          Map.entry("backspace", KeyCode.BACK_SPACE),
          Map.entry("delete", KeyCode.DELETE),
          Map.entry("left", KeyCode.LEFT),
          Map.entry("right", KeyCode.RIGHT),
          Map.entry("up", KeyCode.UP),
          Map.entry("down", KeyCode.DOWN),
          Map.entry("home", KeyCode.HOME),
          Map.entry("end", KeyCode.END),
          Map.entry("pageup", KeyCode.PAGE_UP),
          Map.entry("pagedown", KeyCode.PAGE_DOWN));

  private Shortcuts() {}

  /** Returns the combination that a text describes here, or nothing if it describes none. */
  public static Optional<KeyCombination> parse(String text) {
    return parse(text, OperatingSystem.current());
  }

  /**
   * Returns the combination that a text describes on a system, or nothing if it describes none:
   * {@code Ctrl-Cmd-F} is none where both are one key.
   */
  static Optional<KeyCombination> parse(String text, OperatingSystem system) {
    // The key itself may be a hyphen: "Cmd--".
    int split = text.lastIndexOf('-', text.length() - 2);
    Optional<KeyCode> key = key(text.substring(split + 1).toLowerCase(Locale.ROOT));
    List<Modifier> modifiers = new ArrayList<>();
    if (split > 0) {
      for (String name : text.substring(0, split).split("-", -1)) {
        Optional<Modifier> modifier = modifier(name.toLowerCase(Locale.ROOT), system);
        if (modifier.isEmpty() || modifiers.contains(modifier.get())) {
          return Optional.empty();
        }
        modifiers.add(modifier.get());
      }
    } else if (split == 0) {
      return Optional.empty();
    }
    // Without a modifier, a key that writes something could not be typed any more.
    if (modifiers.isEmpty() && key.filter(KeyCode::isFunctionKey).isEmpty()) {
      return Optional.empty();
    }
    return key.map(code -> new KeyCodeCombination(code, modifiers.toArray(Modifier[]::new)));
  }

  /**
   * Returns the text for the keys that a user presses, in the form that {@link #parse} reads;
   * nothing if they are no shortcut, for want of a modifier or because the key has no name.
   */
  public static Optional<String> of(KeyEvent event) {
    // Control is the key that Cmd stands for where there is no other.
    boolean controlIsCommand = event.isShortcutDown() && !event.isMetaDown();
    StringBuilder text = new StringBuilder();
    if (event.isControlDown() && !controlIsCommand) {
      text.append("Ctrl-");
    }
    if (event.isShortcutDown()) {
      text.append("Cmd-");
    }
    if (event.isAltDown()) {
      text.append("Alt-");
    }
    if (event.isShiftDown()) {
      text.append("Shift-");
    }
    return name(event.getCode())
        .map(text::append)
        .map(StringBuilder::toString)
        .filter(written -> parse(written).filter(keys -> keys.match(event)).isPresent());
  }

  private static Optional<String> name(KeyCode code) {
    if (code.isKeypadKey()) {
      return Optional.empty();
    }
    if (code.isLetterKey() || code.isDigitKey() || code.isFunctionKey()) {
      return Optional.of(code.getName());
    }
    return KEYS.entrySet().stream()
        .filter(key -> key.getValue() == code)
        .map(key ->
            key.getKey().substring(0, 1).toUpperCase(Locale.ROOT) + key.getKey().substring(1))
        .findFirst();
  }

  private static Optional<Modifier> modifier(String name, OperatingSystem system) {
    return Optional.ofNullable(
        switch (name) {
          case "cmd" -> KeyCombination.SHORTCUT_DOWN;
          case "ctrl" ->
              // One name for one key, so that two commands with it are seen to collide.
              system.hasCommandKey() ? KeyCombination.CONTROL_DOWN : KeyCombination.SHORTCUT_DOWN;
          case "alt", "option" -> KeyCombination.ALT_DOWN;
          case "shift" -> KeyCombination.SHIFT_DOWN;
          default -> null;
        });
  }

  private static Optional<KeyCode> key(String name) {
    if (name.length() == 1 && Character.isLetterOrDigit(name.charAt(0))
        || name.matches("f[0-9]{1,2}")) {
      // Null for a letter that no key has.
      return Optional.ofNullable(KeyCode.getKeyCode(name.toUpperCase(Locale.ROOT)));
    }
    return Optional.ofNullable(KEYS.get(name));
  }
}
