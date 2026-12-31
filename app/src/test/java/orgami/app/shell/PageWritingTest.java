package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static orgami.app.shell.NoteWindow.fx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.scene.shape.MoveTo;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalPage;
import orgami.app.journal.PagePane;
import orgami.app.journal.PageSubject;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.SelectedEntry;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;

/** The text of a page written in its place (plan/UI.md §3, Journal). */
@ExtendWith(HeadlessFx.class)
class PageWritingTest {
  private static final String VISIT = "Visit of the building site";

  /** Invented. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * House by the lake
      ** TODO Visit of the building site
      SCHEDULED: <2026-12-02 Wed 09:30-11:00>
      :PROPERTIES:
      :CUSTOM_ID: visit
      :END:
      The scaffold is *up* on the south side, and the first beams
      are there. See also [[*Choose the tiles][the tiles]] and [[Visit]].

      #+begin_quote
      The light comes from the lake in the morning.
      #+end_quote
      *** Observations
      The floor of the kitchen is /two centimetres/ too low.
      *** To check
      - [X] Way to the yard
      - [ ] Height of the rails
      - [ ] Drain behind the garage
      ** TODO Choose the tiles
      SCHEDULED: <2026-12-02 Wed 14:00>
      Grey ones.
      """;

  private static final String NOTE =
      """
      #+title: 2026-12-02
      The ground was frozen this morning.

      * Garden
      - [ ] Ask who lends a small digger
      """;

  private static final String PLAN =
      """
      #+title: Plan of the lake room
      It depends on [[file:../house.org::#visit][the visit]].
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Path house;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = LocalDate.of(2026, 12, 2);
    files.clock = new SettableClock("2026-12-02T09:40:00", ZoneOffset.UTC);
    house = files.write("house.org", HOUSE);
    files.write("days/2026-12-02.org", NOTE);
    files.write("notes/plan.org", PLAN);
  }

  @AfterEach
  void close() {
    closeWindow();
    files.close();
  }

  private void closeWindow() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
  }

  // --- Support ---------------------------------------------------------------

  private void open(String settings, double width) {
    files.preferences(
        settings
            + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, _) -> {},
              new FakeSystemCalendar(),
              Optional.empty());
    });
    // The way back to the note is above the page.
    HeadlessFx.show(window.stage(), width, 740);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.awaitLayout(scene);
  }

  private void openVisit(String settings) {
    open(settings, 1000);
    awaitPage();
    select(VISIT);
  }

  private void select(String title) {
    HeadlessFx.click(scene, () -> line(title));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "selected",
        () ->
            pane()
                .shownProperty()
                .get()
                .flatMap(PageSubject::ofEntry)
                .filter(entry -> entry.title().equals(title))
                .isPresent());
    awaitPage();
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private PagePane pane() {
    return page().pane();
  }

  private OrgEditor editor() {
    return workbench.notes().editor();
  }

  private void awaitPage() {
    for (int i = 0; i < 2; i++) {
      HeadlessFx.waitUntil("page", () -> page().getScene() != null && page().isReady());
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void awaitEditor() {
    HeadlessFx.waitUntil(
        "editor", () -> fx(() -> pane().isEditor() && editor().focusedProperty().get()));
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitRead() {
    HeadlessFx.waitUntil("page", () -> !pane().isEditor());
    awaitPage();
  }

  private Node line(String title) {
    return page().lookupAll(".journal-row-title").stream()
        .filter(node -> ((Text) node).getText().equals(title))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no line " + title));
  }

  /** The text of the page, read or written, that has some words. */
  private Text words(String words) {
    return pane().lookupAll(".page-run").stream()
        .filter(Text.class::isInstance)
        .map(Text.class::cast)
        .filter(text -> isVisible(text) && text.getText().contains(words))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no words " + words));
  }

