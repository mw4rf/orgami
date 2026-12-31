package orgami.app.editor.keys;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.editor.KeyStroke.Modifier.ALT;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorControl;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.LineMarks;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.engine.preferences.EditorPreferences.Keymap;

/** What the three profiles have in common, and what a row of a table cannot say. */
@ExtendWith(HeadlessFx.class)
class KeyLayerTest {
  private static final Map<Keymap, KeysDriver> DRIVERS = new EnumMap<>(Keymap.class);

  @BeforeAll
  static void open() {
    for (Keymap keymap : Keymap.values()) {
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

  private static KeysDriver start(Keymap keymap, String text) {
    KeysDriver driver = DRIVERS.get(keymap);
    driver.start(text);
    return driver;
  }

  // The choice of the profile

  /** The same keys on the same text, for each value of the preference, without another editor. */
  @Test
  void eachPreferenceGivesItsProfileAtOnce() {
    KeysDriver driver = start(Keymap.MACOS, "|one two");
    Map<Keymap, String> results = new EnumMap<>(Keymap.class);
    for (Keymap keymap : List.of(Keymap.MACOS, Keymap.EMACS, Keymap.VIM, Keymap.MACOS)) {
      driver.run(() -> {
        driver.layer.use(keymap);
        driver.editor.load("one two");
        driver.layer.reset();
      });
      driver.keys("x<M-d>");
      results.merge(keymap, driver.text(), (before, now) -> before.equals(now) ? now : "differs");
      assertEquals(keymap, HeadlessFx.call(driver.layer::keymap));
    }
    assertEquals(
        Map.of(Keymap.MACOS, "xƒone two", Keymap.EMACS, "x two", Keymap.VIM, "ne two"), results);
  }

  @Test
  void aProfileLeavesNothingBehind() {
    KeysDriver driver = start(Keymap.VIM, "|one two");
    driver.keys("v/tw");
    driver.run(() -> driver.layer.use(Keymap.MACOS));
    assertEquals("", driver.shown());
    assertEquals(KeyMode.TEXT, HeadlessFx.call(driver.layer::mode));
    assertNull(HeadlessFx.call(driver.editor::getAccessibleRoleDescription));
    driver.keys("x");
    assertEquals("x|one two", driver.state());

    driver.start("|one two");
    driver.keys("iab");
    driver.run(() -> driver.layer.use(Keymap.EMACS));
    driver.keys("<C-s>two");
    driver.run(() -> driver.layer.use(Keymap.MACOS));
    driver.keys("c<D-z>");
    assertEquals("abone two", driver.text(), "the insertion of Vim is closed as a step");
    driver.keys("<D-z>");
    assertEquals("one two", driver.text());
  }

  // Shortcuts of the application

  /**
   * Command is the window's in all profiles and states, but for the text keys of macOS; Control and
   * Option are the profile's where it binds them.
   */
  @ParameterizedTest
  @CsvSource({
    "MACOS, <D-k>, true",
    "EMACS, <D-k>, true",
    "VIM, <D-k>, true",
    "VIM, i<D-k>, true",
    "VIM, v<D-k>, true",
    "VIM, d<D-k>, true",
    "VIM, /a<D-k>, true",
    "EMACS, <C-x><D-k>, true",
    "EMACS, <C-s>a<D-k>, true",
    "EMACS, <D-CR>, true",
    "VIM, <D-CR>, true",
    "VIM, <C-D-f>, true",
    "EMACS, <C-D-f>, true",
    "MACOS, <D-a>, false",
    "EMACS, <D-a>, false",
    "VIM, <D-a>, false",
    "VIM, <D-BS>, false",
    "MACOS, <C-k>, false",
    "MACOS, <C-s>, true",
    "EMACS, <C-s>, false",
    "EMACS, <C-w>, false",
    "EMACS, <C-j>, true",
    "VIM, <C-r>, false",
    "VIM, <C-f>, true",
    "VIM, i<C-f>, false",
    "VIM, i<C-r>, true",
    "EMACS, <M-f>, false",
    "MACOS, <M-f>, true",
    "EMACS, <F5>, true",
    "VIM, <F5>, true",
    "MACOS, <Esc>, true",
    "EMACS, <Esc>, true",
    "VIM, <Esc>, false",
  })
  void whoGetsTheKey(Keymap keymap, String keys, boolean window) {
    KeysDriver driver = start(keymap, "|b c");
    int last = keys.lastIndexOf('<');
    driver.keys(keys.substring(0, last));
    driver.run(driver.left::clear);
    driver.keys(keys.substring(last));
    assertEquals(window, !HeadlessFx.call(() -> List.copyOf(driver.left)).isEmpty());
    if (window) {
      assertEquals("", HeadlessFx.call(driver.layer::pending), "nothing waits behind it");
    }
  }

  /** What M8-T08 to T10 need: a command in every profile and mode, which may leave its key. */
  @Test
  void aBoundCommandGoesBeforeTheProfile() {
    boolean[] takes = {true};
    List<Keymap> done = new ArrayList<>();
    for (Keymap keymap : Keymap.values()) {
      EditorControl editor =
          HeadlessFx.call(() -> new EditorControl(Messages.load(Messages.Language.ENGLISH)));
      KeyLayer layer =
          HeadlessFx.call(() -> new KeyLayer(editor, Messages.load(Messages.Language.ENGLISH)));
      EditorAction action =
          new EditorAction() {
            @Override
            public String id() {
              return "sample";
            }

            @Override
            public boolean perform(EditorControl control) {
              if (takes[0]) {
                done.add(keymap);
              }
              return takes[0];
            }
          };
      HeadlessFx.run(() -> {
        layer.bind(KeyStroke.of(KeyCode.RIGHT, ALT), action);
        layer.use(keymap);
        editor.load("one two");
        layer.reset();
        EditorAction bound = editor.keys().action(KeyStroke.of(KeyCode.RIGHT, ALT)).orElseThrow();
        assertEquals("sample", bound.id());
        takes[0] = true;
        assertTrue(bound.perform(editor));
        assertEquals(TextPoint.START, editor.selection().caret());
        takes[0] = false;
        assertTrue(bound.perform(editor));
        assertEquals(new TextPoint(0, 3), editor.selection().caret());
      });
    }
    assertEquals(List.of(Keymap.values()), done);
  }

  // States that wait for a key

  @ParameterizedTest
  @CsvSource({
    "VIM, 2, 2",
    "VIM, d, d",
    "VIM, 2d3, 2d3",
    "VIM, g, g",
    "VIM, 3df, 3df",
    "VIM, ci, ci",
    "VIM, r, r",
    "VIM, /on, /on",
    "VIM, ?on, ?on",
    "VIM, :w, :w",
    "VIM, v2i, v2i",
    "EMACS, <C-x>, C-x",
    "EMACS, <C-s>on, ''",
    "EMACS, <C-s>zz, ''",
  })
  void escapeAndControlGoBackFromEveryState(Keymap keymap, String keys, String pending) {
    for (String key : List.of("<Esc>", "<C-g>")) {
      KeysDriver driver = start(keymap, "|b on c");
      driver.keys(keys);
      String expected = pending.startsWith("v") ? pending.substring(1) : pending;
      assertEquals(expected, HeadlessFx.call(driver.layer::pending));
      driver.keys(key);
      assertEquals("", HeadlessFx.call(driver.layer::pending));
      assertEquals("", driver.shown());
      assertEquals("b on c", driver.text());
      driver.keys(keymap == Keymap.VIM ? "0x" : "<C-a>x");
      assertEquals(keymap == Keymap.VIM ? "| on c" : "x|b on c", driver.state());
    }
  }

  @Test
  void aModifierAloneChangesNothing() {
    KeysDriver driver = start(Keymap.VIM, "|a.b");
    driver.keys("d<Shift>f<Shift>.");
    assertEquals("|b", driver.state());
    driver = start(Keymap.EMACS, "|one two x");
    driver.keys("<M-d><Shift><M-d>");
    assertEquals("one two", driver.clipboard());
  }

  /** A click ends a command that is not complete, a search, a region and a run of kills. */
  @Test
  void aClickForgetsWhatWaits() {
    KeysDriver driver = start(Keymap.VIM, "|one two");
    driver.keys("d");
    click(driver);
    driver.keys("w");
    assertEquals("one two", driver.text());

    driver = start(Keymap.EMACS, "|one two");
    driver.keys("<M-d>");
    click(driver);
    driver.keys("<M-d>");
    assertEquals(" two", driver.clipboard());
    driver = start(Keymap.EMACS, "|one two");
    driver.keys("<C-s>two");
    click(driver);
    assertEquals("", driver.shown());
  }

  private static void click(KeysDriver driver) {
    driver.run(() -> {
      for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED)) {
        boolean down = type == MouseEvent.MOUSE_PRESSED;
        driver.editor.fireEvent(
            new MouseEvent(
                type,
                1,
                10,
                1,
                10,
                MouseButton.PRIMARY,
                1,
                false,
                false,
                false,
                false,
                down,
                false,
                false,
                false,
                false,
                true,
                new PickResult(driver.editor, 1, 10)));
      }
    });
  }

