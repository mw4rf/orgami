package orgami.app.platform;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import javafx.scene.input.KeyCode;

/**
 * The numbers that macOS has for keys and modifiers (HIToolbox, {@code Events.h}). A key that
 * writes something has the number of its place on the keyboard, so its character is looked for in
 * the current layout; the other keys have the same number everywhere.
 */
final class MacKeys {
  /** The keys that write something have the numbers below this one. */
  static final int WRITING_KEYS = 51;

  private static final int COMMAND = 1 << 8;
  private static final int SHIFT = 1 << 9;
  private static final int OPTION = 1 << 11;
  private static final int CONTROL = 1 << 12;

  private static final Map<KeyCode, Integer> FIXED =
      Map.ofEntries(
          Map.entry(KeyCode.ENTER, 0x24),
          Map.entry(KeyCode.TAB, 0x30),
          Map.entry(KeyCode.SPACE, 0x31),
          Map.entry(KeyCode.BACK_SPACE, 0x33),
          Map.entry(KeyCode.ESCAPE, 0x35),
          Map.entry(KeyCode.DELETE, 0x75),
          Map.entry(KeyCode.HOME, 0x73),
          Map.entry(KeyCode.END, 0x77),
          Map.entry(KeyCode.PAGE_UP, 0x74),
          Map.entry(KeyCode.PAGE_DOWN, 0x79),
          Map.entry(KeyCode.LEFT, 0x7B),
          Map.entry(KeyCode.RIGHT, 0x7C),
          Map.entry(KeyCode.DOWN, 0x7D),
          Map.entry(KeyCode.UP, 0x7E),
          Map.entry(KeyCode.F1, 0x7A),
          Map.entry(KeyCode.F2, 0x78),
          Map.entry(KeyCode.F3, 0x63),
          Map.entry(KeyCode.F4, 0x76),
          Map.entry(KeyCode.F5, 0x60),
          Map.entry(KeyCode.F6, 0x61),
          Map.entry(KeyCode.F7, 0x62),
          Map.entry(KeyCode.F8, 0x64),
          Map.entry(KeyCode.F9, 0x65),
          Map.entry(KeyCode.F10, 0x6D),
          Map.entry(KeyCode.F11, 0x67),
          Map.entry(KeyCode.F12, 0x6F),
          Map.entry(KeyCode.F13, 0x69),
          Map.entry(KeyCode.F14, 0x6B),
          Map.entry(KeyCode.F15, 0x71),
          Map.entry(KeyCode.F16, 0x6A),
          Map.entry(KeyCode.F17, 0x40),
          Map.entry(KeyCode.F18, 0x4F),
          Map.entry(KeyCode.F19, 0x50),
          Map.entry(KeyCode.F20, 0x5A));

  private MacKeys() {}

  static int modifiers(GlobalShortcut shortcut) {
    return (shortcut.command() ? COMMAND : 0)
        | (shortcut.shift() ? SHIFT : 0)
        | (shortcut.option() ? OPTION : 0)
        | (shortcut.control() ? CONTROL : 0);
  }

  /** Returns the number of a key that has the same one in every layout. */
  static OptionalInt fixed(KeyCode key) {
    Integer number = FIXED.get(key);
    return number == null ? OptionalInt.empty() : OptionalInt.of(number);
  }

  /**
   * Returns the number of the key that writes a character, alone or else with Shift: the digits of
   * a French keyboard need it. Nothing if no key of the layout has it.
   *
   * @param plain what each key writes, by its number
   * @param shifted the same with Shift
   */
  static OptionalInt written(KeyCode key, List<String> plain, List<String> shifted) {
    String character = key.getChar().toLowerCase(Locale.ROOT);
    int number = plain.indexOf(character);
    if (number < 0) {
      number = shifted.indexOf(character);
    }
    return number < 0 ? OptionalInt.empty() : OptionalInt.of(number);
  }
}
