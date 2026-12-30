package orgami.app.editor.keys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.platform.OperatingSystem;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.EditorPreferences.Keymap;

/**
 * The keys on Windows and on Linux, on any host. {@code <D-…>} is the key of the shortcuts: here it
 * stands for Control, which there is the same key.
 */
@ExtendWith(HeadlessFx.class)
class KeysElsewhereTest {
  private static final KeyStroke N = KeyStroke.of(KeyCode.N, Modifier.SHORTCUT);
  private static final KeyStroke F = KeyStroke.of(KeyCode.F, Modifier.SHORTCUT);

  private static KeysDriver driver(Keymap keymap) {
    return new KeysDriver(keymap, OperatingSystem.LINUX);
  }

  private static void check(KeysDriver driver, String before, String keys, String after) {
    driver.start(before);
    driver.keys(keys);
    assertEquals(after, driver.state(), keys);
  }

  /** The shortcuts that the window gets. */
  private static List<KeyStroke> shortcutsLeft(KeysDriver driver) {
    return driver.left.stream()
        .filter(stroke -> stroke.modifiers().contains(Modifier.SHORTCUT))
        .toList();
  }

  /** On a Mac the table of the system has them; Emacs has them wherever it runs. */
  @Test
  void altAndAnArrowGoByWordsInEmacs() {
    KeysDriver driver = driver(Keymap.EMACS);
    check(driver, "|one two", "<M-Right>", "one| two");
    check(driver, "one two|", "<M-Left>", "one |two");
    check(driver, "|one two", "<M-S-Right>", "«one| two");
    check(driver, "one two|", "<M-S-Left>", "one |two«");
  }

  /** The start of a command of several keys, or a search, would end what is composed. */
  @Test
  void theKeysOfAProfileWaitUntilNothingIsComposed() {
    KeysDriver driver = driver(Keymap.EMACS);
    for (String key : List.of("<D-x>", "<D-s>", "<D-f>")) {
      driver.start("one| two");
      driver.compose("に");
      driver.keys(key);
      assertTrue(HeadlessFx.call(driver.editor::isComposing), key);
      assertEquals("", driver.shown(), key);
      driver.keys("<ime:日>");
      assertEquals("one日| two", driver.state(), key);
    }
    // What the profile leaves is a shortcut of the window, as with Command on a Mac.
    driver = driver(Keymap.MACOS);
    driver.start("one| two");
    driver.compose("に");
    driver.keys("<D-n>");
    assertEquals(List.of(N), shortcutsLeft(driver));
  }

  @Test
  void theStandardKeysAreThoseOfATextField() {
    KeysDriver driver = driver(Keymap.MACOS);
    check(driver, "|one two", "<D-Right>", "one| two");
    check(driver, "one two|", "<D-Left>", "one |two");
    check(driver, "one two|", "<D-S-Left>", "one |two«");
    check(driver, "a\nb|\nc", "<D-Home>", "|a\nb\nc");
    check(driver, "a\nb|\nc", "<D-End>", "a\nb\nc|");
    check(driver, "one two|", "<D-BS>", "one |");
    check(driver, "|one", "<D-a>", "«one|");
    check(driver, "«one|", "<D-c><End><D-v>", "oneone|");
    check(driver, "|", "a<D-z><D-y>", "a|");
    // Those that a Mac has from Emacs are the shortcuts of the window here.
    driver.start("a|\nb");
    driver.keys("<D-n><D-f>");
    assertEquals("a|\nb", driver.state());
    assertEquals(List.of(N, F), driver.left);
  }

  @Test
  void theKeysOfEmacsGoBeforeTheWindowInTheText() {
    KeysDriver driver = driver(Keymap.EMACS);
    check(driver, "a|\nb", "<D-n>", "a\nb|");
    check(driver, "ab|", "<D-a>", "|ab");
    check(driver, "|one two", "<D-k>", "|");
    check(driver, "|one two", "<D-Space><M-f><D-w><End><D-y>", " twoone|");
    check(driver, "|a b", "<D-s>b", "a «b|");
    assertEquals(List.of(), shortcutsLeft(driver));
    // Of two strokes, the second is no shortcut of the window either.
    check(driver, "|one«", "<D-x><D-x>", "«one|");
    assertEquals(List.of(), shortcutsLeft(driver));
    // What Emacs does not have is the window's.
    driver.start("|a");
    driver.keys("<D-S-n>");
    assertEquals(List.of(KeyStroke.of(KeyCode.N, Modifier.SHORTCUT, Modifier.SHIFT)), driver.left);
  }

  @Test
  void vimHasItsFewKeysAndTheWindowTheOthers() {
    KeysDriver driver = driver(Keymap.VIM);
    check(driver, "|ab", "xu<D-r>", "|b");
    assertEquals(List.of(), shortcutsLeft(driver));
    driver.start("|ab");
    driver.keys("i<D-[>");
    assertEquals(KeyMode.NORMAL, HeadlessFx.call(driver.layer::mode));
    driver.keys("<D-f>");
    assertEquals(List.of(F), shortcutsLeft(driver));
  }

  /** AltGr is Control with Alt: it writes in a search instead of ending it. */
  @Test
  void aCharacterOfAltGrIsWritten() {
    for (Keymap keymap : List.of(Keymap.EMACS, Keymap.VIM)) {
      KeysDriver driver = driver(keymap);
      driver.start("|a me@x");
      driver.keys(keymap == Keymap.EMACS ? "<D-s>" : "/");
      altGr(driver, "@");
      if (keymap == Keymap.VIM) {
        driver.keys("<CR>");
      }
      assertEquals(4, HeadlessFx.call(() -> driver.editor.selection().start().column()));
    }
  }

  private static void altGr(KeysDriver driver, String character) {
    HeadlessFx.run(() -> {
      for (var type : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_TYPED)) {
        boolean typed = type == KeyEvent.KEY_TYPED;
        boolean mac = KeysDriver.isMac();
        driver.editor.fireEvent(
            new KeyEvent(
                type,
                typed ? character : "",
                "",
                typed ? KeyCode.UNDEFINED : KeyCode.DIGIT0,
                false,
                // Told as the key of the shortcuts when pressed, as on those systems.
                typed || !mac,
                true,
                !typed && mac));
      }
    });
  }
}
