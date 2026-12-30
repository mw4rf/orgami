package orgami.app.editor.keys;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static orgami.app.editor.keys.KeyMode.INSERT;
import static orgami.app.editor.keys.KeyMode.NORMAL;
import static orgami.app.editor.keys.KeyMode.VISUAL;
import static orgami.app.editor.keys.KeyMode.VISUAL_LINE;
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

/** What the Vim profile does (plan/UI.md section 8), one row for each case. */
@ExtendWith(HeadlessFx.class)
class VimTableTest {
  private static final String WORDS = "|one two, three\n  four_5 six";
  private static final String LINES = "one\n|two\nthree\nfour\nfive\n";
  private static final String PARAGRAPHS = "a\nb\n\n\nc\nd\n\ne\n";

  private static final String SUBTREE = "|* a\nx\n** b\ny\n* c\n";
  private static final String DRAWER = "* a\n|:NOTES:\nx\n:END:\ny\n";

  private static KeysDriver driver;
  private static KeysDriver org;

  @BeforeAll
  static void open() {
    driver = new KeysDriver(Keymap.VIM);
    org = KeysDriver.org(Keymap.VIM);
  }

  /** The class stays until the end of the run, and its window with it. */
  @AfterAll
  static void forget() {
    driver = null;
    org = null;
  }

  static Stream<Row> motions() {
    return Row.table(
        // Characters
        of("a|bc", "l", "ab|c"),
        of("a|bc", "5l", "ab|c"),
        of("ab|c\nd", "l", "ab|c\nd"),
        of("ab|c", "h", "a|bc"),
        of("ab|c", "2h", "|abc"),
        of("a\n|bc", "h", "a\n|bc"),
        of("|👩🏽‍🚀b", "l", "👩🏽‍🚀|b"),
        of("a|bc", "<Right>", "ab|c"),
        of("ab|c", "<Left>", "a|bc"),
        // Lines, and the column that is looked for
        of("ab|cd\ne\nfghi", "j", "abcd\n|e\nfghi"),
        of("ab|cd\ne\nfghi", "jj", "abcd\ne\nfg|hi"),
        of("ab|cd\ne\nfghi", "2j", "abcd\ne\nfg|hi"),
        of("ab|cd\ne\nfghi", "9j", "abcd\ne\nfg|hi"),
        of("ab|cd\ne\nfghi", "<Down><Down>", "abcd\ne\nfg|hi"),
        of("ab\ncde|f", "k", "a|b\ncdef"),
        of("|ab\ncdef\ngh", "$j", "ab\ncde|f\ngh"),
        of("|ab\ncdef\ngh", "$jj", "ab\ncdef\ng|h"),
        of("|ab", "k", "|ab"),
        // Words
        of(WORDS, "w", "one |two, three\n  four_5 six"),
        of(WORDS, "2w", "one two|, three\n  four_5 six"),
        of(WORDS, "3w", "one two, |three\n  four_5 six"),
        of(WORDS, "4w", "one two, three\n  |four_5 six"),
        of(WORDS, "9w", "one two, three\n  four_5 si|x"),
        of("|a\n\nb", "w", "a\n|\nb"),
        of("|a\n\nb", "ww", "a\n\n|b"),
        of(WORDS, "e", "on|e two, three\n  four_5 six"),
        of(WORDS, "3e", "one two|, three\n  four_5 six"),
        of("on|e\n\ntwo x", "e", "one\n\ntw|o x"),
        of("one two, three\n  four_5 |six", "b", "one two, three\n  |four_5 six"),
        of("one two, three\n  |four_5 six", "b", "one two, |three\n  four_5 six"),
        of("one two, |three", "2b", "one |two, three"),
        of("one t|wo", "b", "one |two"),
        of("a\n\n|b", "b", "a\n|\nb"),
        of("  o|ne", "9b", "|  one"),
        // Inside a line
        of("  on|e two", "0", "|  one two"),
        of("  on|e two", "^", "  |one two"),
        of("  o|ne two", "$", "  one tw|o"),
        of("|a b\nc d\ne f", "2$", "a b\nc |d\ne f"),
        of("|one two", "<End>", "one tw|o"),
        of("one t|wo", "<Home>", "|one two"),
        of("|one, two; x", "ft", "one, |two; x"),
        of("|a.b.c", "2f.", "a.b|.c"),
        of("|a.b.c", "3f.", "|a.b.c"),
        of("|a\nb", "fb", "|a\nb"),
        of("|one, two", "tt", "one,| two"),
        of("|a.b.c", "2t.", "a.|b.c"),
        // In the text; the empty line after the last line break is not a line of it
        of(LINES, "gg", "|one\ntwo\nthree\nfour\nfive\n"),
        of(LINES, "3gg", "one\ntwo\n|three\nfour\nfive\n"),
        of(LINES, "G", "one\ntwo\nthree\nfour\n|five\n"),
        of(LINES, "4G", "one\ntwo\nthree\n|four\nfive\n"),
        of(LINES, "99G", "one\ntwo\nthree\nfour\n|five\n"),
        of("  a\n|b", "gg", "  |a\nb"),
        of("|" + PARAGRAPHS, "}", "a\nb\n|\n\nc\nd\n\ne\n"),
        of("|" + PARAGRAPHS, "2}", "a\nb\n\n\nc\nd\n|\ne\n"),
        of("|" + PARAGRAPHS, "9}", "a\nb\n\n\nc\nd\n\n|e\n"),
        of("a\nb\n\n\nc\n|d\n\ne\n", "{", "a\nb\n\n|\nc\nd\n\ne\n"),
        of("a\nb\n\n\nc\n|d\n\ne\n", "2{", "|a\nb\n\n\nc\nd\n\ne\n"));
  }

