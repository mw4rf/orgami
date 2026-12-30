package orgami.app.editor.keys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.editor.keys.Row.of;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyTable;
import orgami.app.platform.OperatingSystem;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.EditorPreferences.Keymap;

/** What the macOS profile does (plan/UI.md section 8), one row for each case. */
@ExtendWith(HeadlessFx.class)
class MacTableTest {
  private static KeysDriver driver;

  @BeforeAll
  static void open() {
    driver = new KeysDriver(Keymap.MACOS);
  }

  /** The class stays until the end of the run, and its window with it. */
  @AfterAll
  static void forget() {
    driver = null;
  }

  static Stream<Row> motions() {
    return Row.table(
        of("a|b", "<Right>", "ab|"),
        of("a|b", "<Left>", "|ab"),
        of("a|b\ncd", "<Down>", "ab\nc|d"),
        of("ab\nc|d", "<Up>", "a|b\ncd"),
        of("|one two", "<M-Right>", "one| two"),
        of("one two|", "<M-Left>", "one |two"),
        of("one t|wo", "<D-Left>", "|one two"),
        of("one t|wo", "<D-Right>", "one two|"),
        of("a\nb|\nc", "<D-Up>", "|a\nb\nc"),
        of("a\nb|\nc", "<D-Down>", "a\nb\nc|"),
        of("ab\nc|d\ne", "<M-Up>", "ab\n|cd\ne"),
        of("ab\nc|d\ne", "<M-Down>", "ab\ncd|\ne"),
        of("a|b", "<Home>", "|ab"),
        of("a|b", "<End>", "ab|"),
        of("a|b", "<C-f>", "ab|"),
        of("a|b", "<C-b>", "|ab"),
        of("a|b\ncd", "<C-n>", "ab\nc|d"),
        of("ab\nc|d", "<C-p>", "a|b\ncd"),
        of("a|bc", "<C-a>", "|abc"),
        of("a|bc", "<C-e>", "abc|"),
        of("|a\nb", "<C-v>", "a\nb|"),
        of("a|bc", "<S-Right>", "a«b|c"),
        of("|one two", "<S-M-Right>", "«one| two"),
        of("a|b\nc", "<D-a>", "«ab\nc|"));
  }

  static Stream<Row> changes() {
    return Row.table(
        of("a|b", "x", "ax|b"),
        of("a«b|c", "x", "ax|c"),
        of("a|b", "<CR>", "a\n|b"),
        of("a|b", "<BS>", "|b"),
        of("a|b", "<C-h>", "|b"),
        of("a|b", "<Del>", "a|"),
        of("a|b", "<C-d>", "a|"),
        of("one two|", "<M-BS>", "one |"),
        of("|one two", "<M-Del>", "| two"),
        of("one t|wo", "<D-BS>", "|wo"),
        of("o|ne\ntwo", "<C-k>", "o|\ntwo"),
        of("one|\ntwo", "<C-k>", "one|two"),
        of("|one\ntwo", "<C-k><C-k><C-e><C-y>", "twoone\n|"),
        of("a|bc", "<C-t>", "ba|c"),
        of("a|b", "<C-o>", "a|\nb"),
        of("a«b|c", "<D-c><D-v><D-v>", "abb|c"),
        of("a«b|c", "<D-x>", "a|c"),
        of("a|b", "x<D-z>", "a|b"),
        of("a|b", "x<D-z><S-D-z>", "ax|b"),
        of("a|b", "<ime:é>", "aé|b"),
        of("a|b", "<M-k>", "aƒ|b"));
  }

  @ParameterizedTest
  @MethodSource({"motions", "changes"})
  void does(Row row) {
    Assumptions.assumeTrue(KeysDriver.isMac());
    driver.start(row.before());
    driver.keys(row.keys());
    assertEquals(row.after(), driver.state());
  }

  @ParameterizedTest
  @MethodSource("changes")
  void nothingChangesInAReadOnlyEditor(Row row) {
    driver.start(row.before());
    driver.run(() -> driver.editor.editableProperty().set(false));
    driver.keys(row.keys());
    assertEquals(row.before().replace("|", "").replace("«", ""), driver.text());
  }

  /** The text that Control-K takes is not that of the clipboard, as in other macOS texts. */
  @Test
  void theClipboardIsLeftAlone() {
    Assumptions.assumeTrue(KeysDriver.isMac());
    driver.start("one |two");
    driver.copyElsewhere("kept");
    driver.keys("<C-k><C-y>");
    assertEquals("one two|", driver.state());
    assertEquals("kept", driver.clipboard());
  }

  /** The profile only adds to the table of the control. */
  @Test
  void addsTheseKeys() {
    KeysDriver mac = new KeysDriver(Keymap.MACOS, OperatingSystem.MACOS);
    mac.start("");
    Set<KeyStroke> added = new HashSet<>(mac.editor.keys().actions().keySet());
    assertTrue(added.containsAll(KeyTable.macos().actions().keySet()));
    added.removeAll(KeyTable.macos().actions().keySet());
    assertEquals(6, added.size());
  }
}
