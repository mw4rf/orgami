package orgami.app.editor.keys;

import static org.junit.jupiter.api.Assertions.assertEquals;

import javafx.scene.Node;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.EditorPreferences.Keymap;
import orgami.engine.preferences.PreferencesReader;

/** What the keys of {@code [editor]} change in the key maps. */
@ExtendWith(HeadlessFx.class)
class KeyPreferencesTest {
  private static KeysDriver driver(Keymap keymap, String settings) {
    KeysDriver driver = new KeysDriver(keymap);
    follow(driver, settings);
    return driver;
  }

  private static void follow(KeysDriver driver, String settings) {
    var read =
        new PreferencesReader()
            .read("[editor]\nkeymap = \"" + driver.layer.keymap().word() + "\"\n" + settings);
    assertEquals(0, read.problems().size());
    driver.run(() -> driver.layer.follow(read.preferences().editor()));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = ';',
      value = {
        "EMACS; smart; <C-s>foo; |a Foo foo; a «Foo| foo",
        "EMACS; smart; <C-s>Foo; |a foo Foo; a foo «Foo|",
        "EMACS; ignore; <C-s>Foo; |a foo Foo; a «foo| Foo",
        "EMACS; exact; <C-s>foo; |a Foo foo; a Foo «foo|",
        "EMACS; exact; <C-r>foo; a foo Foo|; a |foo« Foo",
        "VIM; smart; /foo<CR>; |a Foo foo; a |Foo foo",
        "VIM; ignore; /Foo<CR>; |a foo Foo; a |foo Foo",
        "VIM; exact; /foo<CR>; |a Foo foo; a Foo |foo",
        "VIM; exact; ?foo<CR>; a foo Foo |x; a |foo Foo x",
      })
  void thePreferencesSayWhetherTheLetterCaseCounts(
      Keymap keymap, String word, String keys, String before, String after) {
    KeysDriver driver = driver(keymap, "search_case = \"" + word + "\"");
    driver.start(before);
    driver.keys(keys);
    assertEquals(after, driver.state());
  }

  @ParameterizedTest
  @CsvSource({"EMACS, <C-k>, <C-y>", "VIM, d$, p"})
  void whatIsCutStaysOffTheClipboardIfThePreferencesSaySo(Keymap keymap, String cut, String paste) {
    KeysDriver driver = driver(keymap, "kills_to_clipboard = false");
    driver.start("|words");
    driver.copyElsewhere("other");
    driver.keys(cut);
    assertEquals("other", driver.clipboard());
    driver.keys(paste);
    assertEquals("words", driver.text());

    // Again with it: what is there is no newer than what was cut last.
    follow(driver, "");
    driver.keys(paste);
    assertEquals("wordswords", driver.text());
    driver.start("|more");
    driver.keys(cut);
    assertEquals("more", driver.clipboard());
    driver.copyElsewhere("other");
    driver.keys(paste);
    assertEquals("other", driver.text());
  }

  private static boolean isBlock(KeysDriver driver) {
    return HeadlessFx.call(() -> {
      Node caret = driver.editor.lookup(".caret");
      return caret.getPseudoClassStates().stream()
          .anyMatch(state -> "block".equals(state.getPseudoClassName()));
    });
  }

  @ParameterizedTest
  @CsvSource({"MACOS", "EMACS"})
  void theCaretIsABlockIfThePreferencesSaySo(Keymap keymap) {
    KeysDriver driver = driver(keymap, "");
    driver.start("te|xt");
    driver.show();
    HeadlessFx.awaitLayout(driver.scene);
    assertEquals(false, isBlock(driver));
    follow(driver, "caret = \"block\"");
    HeadlessFx.awaitLayout(driver.scene);
    assertEquals(true, isBlock(driver));
    follow(driver, "caret = \"bar\"");
    HeadlessFx.awaitLayout(driver.scene);
    assertEquals(false, isBlock(driver));
  }

  @Test
  void theModesOfVimKeepTheirCarets() {
    KeysDriver driver = driver(Keymap.VIM, "caret = \"block\"");
    driver.show();
    driver.keys("i");
    HeadlessFx.awaitLayout(driver.scene);
    assertEquals(false, isBlock(driver));
    follow(driver, "caret = \"bar\"");
    driver.keys("<Esc>");
    HeadlessFx.awaitLayout(driver.scene);
    assertEquals(true, isBlock(driver));
    // Without its modes the caret is that of the preferences.
    follow(driver, "caret = \"block\"\n");
    driver.run(() -> driver.layer.use(Keymap.MACOS));
    HeadlessFx.awaitLayout(driver.scene);
    assertEquals(true, isBlock(driver));
  }
}