  static Stream<Row> changes() {
    return Row.table(
        // The operators with each motion
        of("a|bcd", "dh", "|bcd"),
        of("ab|cd", "dl", "ab|d"),
        of("ab|cd", "2dl", "a|b"),
        of(LINES, "dj", "one\n|four\nfive\n"),
        of(LINES, "dk", "|three\nfour\nfive\n"),
        of("|one two", "dw", "|two"),
        of("|one two three four", "d2w", "|three four"),
        of("|one two three four", "2dw", "|three four"),
        of("|a b c d e f g", "2d3w", "|g"),
        of("one |two  \n  three", "dw", "one| \n  three"),
        of("one |two\nthree", "dw", "one| \nthree"),
        of("|one two", "de", "| two"),
        of("one two |three", "db", "one |three"),
        of("one |two\nx", "d$", "one| \nx"),
        of("|a\nb c", "d2$", "|"),
        of("one t|wo", "d0", "|wo"),
        of("  one t|wo", "d^", "  |wo"),
        of("|one, two", "df,", "| two"),
        of("|one, two", "dt,", "|, two"),
        of("|a.b.c", "d2f.", "|c"),
        of(LINES, "dG", "|one\n"),
        of(LINES, "dgg", "|three\nfour\nfive\n"),
        of(LINES, "d3G", "one\n|four\nfive\n"),
        of("|a\nb\n\nc\n", "d}", "|\nc\n"),
        of("a |b\nc\n\nd\n", "d}", "a| \n\nd\n"),
        of("a\n\nb\nc |d\n", "d{", "a\n|d\n"),
        of("|one two", "cwX<Esc>", "|X two"),
        of("on|e two", "cwX<Esc>", "on|X two"),
        of("|one two three", "c2wX<Esc>", "|X three"),
        of("one|  two", "cwX<Esc>", "one|Xtwo"),
        of("|one two", "ceX<Esc>", "|X two"),
        of("|one two", "c$X<Esc>", "|X"),
        of(LINES, "cjX<Esc>", "one\n|X\nfour\nfive\n"),
        of("|a, b", "ct,X<Esc>", "|X, b"),
        // Doubled, with counts
        of(LINES, "dd", "one\n|three\nfour\nfive\n"),
        of(LINES, "3dd", "one\n|five\n"),
        of(LINES, "2d2d", "|one\n"),
        of("one\n|two", "dd", "|one"),
        of("one\n|two\n", "dd", "|one\n"),
        of("|one", "dd", "|"),
        of(LINES, "ccX<Esc>", "one\n|X\nthree\nfour\nfive\n"),
        of(LINES, "2ccX<Esc>", "one\n|X\nfour\nfive\n"),
        of("  |one", "ccX<Esc>", "|X"),
        // Text objects
        of("one t|wo three", "diw", "one | three"),
        of("one| two", "diw", "one|two"),
        of("|one two three", "d3iw", "| three"),
        of("one t|wo three", "daw", "one |three"),
        of("one t|wo", "daw", "on|e"),
        of("one t|wo three four", "d2aw", "one |four"),
        of("one|  two three", "daw", "one| three"),
        of("one t|wo three", "ciwX<Esc>", "one |X three"),
        of("a\n\nb\n|c\n\nd\n", "dip", "a\n\n|\nd\n"),
        of("a\n\nb\n|c\n\nd\n", "dap", "a\n\n|d\n"),
        of("a\n\nb\n|c\n", "dap", "|a\n"),
        of("|a\n\nb\n\nc\n", "d2ap", "|c\n"),
        of("|a\n\nb\n\nc\n", "d2ip", "|b\n\nc\n"),
        of("a\n\n|b\nc\n\nd\n", "cipX<Esc>", "a\n\n|X\n\nd\n"),
        of("say \"o|ne two\" now", "di\"", "say \"|\" now"),
        of("s|ay \"one\" now", "di\"", "say \"|\" now"),
        of("say \"o|ne\" now", "da\"", "say |now"),
        of("say \"o|ne\"", "da\"", "sa|y"),
        of("say \"\\\"|a\" b", "ci\"X<Esc>", "say \"|X\" b"),
        of("say \"|\" x", "ci\"X<Esc>", "say \"|X\" x"),
        of("|none", "di\"", "|none"),
        // One key
        of("a|bcd", "x", "a|cd"),
        of("a|bcd", "2x", "a|d"),
        of("a|bcd\ne", "9x", "|a\ne"),
        of("ab|c", "x", "a|b"),
        of("a|👩🏽‍🚀b", "x", "a|b"),
        of("a|bcd", "rX", "a|Xcd"),
        of("a|bcd", "2rX", "aX|Xd"),
        of("a|bcd", "4rX", "a|bcd"),
        of("a|bcd", "r<CR>", "a\n|cd"),
        of("a|b", "r<ime:ê>", "a|ê"),
        of("|a\n   b\nc", "J", "a| b\nc"),
        of("|a\nb\nc\nd", "3J", "a b| c\nd"),
        of("|a \n  b", "J", "a |b"),
        of("|(a\n)", "J", "(a|)"),
        of("|a\n\nb", "J", "|a\nb"),
        of("a\n|b\n", "J", "a\n|b\n"),
        of("|abc", "ylp", "a|abc"),
        of("|ab cd", "yw$p", "ab cdab| "),
        of("|ab cd", "yw$P", "ab cab| d"),
        of("|ab", "yl3p", "aaa|ab"),
        of(LINES, "yyp", "one\ntwo\n|two\nthree\nfour\nfive\n"),
        of(LINES, "yyP", "one\n|two\ntwo\nthree\nfour\nfive\n"),
        of(LINES, "yy2p", "one\ntwo\n|two\ntwo\nthree\nfour\nfive\n"),
        of("a\n|b", "yyp", "a\nb\n|b"),
        of("a\n|b\n", "ddP", "|b\na\n"),
        of("|ab", "xp", "b|a"),
        of("|a\nb\nc", "vjyGp", "a\nb\nc|a\nb"),
        // Text is typed
        of("a|b", "iX<Esc>", "a|Xb"),
        of("a|b", "aX<Esc>", "ab|X"),
        of("  a|b", "IX<Esc>", "  |Xab"),
        of("|ab\nc", "AX<Esc>", "ab|X\nc"),
        of("|ab", "3iX<Esc>", "XX|Xab"),
        of("|ab", "2iX<CR>Y<Esc>", "X\nYX\n|Yab"),
        of("|a\nb", "oX<Esc>", "a\n|X\nb"),
        of("|a\nb", "2oX<Esc>", "a\nX\n|X\nb"),
        of("a|b", "oX<Esc>", "ab\n|X"),
        of("a\n|b", "OX<Esc>", "a\n|X\nb"),
        of("a\n|b", "2OX<Esc>", "a\nX\n|X\nb"),
        // Visual
        of("a|bcd", "vld", "a|d"),
        of("ab|cd", "vhd", "a|d"),
        of("|one two", "vwx", "|wo"),
        of("|one two", "vecX<Esc>", "|X two"),
        of("a|b\nc\nde", "vjjd", "|a"),
        of(LINES, "Vjd", "one\n|four\nfive\n"),
        of(LINES, "VcX<Esc>", "one\n|X\nthree\nfour\nfive\n"),
        of("one t|wo three", "viwd", "one | three"),
        of("|a\nb\n\nc\n", "vipd", "|\nc\n"),
        of("a|bcd", "vlrX", "a|XXd"),
        of("|a\nb\nc", "VjrX", "|X\nX\nc"),
        of("|a\nb\nc\nd", "VjjJ", "a b| c\nd"),
        of("|ab cd", "ylwvep", "ab |a"),
        of(LINES, "yyjVp", "one\ntwo\n|two\nfour\nfive\n"),
        of("a|bcd", "vl<D-x>", "a|d"));
  }

