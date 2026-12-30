package orgami.app.editor.keys;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static orgami.app.editor.keys.Row.of;

import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.app.testing.HeadlessFx;
import orgami.engine.preferences.EditorPreferences.Keymap;

/** What the Emacs profile does (plan/UI.md section 8), one row for each case. */
@ExtendWith(HeadlessFx.class)
class EmacsTableTest {
  private static final String PARAGRAPHS = "a\nb\n\n \nc\nd\n\ne\n";

  private static KeysDriver driver;

  @BeforeAll
  static void open() {
    driver = new KeysDriver(Keymap.EMACS);
  }

  /** The class stays until the end of the run, and its window with it. */
  @AfterAll
  static void forget() {
    driver = null;
  }

  static Stream<Row> motions() {
    return Row.table(
        of("a|bc", "<C-f>", "ab|c"),
        of("ab|\nc", "<C-f>", "ab\n|c"),
        of("a|bc", "<C-b>", "|abc"),
        of("a|b\ncd", "<C-n>", "ab\nc|d"),
        of("ab\nc|d", "<C-p>", "a|b\ncd"),
        of("ab\nc|d\ne", "<C-a>", "ab\n|cd\ne"),
        of("ab\nc|d\ne", "<C-e>", "ab\ncd|\ne"),
        of("|one two", "<M-f>", "one| two"),
        of("|one two", "<M-f><M-f>", "one two|"),
        of("one two|", "<M-b>", "one |two"),
        of("|" + PARAGRAPHS, "<M-}>", "a\nb\n|\n \nc\nd\n\ne\n"),
        of("|" + PARAGRAPHS, "<M-}><M-}>", "a\nb\n\n \nc\nd\n|\ne\n"),
        of("|" + PARAGRAPHS, "<C-Down><C-Down><C-Down>", PARAGRAPHS + "|"),
        of("a\nb\n\n \nc\n|d\n\ne\n", "<M-{>", "a\nb\n\n| \nc\nd\n\ne\n"),
        of("a\nb\n\n \nc\n|d\n\ne\n", "<C-Up><C-Up>", "|" + PARAGRAPHS),
        of("a\nb|\nc", "<M-<>", "|a\nb\nc"),
        of("a|\nb\nc", "<M->>", "a\nb\nc|"),
        of("|a\nb\nc", "<C-v>", "a\nb\nc|"),
        of("a\nb\nc|", "<M-v>", "|a\nb\nc"));
  }

  static Stream<Row> changes() {
    return Row.table(
        of("a|bc", "<C-d>", "a|c"),
        of("o|ne\ntwo", "<C-k>", "o|\ntwo"),
        of("one|\ntwo", "<C-k>", "one|two"),
        of("one|", "<C-k>", "one|"),
        of("|one two", "<M-d>", "| two"),
        of("one two|", "<M-BS>", "one |"),
        of("«one| two", "<C-w>", "| two"),
        of("|one two", "<C-Space><M-f><C-w>", "| two"),
        // The other end of the region counts also when it is not shown
        of("|one two", "<C-Space><M-f><C-g><C-w>", "| two"),
        of("a|bcd", "<C-t>", "ba|cd"),
        of("abcd|", "<C-t>", "abdc|"),
        of("|abcd", "<C-t>", "|abcd"),
        of("a\n|b", "<C-t>", "a\n|b"),
        of("one| two three", "<M-t>", "two one| three"),
        of("one t|wo, three", "<M-t>", "one three, two|"),
        of("|one two", "<M-t>", "two one|"),
        of("one two|", "<M-t>", "one two|"),
        of("a|b", "<C-o>", "a|\nb"),
        of("a|b", "x<CR>", "ax\n|b"),
        // Option with a key that is not bound writes its character
        of("a|b", "<M-k>", "aƒ|b"),
        of("a|b", "<alt:{>", "a{|b"));
  }

