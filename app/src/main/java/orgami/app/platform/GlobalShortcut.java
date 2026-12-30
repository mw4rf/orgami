package orgami.app.platform;

import java.util.Optional;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyCombination.ModifierValue;

/** A key with its modifiers, for a shortcut that works in every application. */
public record GlobalShortcut(
    KeyCode key, boolean command, boolean control, boolean option, boolean shift) {

  /**
   * Returns the shortcut for a combination. There is none without Command or Control, unless the
   * key is a function key: the others write a character, which could not be typed any more
   * anywhere.
   */
  public static Optional<GlobalShortcut> of(KeyCombination keys) {
    if (!(keys instanceof KeyCodeCombination combination)) {
      return Optional.empty();
    }
    GlobalShortcut shortcut =
        new GlobalShortcut(
            combination.getCode(),
            isDown(combination.getShortcut()) || isDown(combination.getMeta()),
            isDown(combination.getControl()),
            isDown(combination.getAlt()),
            isDown(combination.getShift()));
    return Optional.of(shortcut)
        .filter(some -> some.command || some.control || some.key.isFunctionKey());
  }

  private static boolean isDown(ModifierValue value) {
    return value == ModifierValue.DOWN;
  }
}
