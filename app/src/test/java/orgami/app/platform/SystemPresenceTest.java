package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.Shortcuts;
import orgami.app.platform.SystemPresence.Line;

/** What the presence says without the system: nothing native is called here. */
class SystemPresenceTest {
  /** What the keys write by their number, from 0; a space where the test does not care. */
  private static final List<String> US = keys("asdfhgzxcv bqweryt123465=97-80]ou[ip lj'k;\\,/nm.");

  private static final List<String> FRENCH =
      keys("qsdfhgwxcv<bazeryt&é\"'§(-çè)!à$ou^ip ljùkm`;:n,=");
  private static final List<String> FRENCH_SHIFT =
      keys("QSDFHGWXCV>BAZERYT123465_97°80*OU¨IP LJ%KM£./N?+");

  private static List<String> keys(String text) {
    return Arrays.asList(text.split(""));
  }

  @ParameterizedTest
  @CsvSource({
    "Mac OS X, aarch64, , true",
    "Mac OS X, aarch64, HEADLESS, false",
    "Mac OS X, aarch64, headless, false",
    "Mac OS X, x86_64, , false",
    "Linux, aarch64, , false",
    "Windows 11, amd64, , false",
    ", , , false",
  })
  void onlyAMacWithAScreenHasOne(String name, String architecture, String glass, boolean has) {
    Map<String, String> properties = new HashMap<>();
    properties.put("os.name", name);
    properties.put("os.arch", architecture);
    properties.put("glass.platform", glass);

    assertEquals(has, SystemPresence.isSupported(properties::get));
  }

  @Test
  void theTestsHaveNone() {
    assertEquals(Optional.empty(), SystemPresence.current());
  }

  @Test
  void aLineDoesNotTellItsText() {
    assertFalse(new Line("secret", Optional.empty()).toString().contains("secret"));
  }

  @ParameterizedTest
  @CsvSource({
    "Ctrl-Alt-Cmd-N, N, 6400",
    "Cmd-Shift-N, N, 768",
    "Ctrl-Space, SPACE, 4096",
    "F6, F6, 0",
    "Shift-F6, F6, 512",
  })
  void aShortcutHasTheMaskOfItsModifiers(String text, KeyCode key, int mask) {
    GlobalShortcut shortcut = Shortcuts.parse(text).flatMap(GlobalShortcut::of).orElseThrow();

    assertEquals(key, shortcut.key());
    // Cmd is Control where there is no such key.
    boolean mac = System.getProperty("os.name").startsWith("Mac");
    if (mac || !text.contains("Cmd")) {
      assertEquals(mask, MacKeys.modifiers(shortcut));
    }
  }

  /** Else the letter could not be typed any more, in any application. */
  @ParameterizedTest
  @CsvSource({"Shift-N", "Alt-N", "Alt-Shift-N", "Alt-Space"})
  void aKeyThatWritesNeedsCommandOrControl(String text) {
    assertEquals(Optional.empty(), Shortcuts.parse(text).flatMap(GlobalShortcut::of));
  }

  @ParameterizedTest
  @CsvSource({
    "N, 45, 45",
    "A, 0, 12",
    "Q, 12, 0",
    "W, 13, 6",
    "M, 46, 41",
    "DIGIT5, 23, 23",
    "PERIOD, 47, 43",
    "BACK_SLASH, 42, -1"
  })
  void aLetterIsLookedForInTheLayout(KeyCode key, int us, int french) {
    assertEquals(number(us), MacKeys.written(key, US, US));
    assertEquals(number(french), MacKeys.written(key, FRENCH, FRENCH_SHIFT));
  }

  private static OptionalInt number(int value) {
    return value < 0 ? OptionalInt.empty() : OptionalInt.of(value);
  }

  @ParameterizedTest
  @CsvSource({"F1, 122", "F12, 111", "ENTER, 36", "UP, 126", "DELETE, 117", "N, -1"})
  void theOtherKeysHaveOneNumber(KeyCode key, int number) {
    assertEquals(number(number), MacKeys.fixed(key));
  }
}
