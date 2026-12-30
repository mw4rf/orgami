package orgami.app.editor.keys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.EditorPreferences.Keymap;

/** The key layer on an editor of Org text: Tab folds, whatever the profile and the mode. */
@ExtendWith(HeadlessFx.class)
class OrgKeysTest {
  private static final String TEXT = "* a\nx\n** b\ny\n* c\nz\n";

  private static KeysDriver driver;

  @BeforeAll
  static void open() {
    driver = KeysDriver.org(Keymap.MACOS);
  }

  /** The class stays until the end of the run, and its window with it. */
  @AfterAll
  static void forget() {
    driver = null;
  }

  @BeforeEach
  void onMacOnly() {
    Assumptions.assumeTrue(KeysDriver.isMac());
  }

  private static void start(Keymap keymap, String text) {
    driver.start(text);
    driver.run(() -> driver.layer.use(keymap));
  }

  private static List<Integer> folded() {
    return HeadlessFx.call(() -> driver.editor.document().foldHeaders());
  }

  @ParameterizedTest
  @CsvSource({
    "MACOS, '', TEXT",
    "EMACS, '', TEXT",
    "VIM, '', NORMAL",
    "VIM, 2d, NORMAL",
    "VIM, i, INSERT",
    "VIM, v, VISUAL",
    "VIM, V, VISUAL_LINE",
  })
  void tabCyclesAHeadline(Keymap keymap, String keys, KeyMode mode) {
    for (boolean editable : List.of(true, false)) {
      if (!editable && mode == KeyMode.INSERT) {
        continue;
      }
      start(keymap, "|" + TEXT);
      driver.run(() -> driver.editor.editableProperty().set(editable));
      driver.keys(keys);
      driver.run(driver.left::clear);
      driver.keys("<Tab>");
      assertEquals(List.of(0), folded());
      driver.keys("<Tab>");
      assertEquals(List.of(2), folded(), "the children stay folded");
      driver.keys("<Tab>");
      assertEquals(List.of(), folded());
      assertEquals(TEXT, driver.text());
      assertEquals(mode, HeadlessFx.call(driver.layer::mode));
      assertEquals("", HeadlessFx.call(driver.layer::pending));
      assertTrue(HeadlessFx.call(() -> List.copyOf(driver.left)).isEmpty());
    }
  }

  /** The profile's own: a tab where text is typed, the key of the window in Vim's commands. */
  @ParameterizedTest
  @CsvSource({
    "MACOS, '', true",
    "EMACS, '', true",
    "VIM, i, true",
    "VIM, '', false",
    "VIM, v, false",
  })
  void tabElsewhereIsTheProfiles(Keymap keymap, String keys, boolean writes) {
    start(keymap, "* a\n|x\n");
    driver.keys(keys);
    driver.run(driver.left::clear);
    driver.keys("<Tab>");
    assertEquals(writes ? "* a\n\tx\n" : "* a\nx\n", driver.text());
    assertEquals(writes, HeadlessFx.call(() -> List.copyOf(driver.left)).isEmpty());
  }

  @ParameterizedTest
  @EnumSource(Keymap.class)
  void anotherProfileAndAnotherTextKeepTheFolding(Keymap keymap) {
    for (Keymap before : Keymap.values()) {
      start(before, "|" + TEXT);
      driver.run(() -> {
        driver.layer.use(keymap);
        driver.editor.load("* new\nbody\n:NOTES:\nn\n:END:\n");
        driver.layer.reset();
      });
      assertEquals(List.of(2), folded(), "the drawer, by the load");
      driver.keys("<Tab>");
      assertEquals(List.of(0, 2), folded());
    }
  }

  /** The anchor was in what is now hidden: the lines still selected are whole lines. */
  @Test
  void aFoldOverSelectedLinesLeavesTheLineMode() {
    start(Keymap.VIM, "* a\nx\n|y\n* c\n");
    driver.keys("Vkk<Tab>");
    assertEquals("|* a«\nx\ny\n* c\n", driver.state());
    assertEquals(KeyMode.VISUAL_LINE, HeadlessFx.call(driver.layer::mode));
    driver.keys("d");
    assertEquals("|* c\n", driver.state());
  }
}