  // The mode

  @Test
  void theModeIsShownAndTold() {
    KeysDriver driver = start(Keymap.VIM, "|one two");
    Messages messages = Messages.load(Messages.Language.ENGLISH);
    ModeIndicator indicator = HeadlessFx.call(() -> new ModeIndicator(driver.layer, messages));
    assertEquals("Normal", HeadlessFx.call(indicator::getText));
    assertEquals(
        "text editor, Normal mode", HeadlessFx.call(driver.editor::getAccessibleRoleDescription));
    driver.keys("2d");
    assertEquals("Normal 2d", HeadlessFx.call(indicator::getText));
    driver.keys("<Esc>i");
    assertEquals("Insert", HeadlessFx.call(indicator::getText));
    assertEquals(
        "text editor, Insert mode", HeadlessFx.call(driver.editor::getAccessibleRoleDescription));
    driver.keys("<Esc>V");
    assertEquals("Visual Line", HeadlessFx.call(indicator::getText));
    driver.run(() -> driver.layer.use(Keymap.EMACS));
    assertFalse(HeadlessFx.call(indicator::isVisible));
    driver.keys("<C-x>");
    assertEquals("C-x", HeadlessFx.call(indicator::getText));
  }

  /** What selects by other means begins the visual mode, and what ends the selection ends it. */
  @Test
  void aSelectionFromElsewhereIsVisual() {
    KeysDriver driver = start(Keymap.VIM, "|one two");
    driver.run(() -> driver.editor.select(new TextPoint(0, 4), new TextPoint(0, 7)));
    assertEquals(KeyMode.VISUAL, HeadlessFx.call(driver.layer::mode));
    driver.keys("d");
    assertEquals("one| ", driver.state());
    driver.run(driver.editor::selectAll);
    driver.run(() -> driver.editor.moveTo(new TextPoint(0, 1)));
    assertEquals(KeyMode.NORMAL, HeadlessFx.call(driver.layer::mode));
  }