  static Stream<Row> others() {
    return Row.table(
        // Copies change nothing
        of("one t|wo three", "yiw", "one |two three"),
        of("one t|wo", "yb", "one |two"),
        of(LINES, "2yy", LINES),
        of(LINES, "yk", "|one\ntwo\nthree\nfour\nfive\n"),
        // Modes
        of("a|b", "i", "a|b", INSERT),
        of("a|b", "a", "ab|", INSERT),
        of("a|b", "iX", "aX|b", INSERT),
        of("a|b", "i<Esc>", "|ab"),
        of("a|b", "i<C-[>", "|ab"),
        of("a|b", "i<C-g>", "|ab"),
        of("ab|cd", "v", "ab«c|d", VISUAL),
        of("ab|cd", "vl", "ab«cd|", VISUAL),
        of("ab|cd", "vh", "a|bc«d", VISUAL),
        of("ab|cd\nef", "vj", "ab«cd\nef|", VISUAL),
        of("|one two", "v2w", "«one two|", VISUAL),
        of("|one two", "v$", "«one two|", VISUAL),
        of("one t|wo x", "viw", "one «two| x", VISUAL),
        of("one t|wo x", "vaw", "one «two |x", VISUAL),
        of("a |\"b\" c", "vi\"", "a \"«b|\" c", VISUAL),
        of("a\n|b\n\nc", "vip", "«a\nb|\n\nc", VISUAL_LINE),
        of("a|b\ncd\ne", "V", "«ab|\ncd\ne", VISUAL_LINE),
        of("a|b\ncd\ne", "Vj", "«ab\ncd|\ne", VISUAL_LINE),
        of("a\nc|d\ne", "Vk", "|a\ncd«\ne", VISUAL_LINE),
        of("a|b\ncd", "Vv", "a«b|\ncd", VISUAL),
        of("a|b\ncd", "vV", "«ab|\ncd", VISUAL_LINE),
        of("a|b\ncd", "vv", "a|b\ncd"),
        of("a|b\ncd", "VjV", "ab\nc|d"),
        of("a|bc", "vl<Esc>", "ab|c"),
        of("a|bc", "vly", "a|bc"),
        of("a|bc", "<S-Right>", "a«b|c", VISUAL),
        // The operators that find nothing, and keys without a meaning
        of("|ab", "dfx", "|ab"),
        of("|ab", "cfx", "|ab"),
        of("|ab", "dq", "|ab"),
        of("|ab", "diz", "|ab"),
        of("|ab", "gz", "|ab"),
        of("|ab", "d<BS>x", "|b"),
        of("|ab", "qZ@%<CR><BS><Del>", "|ab"),
        // An exclusive motion to the start of a line stops before it, or takes whole lines
        of("|a\nb\n\nc", "d}p", "\n|a\nb\nc"),
        of("a one\n|two", "db", "a| \ntwo"),
        of("one\n|two", "db", "|two"),
        // The empty line after the last line break: text can go there, but it is not a line
        of("a\n|", "dd", "a\n|"),
        of("a\n|", "iX<Esc>", "a\n|X"),
        of("|a\n", "GoX<Esc>", "a\n|X\n"),
        // Repeat
        of("|abcdef", "x.", "|cdef"),
        of("|abcdef", "2x.", "|ef"),
        of("|abcdef", "x3.", "|ef"),
        of("|abcdefgh", "x3..", "|h"),
        of("|a b c d", "dw.", "|c d"),
        of(LINES, "dd.", "one\n|four\nfive\n"),
        of("|a b c", "cwXY<Esc>w.", "XY X|Y c"),
        of("|a\nb\nc", "AX<Esc>j.", "aX\nb|X\nc"),
        of("|a", "oX<Esc>..", "a\nX\nX\n|X"),
        of("|ab", "2iX<Esc>.", "XX|XXab"),
        of("a|bcdef", "vld.", "a|f"),
        of("|a\nb\nc\nd\ne", "Vjd.", "|e"),
        of("|abcd", "rXl.", "X|Xcd"),
        of("|a\nb\nc", "J.", "a b| c"),
        of("|ab", "ylp.", "aa|ab"),
        of("|one two", "yw.", "|one two"),
        of("|abc", "ylix<Left>y<Esc>$.", "yxab|yc"),
        // Undo and redo
        of("|abcdef", "xxxu", "|cdef"),
        of("|abcdef", "xxx2u", "|bcdef"),
        of("|abcdef", "xxx3u2<C-r>", "|cdef"),
        of("|abcdef", "xu<C-r>", "|bcdef"),
        of("|abcdef", "xx<D-z><S-D-z>", "|cdef"),
        of("a|bcd", "vldu", "a|bcd"),
        of("|ab", "u", "|ab"),
        // Search
        of("|foo bar foo", "/foo<CR>", "foo bar |foo"),
        of("|a foo\nfoo foo", "/foo<CR>nn", "a foo\nfoo |foo"),
        of("|a foo\nfoo foo", "/foo<CR>2n", "a foo\nfoo |foo"),
        of("|a foo\nfoo foo", "/foo<CR>nnn", "a |foo\nfoo foo"),
        of("|a foo\nfoo foo", "/foo<CR>N", "a foo\nfoo |foo"),
        of("foo a foo |b", "?foo<CR>", "foo a |foo b"),
        of("foo a foo |b", "?foo<CR>n", "|foo a foo b"),
        of("foo a foo |b", "?foo<CR>nn", "foo a |foo b"),
        of("foo a foo |b", "?foo<CR>nN", "foo a |foo b"),
        of("|a foo foo", "/foo<CR>/<CR>", "a foo |foo"),
        of("|a", "/z<CR>", "|a"),
        of("|a Foo", "/foo<CR>", "a |Foo"),
        of("|a foo Foo", "/Foo<CR>", "a foo |Foo"),
        of("|a.b a+", "/a+<CR>", "a.b |a+"),
        of("|a été", "/<ime:é>t<CR>", "a |été"),
        of("|a foo", "/fox<BS>o<CR>", "a |foo"),
        of("|a foo", "/<BS>x", "| foo"),
        of("|a foo b", "v/foo<CR>", "«a f|oo b", VISUAL),
        // What is not in the subset does nothing after an operator
        of("|a foo", "d/", "|a foo"),
        // A dead key writes no text, and is a command when it is complete
        of("  a|b", "<ime:^>", "  |ab"),
        of("a|b", "<ime:ê>", "a|b"),
        of("|a.^c", "f<ime:^>", "a.|^c"),
        // A character is a command wherever the keyboard has it
        of("|a\n\nb", "<alt:}>", "a\n|\nb"),
        // The keys of macOS with Command
        of("one |two", "<D-Left>", "|one two"),
        of("|ab", "yl<D-v>", "a|ab"));
  }