  static Stream<Row> others() {
    return Row.table(
        // Kill and yank
        of("|one\ntwo", "<C-k><C-y>", "one|\ntwo"),
        of("|one\ntwo\nthree", "<C-k><C-k><C-k><C-e><C-y>", "one\ntwo|\nthree"),
        of("|one two x", "<M-d><M-d><C-e><C-y>", " xone two|"),
        of("x one two|", "<M-BS><M-BS><C-a><C-y>", "one two|x "),
        of("|one two", "<M-d><C-f><C-k><C-y>", " two|"),
        of("|one two", "<M-d><C-f><C-k><C-y><M-y>", " one|"),
        of("|one two", "<M-d><C-f><C-k><C-y><M-y><C-y>", " oneone|"),
        of("|one two", "<M-d><C-f><C-k><C-y><C-f><M-y>", " two|"),
        of("|ab", "<M-y>", "|ab"),
        of("«one| two", "<M-w>", "one| two"),
        of("«one| two", "<M-w><C-e><C-y>", "one twoone|"),
        of("«one| two", "<M-w><M-f><C-Space><M-b><C-y>", "one one|"),
        // Region
        of("a|bcd", "<C-Space><C-f><C-f>", "a«bc|d"),
        of("a|bcd", "<C-Space><Right><Right>", "a«bc|d"),
        of("a|bcd", "<C-Space><C-b>", "|a«bcd"),
        of("a|bcd", "<C-Space><C-f><C-g>", "ab|cd"),
        of("a|bcd", "<C-Space><C-f><Esc>", "ab|cd"),
        of("a|bcd", "<C-Space><C-f><C-g><C-f>", "abc|d"),
        of("a|bcd", "<C-Space><C-f><C-f><C-x><C-x>", "a|bc«d"),
        of("a|bcd", "<C-Space><C-f><C-f><C-x><C-x><C-x><C-x>", "a«bc|d"),
        of("a|bcd", "<C-Space><C-f><C-f><C-g><C-x><C-x>", "a|bc«d"),
        of("a|bcd", "<C-x><C-x>", "a|bcd"),
        of("|a\nb\n\nc", "<C-Space><M-}>", "«a\nb\n|\nc"),
        of("a|b\ncd", "<C-Space><M->>", "a«b\ncd|"),
        of("ab\nc|d", "<M-<><C-x><C-x>", "«ab\nc|d"),
        of("|one two", "<C-Space><M-f>x<C-f>", "x |two"),
        of("|one two", "<M-d><C-y><C-x><C-x>", "|one« two"),
        // The prefix
        of("a|bc", "<C-x><C-f>", "a|bc"),
        of("a|bc", "<C-x>z", "a|bc"),
        of("a|bc", "<C-x><ime:é>z", "az|bc"),
        of("a|bc", "<C-x><C-g>z", "az|bc"),
        of("a|bc", "<C-x><Esc>z", "az|bc"),
        of("a|bc", "z<C-x>u", "a|bc"),
        // Saves, as the test of :w says; the text stays
        of("a|bc", "z<C-x><C-s>", "az|bc"),
        // Undo
        of("|one two", "<M-d><C-k><C-/>", "| two"),
        of("|one two", "<M-d><C-k><C-/><C-_>", "|one two"),
        of("«one| two", "<C-w><C-/>", "one| two"),
        of("|one two", "<M-d><C-/><S-D-z>", "| two"),
        // Search
        of("|foo bar foo", "<C-s>fo", "«fo|o bar foo"),
        of("|foo bar foo", "<C-s>foo<C-s>", "foo bar «foo|"),
        of("|foo bar foo", "<C-s>foo<C-s><CR>", "foo bar foo|"),
        of("|foo bar foo", "<C-s>foo<C-s><Esc>", "foo bar foo|"),
        of("|foo bar foo", "<C-s>foo<C-s><C-g>", "|foo bar foo"),
        of("|foo bar foo", "<C-s>foo<C-s><BS>", "«foo| bar foo"),
        of("|foo bar foo", "<C-s>fo<BS><BS>", "|foo bar foo"),
        of("|foo bar foo", "<C-s>foo<C-s><C-r>", "|foo« bar foo"),
        of("foo b|ar foo", "<C-s>foo<C-s>", "foo bar «foo|"),
        of("foo b|ar foo", "<C-s>foo<C-s><C-s>", "«foo| bar foo"),
        of("foo b|ar", "<C-s>foo", "foo b|ar"),
        of("foo b|ar", "<C-s>foo<C-s>", "«foo| bar"),
        of("foo b|ar", "<C-s>foo<C-s><C-g>", "foo b|ar"),
        of("foo bar foo|", "<C-r>foo", "foo bar |foo«"),
        of("foo bar foo|", "<C-r>foo<C-r>", "|foo« bar foo"),
        of("foo bar foo|", "<C-r>foo<C-r><C-r><C-r>", "foo bar |foo«"),
        of("foo bar foo|", "<C-r>foo<C-r><CR>", "|foo bar foo"),
        of("|a foo", "<C-s>foo<C-a>", "|a foo"),
        of("|a foo b", "<C-s>foo<C-f>", "a foo |b"),
        of("|a foo", "<C-s>foo<CR><C-x><C-x>", "|a foo«"),
        of("|a foo b", "<C-Space><C-s>foo<CR>", "«a foo| b"),
        of("|a foo b", "<C-Space><C-s>foo<CR><C-w>", "| b"),
        of("|a foo foo", "<C-s>foo<CR><C-s><C-s>", "a foo «foo|"),
        of("|a Foo", "<C-s>foo", "a «Foo|"),
        of("|a foo Foo", "<C-s>Foo", "a foo «Foo|"),
        of("|a été", "<C-s><ime:é>t", "a «ét|é"),
        of("|a", "<C-s><C-s>z<C-g>", "|a"),
        of("|a foo", "<C-s>zz<BS><BS>foo", "a «foo|"));
  }

  @ParameterizedTest
  @MethodSource({"motions", "changes", "others"})
  void does(Row row) {
    Assumptions.assumeTrue(KeysDriver.isMac());
    driver.start(row.before());
    driver.keys(row.keys());
    assertAll(
        () -> assertEquals(row.after(), driver.state()),
        () -> assertEquals(KeyMode.TEXT, HeadlessFx.call(driver.layer::mode)),
        () -> assertEquals("", HeadlessFx.call(driver.layer::pending)));
  }

  /** One command is one step: the last key of a row is undone alone. */
  @ParameterizedTest
  @MethodSource("changes")
  void aCommandIsOneStep(Row row) {
    Assumptions.assumeTrue(KeysDriver.isMac());
    driver.start(row.before());
    int lastKey = Math.max(row.keys().lastIndexOf('<'), 0);
    driver.keys(row.keys().substring(0, lastKey));
    String before = driver.text();
    driver.keys(row.keys().substring(lastKey));
    boolean changed = !before.equals(driver.text());
    driver.keys(changed ? "<C-/>" : "");
    assertEquals(before, driver.text());
  }

  @ParameterizedTest
  @MethodSource({"changes", "others"})
  void nothingChangesInAReadOnlyEditor(Row row) {
    driver.start(row.before());
    driver.run(() -> driver.editor.editableProperty().set(false));
    driver.keys(row.keys());
    assertEquals(row.before().replace("|", "").replace("«", ""), driver.text());
  }
}