  @Test
  void loadingAnotherTextGoesBackToTheStart() {
    KeysDriver driver = start(Keymap.VIM, "|one two");
    driver.keys("iab");
    driver.run(() -> {
      driver.editor.load("three");
      driver.layer.reset();
    });
    assertEquals(KeyMode.NORMAL, HeadlessFx.call(driver.layer::mode));
    driver.keys("iX<Esc>u");
    assertEquals("|three", driver.state());
    assertFalse(HeadlessFx.call(() -> driver.editor.document().canUndo()));
  }

  // The lines under the text

  @Test
  void theLineUnderTheTextTellsTheSearch() {
    KeysDriver driver = start(Keymap.EMACS, "foo |bar");
    double whole = textHeight(driver);
    driver.keys("<C-s>fo");
    assertEquals("Not found: fo", driver.shown());
    assertTrue(textHeight(driver) < whole);
    driver.keys("<C-s>");
    assertEquals("Search, from the other end: fo", driver.shown());
    driver.keys("<BS><BS><BS>b");
    assertEquals("Search: b", driver.shown());
    driver.keys("<C-r>");
    assertEquals("Not found: b", driver.shown());
    driver.keys("<C-g>");
    assertEquals("foo |bar", driver.state());
    assertEquals(whole, textHeight(driver));
    driver.copyElsewhere("ba\nz");
    driver.keys("<C-s><D-v>");
    assertEquals("Search: ba", driver.shown());

    driver = start(Keymap.VIM, "foo |bar");
    driver.keys("/fo");
    assertEquals("/fo", driver.shown());
    driver.keys("<CR>");
    assertEquals("Search, from the other end: fo", driver.shown());
    driver.keys("l");
    assertEquals("", driver.shown());
    driver.keys("/zz<CR>");
    assertEquals("Not found: zz", driver.shown());
    assertEquals("f|oo bar", driver.state());
    driver.copyElsewhere("ba\nz");
    driver.keys("/<D-v><CR>");
    assertEquals("foo |bar", driver.state());
  }

  private static double textHeight(KeysDriver driver) {
    return HeadlessFx.call(
        () -> driver.editor.getChildrenUnmodifiable().getFirst().getLayoutBounds().getHeight());
  }

