package orgami.app.editor.keys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.EditorPreferences.Keymap;

/**
 * A character typed with Command, or with Control alone, is neither a command nor text; with
 * Control and Alt, which some keyboards write characters with, it is. In each row the character
 * alone does something.
 */
@ExtendWith(HeadlessFx.class)
class TypedWithModifiersTest {
  private static final Map<Keymap, KeysDriver> DRIVERS = new EnumMap<>(Keymap.class);

  private record State(String text, KeyMode mode, String pending, String shown) {
    static State of(KeysDriver driver) {
      return new State(
          driver.state(),
          HeadlessFx.call(driver.layer::mode),
          HeadlessFx.call(driver.layer::pending),
          driver.shown());
    }
  }

  @BeforeAll
  static void open() {
    for (Keymap keymap : List.of(Keymap.EMACS, Keymap.VIM)) {
      DRIVERS.put(keymap, new KeysDriver(keymap));
    }
  }

  /** The class stays until the end of the run, and its window with it. */
  @AfterAll
  static void forget() {
    DRIVERS.clear();
  }

  @BeforeEach
  void onMacOnly() {
    Assumptions.assumeTrue(KeysDriver.isMac());
  }

  private static KeysDriver start(Keymap keymap, String keys) {
    KeysDriver driver = DRIVERS.get(keymap);
    driver.start("|one two on\nthree\n");
    driver.keys(keys);
    driver.run(() -> {
      driver.left.clear();
      driver.leftTyped.clear();
    });
    return driver;
  }

  private static List<String> leftTyped(KeysDriver driver) {
    return HeadlessFx.call(() -> List.copyOf(driver.leftTyped));
  }

  @ParameterizedTest
  @CsvSource({
    "VIM, '', i",
    "VIM, '', 3",
    "VIM, v, d",
    "VIM, V, j",
    "VIM, d, w",
    "VIM, 2, l",
    "VIM, 2, 3",
    "VIM, 2d, w",
    "VIM, f, t",
    "VIM, /o, n",
    "VIM, ?o, n",
    "VIM, :, w",
    "EMACS, <C-s>o, j",
    "EMACS, <C-r>o, j",
  })
  void aCharacterWithAModifier(Keymap keymap, String keys, String character) {
    for (Modifier modifier : List.of(Modifier.SHORTCUT, Modifier.CONTROL)) {
      Set<Modifier> held = Set.of(modifier);

      // The character by itself, in the state that waits for one.
      KeysDriver driver = start(keymap, keys);
      State before = State.of(driver);
      driver.fire(KeyEvent.KEY_TYPED, character, held);
      assertEquals(before, State.of(driver), "typed with " + modifier);
      assertEquals(List.of(character), leftTyped(driver), "typed with " + modifier);

      // The whole key: its press may end what waits, but then the character does nothing more.
      driver = start(keymap, keys);
      driver.fire(KeyEvent.KEY_PRESSED, character, held);
      State pressed = State.of(driver);
      if (modifier == Modifier.CONTROL && keymap == Keymap.VIM) {
        assertEquals(before, pressed, "a key that Vim does not bind");
      } else {
        assertEquals("", pressed.pending());
        assertEquals("", pressed.shown());
        assertEquals(before.mode(), pressed.mode());
      }
      driver.fire(KeyEvent.KEY_TYPED, character, held);
      driver.fire(KeyEvent.KEY_RELEASED, character, held);
      assertEquals(pressed, State.of(driver), "key with " + modifier);
      assertEquals("one two on\nthree\n", driver.text());
      assertEquals(List.of(character), leftTyped(driver), "key with " + modifier);
      assertEquals(1, HeadlessFx.call(driver.left::size), "the key is the window's too");
    }

    KeysDriver driver = start(keymap, keys);
    State before = State.of(driver);
    driver.keys(character);
    State alone = State.of(driver);
    assertNotEquals(before, alone);
    driver = start(keymap, keys);
    Set<Modifier> both = Set.of(Modifier.CONTROL, Modifier.ALT);
    driver.fire(KeyEvent.KEY_PRESSED, character, both);
    driver.fire(KeyEvent.KEY_TYPED, character, both);
    driver.fire(KeyEvent.KEY_RELEASED, character, both);
    assertEquals(alone, State.of(driver), "with Control and Alt");
    assertEquals(List.of(), leftTyped(driver));
  }
}