  private boolean isVisible(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (!one.isVisible()) {
        return false;
      }
    }
    return node.getScene() != null;
  }

  /** The box or the triangle on the line of some words. */
  private Node sign(String type, String words) {
    double y = placeOf(words, 0).getY();
    return pane().lookupAll(type).stream()
        .filter(this::isVisible)
        .min(Comparator.comparingDouble(node -> Math.abs(node.localToScreen(0, 0).getY() - y)))
        .orElseThrow(() -> new AssertionError("no sign of " + words));
  }

  /** Where a character of the words is on the screen. */
  private Point2D placeOf(String words, int column) {
    Text text = words(words);
    TextFlow flow = (TextFlow) text.getParent();
    int at = text.getText().indexOf(words) + column;
    for (Node before : flow.getChildren().subList(0, flow.getChildren().indexOf(text))) {
      at += before instanceof Text one ? one.getText().length() : 0;
    }
    MoveTo top = (MoveTo) flow.getCaretShape(at, true)[0];
    return flow.localToScreen(top.getX(), top.getY());
  }

  private void clickIn(String words, int column) {
    HeadlessFx.run(() -> {
      Point2D at = placeOf(words, column);
      Robot robot = new Robot();
      robot.mouseMove(at.getX() + 1, at.getY() + 6);
      robot.mouseClick(MouseButton.PRIMARY);
    });
    HeadlessFx.awaitLayout(scene);
  }

  private void pencil() {
    HeadlessFx.click(
        scene,
        () ->
            pane().lookupAll(".page-pencil").stream()
                .filter(this::isVisible)
                .findFirst()
                .orElseThrow());
    HeadlessFx.awaitLayout(scene);
  }

  private void type(KeyCode key) {
    HeadlessFx.type(key);
    HeadlessFx.awaitLayout(scene);
  }

  private void write(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .mapToObj(Character::toString)
            .forEach(letter -> {
              fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED);
              fire(KeyEvent.KEY_TYPED, letter);
            }));
    HeadlessFx.awaitLayout(scene);
  }

  private void fire(EventType<KeyEvent> type, String letter) {
    Event.fireEvent(
        scene.getFocusOwner(),
        new KeyEvent(type, letter, "", KeyCode.UNDEFINED, false, false, false, false));
  }

  private String status() {
    return fx(() -> ((Label) scene.lookup(".status-text")).getText());
  }

  /** What the end of the pause in typing does. */
  private void pause() {
    HeadlessFx.run(workbench.notes()::saveByItself);
  }

  private void awaitFile(String text) {
    HeadlessFx.waitUntil("written", () -> files.read(house).equals(text));
    HeadlessFx.waitUntil("saved", () -> !workbench.notes().isBusy());
    HeadlessFx.awaitLayout(scene);
  }

  private int caret() {
    return fx(() -> editor().caretInFile());
  }

  // --- Entering and leaving ----------------------------------------------------

  @Test
  void aClickInTheTextPutsTheCaretThereAndEscapeLeaves() {
    openVisit("");
    clickIn("kitchen", 3);
    awaitEditor();
    assertEquals(HOUSE.indexOf("kitchen") + 3, caret());
    assertTrue(fx(() -> editor().isOnPage()));
    assertFalse(fx(() -> scene.lookup(".note-header").isVisible()), "no row of the editor");
    write("XY");
    type(KeyCode.ESCAPE);
    awaitRead();
    awaitFile(HOUSE.replace("kitchen", "kitXYchen"));
    HeadlessFx.waitUntil("read", () -> isIn("kitXYchen"));
    assertEquals("Saved", status());
  }

  private boolean isIn(String words) {
    return fx(() -> {
      try {
        return words(words) != null;
      } catch (AssertionError none) {
        return false;
      }
    });
  }

  @Test
  void aClickAfterAnEmphasisAndInALinkedLineCountsTheMarks() {
    openVisit("");
    clickIn("south side", 2);
    awaitEditor();
    assertEquals(HOUSE.indexOf("south side") + 2, caret());
    type(KeyCode.ESCAPE);
    awaitRead();
    clickIn("Height of", 4);
    awaitEditor();
    assertEquals(HOUSE.indexOf("Height of") + 4, caret());
  }

  @Test
  void thePencilStartsAtTheEndAndLeaves() {
    openVisit("");
    pencil();
    awaitEditor();
    String last = "Drain behind the garage";
    assertEquals(HOUSE.indexOf(last) + last.length(), caret());
    pencil();
    awaitRead();
    assertEquals(HOUSE, files.read(house));
  }

  /** The preferences of the page are for both of its faces; those of the editor for neither. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "[ui.page]\ntext_width = 45\n",
        "[ui.fonts]\npage_line_spacing = 0.8\n",
        "[editor]\nwrap = false\nline_numbers = \"absolute\"\ntext_width = 40\nfold_blocks = true\n"
            + "[ui.fonts]\neditor_scale = 2\neditor_line_spacing = 1\n"
      })
  void theLinesStayWhereTheyAre(String settings) {
    openVisit(settings);
    Map<String, Double> read = places();
    double line = fx(() -> words("scaffold").getLayoutBounds().getHeight());
    clickIn("kitchen", 0);
    awaitEditor();
    Map<String, Double> written = places();
    read.forEach((words, y) ->
        assertEquals(y, written.get(words), line, () -> words + ": " + read + written));
    type(KeyCode.ESCAPE);
    awaitRead();
    Map<String, Double> again = places();
    read.forEach((words, y) -> assertEquals(y, again.get(words), line, words));
  }

  private Map<String, Double> places() {
    return placesOf(
        List.of(
            VISIT,
            "The scaffold",
            "The light",
            "Observations",
            "The floor",
            "To check",
            "Way to the yard",
            "Height of",
            "Drain behind"));
  }

  private Map<String, Double> placesOf(List<String> all) {
    Map<String, Double> places = new LinkedHashMap<>();
    for (String words : all) {
      places.put(words, fx(() -> placeOf(words, 0).getY()));
    }
    return places;
  }

  @Test
  void foldedSectionsStayFolded() {
    openVisit("");
    HeadlessFx.click(scene, () -> sign(".page-triangle", "Observations"));
    HeadlessFx.awaitLayout(scene);
    assertFalse(isIn("The floor"));
    clickIn("Height of", 1);
    awaitEditor();
    assertFalse(isIn("The floor"));
    HeadlessFx.click(scene, () -> sign(".page-triangle", "Observations"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(isIn("The floor"));
    type(KeyCode.ESCAPE);
    awaitRead();
    assertTrue(isIn("The floor"));
    assertEquals(HOUSE, files.read(house));
  }

  // --- What is written ---------------------------------------------------------

  /** The same keys in the editor of each layout. */
  private enum Script {
    TYPING,
    NEXT_ITEM,
    CHECK,
    STATE,
    UNDO,
    TYPING_IN_A_JOINED_LINE,
    BACKSPACE_AT_A_JOIN,
    ENTER_IN_A_JOINED_LINE,
    CUT_OVER_A_JOIN,
    PASTE_OVER_A_JOIN
  }

  @ParameterizedTest
  @EnumSource(Script.class)
  void theSameKeysWriteTheSameBytes(Script script) {
    openVisit("");
    clickIn("Height of", 6);
    awaitEditor();
    play(script);
    String onPage = saved();
    closeWindow();
    files.edit(house, onPage, HOUSE);

    files.layout = Optional.of(Layout.PANES);
    open("", 1000);
    HeadlessFx.run(() ->
        workbench.edit(
            Passage.subtree(
                new SelectedEntry(
                    session
                        .stateProperty()
                        .get()
                        .content()
                        .outline(house)
                        .orElseThrow()
                        .entries()
                        .get(1)))));
    HeadlessFx.awaitLayout(scene);
    assertFalse(fx(() -> editor().isOnPage()));
    HeadlessFx.run(() -> editor().moveTo(editor().text().indexOf("Height of") + 6));
    play(script);
    assertEquals(saved(), onPage);
    assertFalse(onPage.equals(HOUSE));
  }

  private void play(Script script) {
    switch (script) {
      case TYPING -> write(" or *depth*, é");
      case NEXT_ITEM -> {
        HeadlessFx.run(() -> editor().moveTo(editor().text().indexOf(" of the rails") + 13));
        type(KeyCode.ENTER);
        write("Next");
      }
      case CHECK -> run(CommandId.TOGGLE_CHECKBOX);
      case STATE -> {
        HeadlessFx.run(() -> editor().moveTo(editor().text().indexOf("Observations")));
        run(CommandId.CYCLE_STATE);
      }
      case UNDO -> {
        write("abc");
        run(CommandId.TOGGLE_CHECKBOX);
        run(CommandId.UNDO);
      }
      case TYPING_IN_A_JOINED_LINE -> {
        moveTo("are there", 4);
        write("still, whatever the others say of it, and for a long time ");
      }
      case BACKSPACE_AT_A_JOIN -> {
        moveTo("are there", 0);
        type(KeyCode.BACK_SPACE);
        write(" ");
      }
      case ENTER_IN_A_JOINED_LINE -> {
        moveTo("See also", 0);
        type(KeyCode.ENTER);
        write("Next. ");
      }
      case CUT_OVER_A_JOIN -> selectOverTheJoin(KeyCode.X);
      case PASTE_OVER_A_JOIN -> {
        selectOverTheJoin(KeyCode.X);
        moveTo("The light", 0);
        press(KeyCode.V, false, true);
      }
    }
  }

  private void moveTo(String words, int column) {
    HeadlessFx.run(() -> editor().moveTo(editor().text().indexOf(words) + column));
    HeadlessFx.awaitLayout(scene);
  }

  private void selectOverTheJoin(KeyCode then) {
    moveTo("beams", 0);
    for (int i = 0; i < "beams\nare ".length(); i++) {
      press(KeyCode.RIGHT, true, false);
    }
    press(then, false, true);
  }

  private void press(KeyCode code, boolean shift, boolean shortcut) {
    boolean mac =
        new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.A, false, false, false, true)
            .isShortcutDown();
    HeadlessFx.run(() ->
        Event.fireEvent(
            scene.getFocusOwner(),
            new KeyEvent(
                KeyEvent.KEY_PRESSED,
                KeyEvent.CHAR_UNDEFINED,
                "",
                code,
                shift,
                shortcut && !mac,
                false,
                shortcut && mac)));
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private String saved() {
    run(CommandId.SAVE);
    HeadlessFx.waitUntil(
        "saved", () -> fx(() -> !workbench.notes().isBusy() && !workbench.notes().isUnsaved()));
    return files.read(house);
  }

  @Test
  void enterInAnItemGivesTheNextOneWithItsBox() {
    openVisit("");
    pencil();
    awaitEditor();
    int boxes =
        fx(() -> pane().lookupAll(".page-box").stream().filter(this::isVisible).toList()).size();
    type(KeyCode.ENTER);
    write("Keys");
    assertEquals(
        boxes + 1,
        fx(() -> pane().lookupAll(".page-box").stream().filter(this::isVisible).toList()).size());
    pause();
    awaitFile(HOUSE.replace("the garage\n", "the garage\n- [ ] Keys\n"));
  }

  @Test
  void aClickOnABoxChecksItAndCanBeUndone() {
    openVisit("");
    clickIn("The floor", 2);
    awaitEditor();
    HeadlessFx.click(scene, () -> sign(".page-box", "Height of the rails"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> editor().text()).contains("- [X] Height"));
    run(CommandId.UNDO);
    assertTrue(fx(() -> editor().text()).contains("- [ ] Height"));
  }

  // --- Paragraphs that are cut by hand ---------------------------------------------

  /** Invented: filled at 70 characters, as Emacs does. */
  private static final String FILLED =
      """
      #+title: House by the lake
      * House by the lake
      ** TODO Visit of the building site
      SCHEDULED: <2026-12-02 Wed 09:30-11:00>
      The scaffold is up on the south side, and the first beams of the roof
      are there. The carpenter comes back on Thursday with the long ones, if
      the road is dry by then; the crane cannot turn in the yard before the
      gravel is down, and nobody has said yet who will bring it.

      The windows of the first floor are *late*. The joiner speaks of two
      weeks, and means [[*Choose the tiles][three]]; until then the openings
      stay behind their plastic, which the wind of last night has torn on the
      side of the lake.
      One thing is good: the cellar is dry, \\\\
      and the pump has not run since the rain of November.
      *** Observations
      The floor of the kitchen is too low by the width of two fingers, so
      that the door to the garden would not open once the tiles are laid. The
      mason says that the plans are wrong, the architect that the mason has
      not read them; both will be there on Friday.
      *** To check
      - [ ] Height of the rails on the balcony, which the law wants higher
        than the ones of the drawing, and of those of the stairs that go
        down to the cellar
      - [ ] Drain behind the garage

      #+begin_quote
      The light comes from the lake in the morning, so the large window stays
      where it is, whatever the neighbours say of it, and whatever it costs
      to heat the room behind it.
      #+end_quote

      Last of all, the key: it is not to leave the site again, and whoever
      takes it writes his name on the board beside the door, with the hour.
      ** TODO Choose the tiles
      SCHEDULED: <2026-12-02 Wed 14:00>
      Grey ones.
      """;

  /** Words of the page that are in no other place, in its order. */
  private static final List<String> PLACES =
      List.of(
          "The scaffold",
          "nobody",
          "The windows",
          "One thing",
          "the pump",
          "Observations",
          "The floor",
          "architect",
          "To check",
          "Height of",
          "down to the",
          "Drain",
          "The light",
          "neighbours",
          "Last of all",
          "with the hour");

  private void openFilled(double width) {
    openFilled("", width);
  }

  private void openFilled(String settings, double width) {
    files.write("house.org", FILLED);
    open(settings, width);
    awaitPage();
    select(VISIT);
  }

  /** What each line of the page on the screen has, but for the marks that are not shown. */
  private List<String> drawnLines() {
    return fx(() ->
        pane().lookupAll(".page-body").stream()
            .filter(this::isVisible)
            .sorted(Comparator.comparingDouble(row -> row.localToScreen(0, 0).getY()))
            .map(row -> row instanceof TextFlow flow ? flow : (TextFlow) row.lookup(".page-flow"))
            .filter(flow -> flow.getHeight() > 0)
            .flatMap(flow -> linesOf(flow).stream())
            .toList());
  }

  private static List<String> linesOf(TextFlow flow) {
    StringBuilder text = new StringBuilder();
    StringBuilder hidden = new StringBuilder();
    for (Node node : flow.getChildren()) {
      if (node instanceof Text run && run.isManaged()) {
        text.append(run.getText());
        boolean away = run.getStyleClass().contains("page-hidden");
        hidden.append((away ? "x" : " ").repeat(run.getText().length()));
      }
    }
    List<String> lines = new ArrayList<>();
    flow.getLayoutInfo()
        .getTextLines(false)
        .forEach(line -> {
          StringBuilder shown = new StringBuilder();
          for (int at = line.start(); at < Math.min(line.end(), text.length()); at++) {
            if (hidden.charAt(at) == ' ') {
              shown.append(text.charAt(at));
            }
          }
          lines.add(shown.toString().strip());
        });
    return lines;
  }

  /** The preferences of the page are for both of its faces; those of the editor for neither. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "[ui.page]\nkeep_line_breaks = true\n",
        "[ui.page]\nkeep_line_breaks = true\ntext_width = 30\n",
        "[ui.page]\ntext_width = 30\n",
        "[ui.fonts]\npage_line_spacing = 0.8\n",
        "[ui.page]\nkeep_line_breaks = true\n[ui.fonts]\npage_line_spacing = 0.8\n",
        "[editor]\nwrap = false\nline_numbers = \"absolute\"\ntext_width = 40\nfold_blocks = true\n"
            + "[ui.fonts]\neditor_scale = 2\neditor_line_spacing = 1\n"
      })
  void theLinesAreThoseOfThePageToReadWithEveryPreference(String settings) {
    openFilled(settings, 1000);
    List<String> read = drawnLines();
    boolean kept = settings.contains("keep_line_breaks");
    assertEquals(
        kept && !settings.contains("text_width"),
        read.contains("are there. The carpenter comes back on Thursday with the long ones, if"));
    List<String> inSight = PLACES.stream().filter(this::isIn).toList();
    Map<String, Double> places = placesOf(inSight);
    clickIn("carpenter", 3);
    awaitEditor();
    assertEquals(FILLED.indexOf("carpenter") + 3, caret());
    List<String> lines = drawnLines();
    assertTrue(lines.size() > 10, lines.toString());
    // Of what is below the window, the editor draws nothing.
    assertEquals(read.subList(0, lines.size()), lines);
    Map<String, Double> written = placesOf(inSight.stream().filter(this::isIn).toList());
    written.forEach(
        (words, y) -> assertEquals(places.get(words), y, 3, () -> words + ": " + places + written));
    assertEquals(FILLED, files.read(house));
  }

  @ParameterizedTest
  @ValueSource(ints = {780, 850, 930, 1000})
  void aParagraphCutByHandHasTheLinesOfThePageToRead(int width) {
    openFilled(width);
    List<String> read = drawnLines();
    assertTrue(read.size() > 10, () -> read.toString());
    // Where no mark of the syntax is.
    clickIn("carpenter", 3);
    awaitEditor();
    assertEquals(FILLED.indexOf("carpenter") + 3, caret());
    assertEquals(read, drawnLines());
  }

  /** Invented: marks that go over the end of a line, and some next to it. */
  private static final String MARKED =
      """
      The joiner has *two men on the site
      until Friday*, and one of them /speaks/
      of the =rails of the
      balcony= as if they were his. See [[*Choose the tiles][the tiles that were
      chosen]] and [[*Choose the tiles][the others]]
      [[*Choose the tiles][by the window]], or https://example.org/tiles
      https://example.org/rails before <2026-12-09 Wed>
      <2026-12-10 Thu>, with the <<sample>> of \\alpha
      \\beta and the +old one+ that is _on the
      shelf_ of the cellar.
      - The door of the garage *opens to the
        yard*, says the plan, and the mason
        has [[*Choose the tiles][asked for a wall
        there]] since the first day of the work.
      """;

  /**
   * The face of the page is another one on each system, and any of them has a width at which the
   * last word of a line just fits. Charter is not here: see {@code Theme}.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "System",
        "Iowan Old Style",
        "PT Serif",
        "Georgia",
        "Cambria",
        "Noto Serif",
        "DejaVu Serif",
        "Liberation Serif",
        "Verdana"
      })
  void bothPagesBreakTheSameTextAlikeInEveryFaceAtEveryWidth(String face) throws IOException {
    assumeTrue(face.equals("System") || Font.getFamilies().contains(face), "not on this system");
    Path sheet = directory.resolve("face.css");
    Files.writeString(sheet, ".root { -fx-font-family: \"" + face + "\"; }");
    files.write("house.org", FILLED.replace("*** Observations\n", MARKED + "*** Observations\n"));
    open("[ui]\nuser_stylesheet = " + TestWorkspace.quoted(sheet) + "\n", 1000);
    awaitPage();
    select(VISIT);
    Map<Integer, List<String>> read = linesByWidth();
    assertTrue(Set.copyOf(read.values()).size() > 10, "the widths make a difference");
    clickIn("carpenter", 3);
    awaitEditor();
    Map<Integer, List<String>> written = linesByWidth();
    read.forEach((width, lines) -> assertEquals(lines, written.get(width), () -> "at " + width));
  }

  private Map<Integer, List<String>> linesByWidth() {
    Map<Integer, List<String>> lines = new LinkedHashMap<>();
    for (int width = 1000; width >= 760; width -= 3) {
      double wanted = width;
      HeadlessFx.run(() -> window.stage().setWidth(wanted));
      HeadlessFx.awaitLayout(scene);
      lines.put(width, drawnLines());
    }
    HeadlessFx.run(() -> window.stage().setWidth(1000));
    HeadlessFx.awaitLayout(scene);
    return lines;
  }

  @Test
  void enteringALongTextOfFilledParagraphsMovesNoLine() {
    openFilled(1000);
    List<String> inSight = PLACES.stream().filter(this::isIn).toList();
    assertTrue(inSight.size() >= 8, inSight.toString());
    Map<String, Double> read = placesOf(inSight);
    for (String words : List.of("carpenter", "gravel", "architect")) {
      clickIn(words, 2);
      awaitEditor();
      assertEquals(FILLED.indexOf(words) + 2, caret());
      Map<String, Double> written = placesOf(inSight);
      read.forEach((place, y) ->
          assertEquals(y, written.get(place), 3, () -> place + ": " + read + written));
      type(KeyCode.ESCAPE);
      awaitRead();
      Map<String, Double> again = placesOf(inSight);
      read.forEach((place, y) -> assertEquals(y, again.get(place), 3, place));
    }
    assertEquals(FILLED, files.read(house));
  }

  @Test
  void typingInAFilledParagraphKeepsTheOtherLinesOfTheFile() {
    openFilled(1000);
    clickIn("the long ones", 4);
    awaitEditor();
    write("really very ");
    pause();
    awaitFile(FILLED.replace("the long ones", "the really very long ones"));
  }

  @Test
  void imagesOfFilledParagraphs() {
    openFilled(1000);
    Snapshots.save("page-filled-read", scene);
    clickIn("carpenter", 3);
    awaitEditor();
    Snapshots.save("page-filled-written", scene);
    clickIn("three", 1);
    Snapshots.save("page-filled-written-marks", scene);
  }

  @Test
  void imagesOfAParagraphThatKeepsItsLines() {
    openFilled("[ui.page]\nkeep_line_breaks = true\n", 1000);
    Snapshots.save("page-kept-read", scene);
    clickIn("carpenter", 3);
    awaitEditor();
    Snapshots.save("page-kept-written", scene);
  }

  // --- Saving --------------------------------------------------------------------

  @Test
  void aPauseSavesAndTheCaretStays() {
    openVisit("");
    clickIn("kitchen", 7);
    awaitEditor();
    write("s");
    assertEquals("Modified", status());
    int caret = caret();
    double y = fx(() -> editor().caretY());
    // The pause itself, without help.
    awaitFile(HOUSE.replace("kitchen", "kitchens"));
    assertEquals("Saved", status());
    assertEquals(caret, caret());
    assertEquals(y, fx(() -> editor().caretY()), 1);
    write("!");
    pause();
    awaitFile(HOUSE.replace("kitchen", "kitchens!"));
  }

  @Test
  void leavingTheTextForAnotherPartOfTheWindowSaves() {
    openVisit("");
    clickIn("kitchen", 7);
    awaitEditor();
    write("s");
    HeadlessFx.run(() -> page().days().requestFocus());
    awaitFile(HOUSE.replace("kitchen", "kitchens"));
    assertTrue(fx(() -> pane().isEditor()));
  }

  @Test
  void aDryRunSavesNothingAndSaysSo() {
    openVisit("[safety]\ndry_run = true\n");
    clickIn("kitchen", 7);
    awaitEditor();
    write("s");
    pause();
    HeadlessFx.awaitLayout(scene);
    assertTrue(status().startsWith("Not saved: "), status());
    assertEquals(HOUSE, files.read(house));
    assertTrue(fx(() -> editor().text()).contains("kitchens"));
  }

  @Test
  void aTextThatIsComposedIsNotSaved() {
    openVisit("");
    clickIn("kitchen", 7);
    awaitEditor();
    write("s");
    HeadlessFx.run(() ->
        Event.fireEvent(
            scene.getFocusOwner(),
            new InputMethodEvent(
                InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                List.of(new InputMethodTextRun("^", InputMethodHighlight.UNSELECTED_RAW)),
                "",
                1)));
    assertTrue(fx(() -> editor().isComposing()));
    pause();
    assertFalse(workbench.notes().isBusy());
    assertEquals(HOUSE, files.read(house));
  }

  @Test
  void aRefusedTextIsToldAndNotTriedAgain() {
    openVisit("");
    pencil();
    awaitEditor();
    type(KeyCode.ENTER);
    // The empty item ends the list.
    type(KeyCode.ENTER);
    write("* Out of the entry");
    pause();
    HeadlessFx.waitUntil("refused", () -> status().startsWith("Not saved: "));
    assertTrue(fx(() -> editor().isRefused()));
    write("!");
    pause();
    assertFalse(workbench.notes().isBusy(), "tried again");
    assertEquals(HOUSE, files.read(house));
    assertTrue(fx(() -> editor().text()).contains("\n* Out of the entry!"));
  }

  @Test
  void aConflictIsToldAndLosesNothing() {
    openVisit("");
    clickIn("kitchen", 7);
    awaitEditor();
    write("s");
    files.edit(house, "Way to the yard", "Way to the gate");
    files.refresh(session, house);
    HeadlessFx.waitUntil("conflict", () -> status().startsWith("Not saved: "));
    pause();
    assertTrue(files.read(house).contains("Way to the gate"));
    assertFalse(files.read(house).contains("kitchens"));
    assertTrue(fx(() -> editor().text()).contains("kitchens"));
    String told = messages.text("note-editor.conflict.title");
    assertTrue(
        fx(() ->
            NoteWindow.all(pane())
                .anyMatch(node ->
                    node instanceof Label label
                        && isVisible(label)
                        && label.getText().equals(told))));
  }

  // --- Looks ---------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) {
    messages = Messages.load(language);
    openVisit("");
    String end = "-" + language.name().toLowerCase(Locale.ROOT);
    Snapshots.save("page-read" + end, scene);
    clickIn("Height of", 9);
    awaitEditor();
    Snapshots.save("page-written-item" + end, scene);
    clickIn("Observations", 4);
    Snapshots.save("page-written-heading" + end, scene);
    clickIn("See also", 4);
    Snapshots.save("page-written-link" + end, scene);
  }

  @Test
  void thePageHasItsNamesAndItsContrastWhileItIsWritten() {
    AccessibilityAudit audit = new AccessibilityAudit();
    openVisit("");
    clickIn("See also", 4);
    awaitEditor();
    HeadlessFx.run(() -> {
      audit.readNames("page that is written", scene.getRoot());
      audit.readSizes("page that is written", scene.getRoot());
    });
    audit.measure("page that is written", scene, scene::getRoot);
    AccessibilityBaseline.check("page-writing", audit);
  }
}