  @Test
  void onlyTheCommandThatSavesIsKnown() {
    KeysDriver driver = start(Keymap.VIM, "|one");
    int[] saved = {0};
    driver.run(() -> driver.layer.setOnSave(() -> saved[0]++));
    driver.keys(":w<CR>");
    assertEquals(1, saved[0]);
    driver.keys(":q!<CR>");
    assertEquals("Not a command: q!", driver.shown());
    driver.keys(":<CR>:w<Esc>");
    assertEquals(1, saved[0]);
    assertEquals("|one", driver.state());
  }

  @Test
  void controlXControlSaves() {
    KeysDriver driver = start(Keymap.EMACS, "|one");
    int[] saved = {0};
    driver.run(() -> driver.layer.setOnSave(() -> saved[0]++));
    driver.keys("<C-x><C-s>");
    assertEquals(1, saved[0]);
    assertEquals("", driver.shown(), "not a search");
    driver.keys("<C-x><C-g><C-s><C-g>");
    assertEquals(1, saved[0]);
  }

  // Input methods

  @Test
  void compositionInTheInsertModeIsThatOfTheEditor() {
    KeysDriver driver = start(Keymap.VIM, "|ab");
    driver.keys("i");
    driver.compose("^");
    assertEquals("ab", driver.text());
    driver.keys("<ime:ê>x<Esc>");
    assertEquals("ê|xab", driver.state());
    driver.keys("u");
    assertEquals("|ab", driver.state());
    driver.keys("<C-r>$.");
    assertEquals("êxaê|xb", driver.state());
  }

  @Test
  void compositionInTheNormalModeNeverShows() {
    KeysDriver driver = start(Keymap.VIM, "a|b");
    driver.compose("^");
    assertEquals("a|b", driver.state());
    assertFalse(HeadlessFx.call(() -> driver.editor.document().canUndo()));
    assertEquals(false, HeadlessFx.call(() -> driver.editor.keys().typing()));
  }

  // Clipboard

  @ParameterizedTest
  @EnumSource(
      value = Keymap.class,
      names = {"EMACS", "VIM"})
  void aKillGoesOnTheClipboardAndANewerClipboardIsYanked(Keymap keymap) {
    boolean vim = keymap == Keymap.VIM;
    KeysDriver driver = start(keymap, "|one two");
    driver.keys(vim ? "dw" : "<M-d>");
    assertEquals(vim ? "one " : "one", driver.clipboard());
    driver.copyElsewhere("else");
    driver.keys(vim ? "P" : "<C-y>");
    assertTrue(driver.text().startsWith("else"));
    if (!vim) {
      driver.keys("<M-y>");
      assertEquals("one| two", driver.state(), "the kill is still behind it");
    }
  }

  /** What was removed between two lines is copied with them, as it is shown. */
  @ParameterizedTest
  @CsvSource({"VIM, Vjy", "EMACS, <C-Space><C-n><C-n><M-w>"})
  void whatIsShownBetweenTheLinesIsCopied(Keymap keymap, String keys) {
    KeysDriver driver = start(keymap, "|one\ntwo\nthree");
    LineMarks.Mark gone =
        new LineMarks.Mark(
            Optional.empty(),
            true,
            List.of(),
            List.of(),
            List.of(
                new LineMarks.Removed(
                    Optional.empty(),
                    List.of(new LineMarks.Former(List.of(new LineMarks.Piece("old", true)))),
                    1,
                    List.of(0))));
    driver.run(() ->
        driver.editor.setMarks(
            LineMarks.of(List.of(LineMarks.PLAIN, gone, LineMarks.PLAIN, LineMarks.PLAIN))));
    driver.keys(keys);
    assertEquals("one\n− old\ntwo\n", driver.clipboard());
    assertEquals("one\ntwo\nthree", driver.text());
  }

  @Test
  void linesOfTheClipboardArePutAsLines() {
    KeysDriver driver = start(Keymap.VIM, "o|ne\ntwo");
    driver.copyElsewhere("x\r\ny\r\n");
    driver.keys("p");
    assertEquals("one\n|x\ny\ntwo", driver.state());
  }

  @Test
  void theRingKeepsAFewTexts() {
    KillRing ring = new KillRing(false);
    for (int i = 0; i < KillRing.SIZE + 5; i++) {
      ring.add(new KillRing.Clip("text " + i, false));
    }
    String last = "text " + (KillRing.SIZE + 4);
    assertEquals(last, ring.current().orElseThrow().text());
    for (int i = 1; i < KillRing.SIZE; i++) {
      ring.older();
    }
    assertEquals("text 5", ring.current().orElseThrow().text());
    assertEquals(last, ring.older().orElseThrow().text());
    assertFalse(ring.current().toString().contains("text"), "a text never goes to a log");
  }