  /** Org text, where Tab folds a subtree and drawers are folded from the start. */
  static Stream<Row> folded() {
    return Row.table(
        of(SUBTREE, "<Tab>dd", "|* c\n"),
        of(SUBTREE, "<Tab>Vd", "|* c\n"),
        of(SUBTREE, "<Tab>ddp", "* c\n|* a\nx\n** b\ny\n"),
        of(SUBTREE, "dd", "|x\n** b\ny\n* c\n"),
        of(SUBTREE, "<Tab>j", "* a\nx\n** b\ny\n|* c\n"),
        of(DRAWER, "dd", "* a\n|y\n"),
        of(DRAWER, "<Tab>dd", "* a\n|x\n:END:\ny\n"),
        of(DRAWER, "k2dd", "|y\n"),
        of(DRAWER, "oz<Esc>", "* a\n:NOTES:\nx\n:END:\n|z\ny\n"));
  }

  /** One {@code u} brings the hidden lines back with the one that hid them. */
  @ParameterizedTest
  @MethodSource("folded")
  void doesOnFoldedText(Row row) {
    Assumptions.assumeTrue(KeysDriver.isMac());
    org.start(row.before());
    org.keys(row.keys());
    assertEquals(row.after(), org.state());
    org.keys(row.keys().endsWith("ddp") ? "uu" : "u");
    assertEquals(row.before().replace("|", ""), org.text());
  }

