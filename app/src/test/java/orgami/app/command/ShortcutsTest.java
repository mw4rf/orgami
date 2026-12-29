package orgami.app.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.testing.HeadlessFx;

@ExtendWith(HeadlessFx.class)
class ShortcutsTest {
  private static KeyEvent press(KeyCode code, boolean shift, boolean command, boolean alt) {
    boolean mac =
        new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, true)
            .isShortcutDown();
    return new KeyEvent(
        KeyEvent.KEY_PRESSED, "", "", code, shift, command && !mac, alt, command && mac);
  }

  private static Optional<String> text(KeyCode code, boolean shift, boolean command, boolean alt) {
    return HeadlessFx.call(() -> Shortcuts.of(press(code, shift, command, alt)));
  }

  @Test
  void theKeysPressedAreWrittenAsTheDefaultsAre() {
    assertEquals(Optional.of("Cmd-N"), text(KeyCode.N, false, true, false));
    assertEquals(Optional.of("Cmd-Shift-Z"), text(KeyCode.Z, true, true, false));
    assertEquals(Optional.of("Cmd-Alt-Left"), text(KeyCode.LEFT, false, true, true));
    assertEquals(Optional.of("Cmd-Enter"), text(KeyCode.ENTER, false, true, false));
    assertEquals(Optional.of("Cmd-,"), text(KeyCode.COMMA, false, true, false));
    assertEquals(Optional.of("Cmd-1"), text(KeyCode.DIGIT1, false, true, false));
    assertEquals(Optional.of("F5"), text(KeyCode.F5, false, false, false));
  }

  @Test
  void aKeyWithoutModifierAndAModifierAloneAreNoShortcut() {
    assertEquals(Optional.empty(), text(KeyCode.N, false, false, false));
    assertEquals(Optional.empty(), text(KeyCode.COMMAND, false, true, false));
    assertEquals(Optional.empty(), text(KeyCode.UNDEFINED, false, true, false));
  }

  /** Whatever is written designates the keys that were pressed. */
  @Test
  void whatIsWrittenIsReadAsTheSameKeys() {
    int written = 0;
    for (KeyCode code : KeyCode.values()) {
      Optional<String> text = text(code, true, true, true);
      if (text.isPresent()) {
        KeyCombination keys = Shortcuts.parse(text.get()).orElseThrow();
        assertEquals(true, HeadlessFx.call(() -> keys.match(press(code, true, true, true))));
        written++;
      }
    }
    assertEquals(true, written > 60, "only " + written);
  }
}