  // Line breaks

  static Stream<Arguments> lineBreaks() {
    String windows = "a\r\nb\r\nc\r\n";
    String mixed = "a\r\nb\nc\r\nd\n";
    return Stream.of(
        Arguments.of(Keymap.VIM, windows, "jdd", "a\r\nc\r\n"),
        Arguments.of(Keymap.VIM, windows, "yyp", "a\r\na\r\nb\r\nc\r\n"),
        Arguments.of(Keymap.VIM, windows, "ox<Esc>", "a\r\nx\r\nb\r\nc\r\n"),
        Arguments.of(Keymap.VIM, windows, "Ox<Esc>", "x\r\na\r\nb\r\nc\r\n"),
        Arguments.of(Keymap.VIM, windows, "J", "a b\r\nc\r\n"),
        Arguments.of(Keymap.VIM, windows, "r<CR>", "\r\n\r\nb\r\nc\r\n"),
        Arguments.of(Keymap.VIM, windows, "Vjcx<Esc>", "x\r\nc\r\n"),
        Arguments.of(Keymap.VIM, mixed, "ox<Esc>", "a\r\nx\r\nb\nc\r\nd\n"),
        Arguments.of(Keymap.VIM, mixed, "jOx<Esc>", "a\r\nx\nb\nc\r\nd\n"),
        Arguments.of(Keymap.VIM, mixed, "jdd", "a\r\nc\r\nd\n"),
        Arguments.of(Keymap.VIM, mixed, "jyyp", "a\r\nb\nb\nc\r\nd\n"),
        Arguments.of(Keymap.VIM, mixed, "3J", "a b c\r\nd\n"),
        Arguments.of(Keymap.VIM, mixed, "ddu", mixed),
        Arguments.of(Keymap.VIM, mixed, "4ddu", mixed),
        Arguments.of(Keymap.VIM, "a\r\nb", "yyjp", "a\r\nb\r\na"),
        Arguments.of(Keymap.VIM, "a\r\nb", "jdd", "a"),
        Arguments.of(Keymap.EMACS, windows, "<C-e><C-k>", "ab\r\nc\r\n"),
        Arguments.of(Keymap.EMACS, windows, "<C-k><C-k><C-y>", windows),
        Arguments.of(Keymap.EMACS, windows, "<C-o>", "\r\na\r\nb\r\nc\r\n"),
        Arguments.of(Keymap.EMACS, windows, "<C-e><C-t>", windows),
        Arguments.of(Keymap.EMACS, mixed, "<C-n><C-k>", "a\r\n\nc\r\nd\n"),
        Arguments.of(Keymap.EMACS, mixed, "<C-Space><M->><C-w><C-/>", mixed),
        Arguments.of(Keymap.MACOS, windows, "<C-k><C-k><C-y>", windows));
  }

  /**
   * What is outside the edit keeps its line breaks, and a new one is that of the line it is made
   * from.
   */
  @ParameterizedTest
  @MethodSource("lineBreaks")
  void lineBreaksStayAsTheyAre(Keymap keymap, String before, String keys, String after) {
    KeysDriver driver = start(keymap, "|" + before);
    driver.keys(keys);
    assertEquals(after, driver.text());
  }

  // Folds: "h" is a header that hides "x" and "y"