  @ParameterizedTest
  @MethodSource({"motions", "changes", "others"})
  void does(Row row) {
    Assumptions.assumeTrue(KeysDriver.isMac());
    driver.start(row.before());
    driver.keys(row.keys());
    assertAll(
        () -> assertEquals(row.after(), driver.state()),
        () ->
            assertEquals(
                row.mode() == null ? NORMAL : row.mode(), HeadlessFx.call(driver.layer::mode)),
        () -> assertEquals("", HeadlessFx.call(driver.layer::pending)));
  }

  /**
   * Every row of the changes, whatever it needed, is undone by one key and done again by another.
   */
  @ParameterizedTest
  @MethodSource("changes")
  void aChangeIsOneStep(Row row) {
    Assumptions.assumeTrue(KeysDriver.isMac());
    driver.start(row.before());
    driver.keys(row.keys());
    String after = driver.text();
    driver.keys("u");
    String before = row.before().replace("|", "");
    // Two rows begin with a change that is not the one they show.
    boolean two = row.keys().startsWith("xp") || row.keys().startsWith("ddP");
    if (two) {
      driver.keys("u");
    }
    assertEquals(before, driver.text());
    driver.keys(two ? "2<C-r>" : "<C-r>");
    assertEquals(after, driver.text());
    driver.keys("u" + (two ? "u" : "") + "u");
    assertEquals(before, driver.text());
  }

  /** In a read-only editor every row leaves the text alone, and none leaves the normal mode. */
  @ParameterizedTest
  @MethodSource({"changes", "others"})
  void nothingChangesInAReadOnlyEditor(Row row) {
    driver.start(row.before());
    driver.run(() -> driver.editor.editableProperty().set(false));
    driver.keys(row.keys());
    assertEquals(row.before().replace("|", ""), driver.text());
    KeyMode mode = HeadlessFx.call(driver.layer::mode);
    assertEquals(false, mode == INSERT);
  }
}