  static Stream<Arguments> folds() {
    return Stream.of(
        // Motions go over the hidden lines
        Arguments.of(Keymap.VIM, "a\n|h\nx\ny\nb\nc", "j", "a\nh\nx\ny\n|b\nc", true),
        Arguments.of(Keymap.VIM, "a\n|h\nx\ny\nb\nc", "w", "a\nh\nx\ny\n|b\nc", true),
        Arguments.of(Keymap.VIM, "a\nh\nx\ny\n|b\nc", "k", "a\n|h\nx\ny\nb\nc", true),
        Arguments.of(Keymap.VIM, "a\nh\nx\ny\n|b\nc", "b", "a\n|h\nx\ny\nb\nc", true),
        Arguments.of(Keymap.EMACS, "a\n|h\nx\ny\nb\nc", "<C-n>", "a\nh\nx\ny\n|b\nc", true),
        // One that goes to a hidden line opens the fold
        Arguments.of(Keymap.VIM, "|a\nh\nx\ny\nb\nc", "3G", "a\nh\n|x\ny\nb\nc", false),
        Arguments.of(Keymap.VIM, "|a\nh\nx\ny\nb\nc", "/y<CR>", "a\nh\nx\n|y\nb\nc", false),
        Arguments.of(Keymap.EMACS, "|a\nh\nx\ny\nb\nc", "<C-s>y", "a\nh\nx\n«y|\nb\nc", false),
        // Operators on lines take the hidden ones, as a selection over them does
        Arguments.of(Keymap.VIM, "a\n|h\nx\ny\nb\nc", "dd", "a\n|b\nc", false),
        Arguments.of(Keymap.VIM, "a\n|h\nx\ny\nb\nc", "Vd", "a\n|b\nc", false),
        Arguments.of(Keymap.VIM, "|a\nh\nx\ny\nb\nc", "d2j", "|c", false),
        Arguments.of(Keymap.VIM, "|a\nh\nx\ny\nb\nc", "vjjd", "|\nc", false),
        Arguments.of(Keymap.VIM, "a\n|h\nx\ny\nb\nc", "yyG$p", "a\nh\nx\ny\nb\nc\n|h\nx\ny", true),
        Arguments.of(Keymap.EMACS, "|a\nh\nx\ny\nb\nc", "<C-Space><C-n><C-n><C-w>", "|b\nc", false),
        // New lines go below what is hidden
        Arguments.of(Keymap.VIM, "a\n|h\nx\ny\nb\nc", "oz<Esc>", "a\nh\nx\ny\n|z\nb\nc", true),
        Arguments.of(Keymap.VIM, "a\n|h\nx\ny\nb\nc", "yyp", "a\nh\nx\ny\n|h\nx\ny\nb\nc", true),
        // What would eat a hidden line that nobody selected only opens the fold
        Arguments.of(Keymap.VIM, "a\n|h\nx\ny\nb\nc", "J", "a\n|h\nx\ny\nb\nc", false),
        Arguments.of(Keymap.EMACS, "a\nh|\nx\ny\nb\nc", "<C-k>", "a\nh|\nx\ny\nb\nc", false),
        Arguments.of(Keymap.EMACS, "a\nh|\nx\ny\nb\nc", "<M-d>", "a\nh|\nx\ny\nb\nc", false),
        Arguments.of(Keymap.EMACS, "a\nh\nx\ny\n|b\nc", "<M-BS>", "a\nh\nx\ny\n|b\nc", false));
  }

  @ParameterizedTest
  @MethodSource("folds")
  void folds(Keymap keymap, String before, String keys, String after, boolean folded) {
    KeysDriver driver = start(keymap, before);
    driver.run(() -> driver.editor.fold(1, 3));
    driver.keys(keys);
    assertEquals(after, driver.state());
    assertEquals(folded, HeadlessFx.call(() -> driver.editor.document().foldHeaders().contains(1)));
  }

  // Undo

  @Test
  void anInsertSessionIsOneStep() {
    KeysDriver driver = start(Keymap.VIM, "|end");
    driver.keys("iA rather long line of words, longer than a run<CR>and<BS><BS>x<Left>y<Esc>");
    assertEquals("A rather long line of words, longer than a run\na|yxend", driver.state());
    driver.keys("u");
    assertEquals("|end", driver.state());
    driver.keys("<C-r>x");
    assertEquals("A rather long line of words, longer than a run\nayend", driver.text());
  }

  @Test
  void anUndoWhileTypingBeginsAnotherStep() {
    KeysDriver driver = start(Keymap.VIM, "|end");
    driver.keys("iab<D-z>cd<Esc>");
    assertEquals("c|dend", driver.state());
    driver.keys("u");
    assertEquals("|end", driver.state());
  }

  @Test
  void imagesForReview() {
    KeysDriver driver = start(Keymap.EMACS, "|A line to search.\n\nAnother line.\n");
    driver.show();
    driver.keys("<C-s>line<C-s>");
    Snapshots.save("editor-search", driver.scene);

    KeyLayer layer = driver.layer;
    ModeIndicator indicator =
        HeadlessFx.call(() -> new ModeIndicator(layer, Messages.load(Messages.Language.ENGLISH)));
    driver.keys("<C-g>");
    driver.run(() -> layer.use(Keymap.VIM));
    driver.keys("2d");
    Snapshots.save(
        "editor-mode", Snapshots.show(HeadlessFx.call(() -> new VBox(indicator)), 200, 60));
  }
}
