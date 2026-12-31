package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.NoteWindow.fx;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import javafx.scene.shape.MoveTo;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalPage;
import orgami.app.journal.PagePane;
import orgami.app.journal.PageSubject;
import orgami.app.note.CompletionSource.Suggestion;
import orgami.app.note.LinkSheet;
import orgami.app.note.OrgEditor;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.IconButtons;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;

/**
 * What helps to write in a page: the list under a link that is typed, and the buttons at its top.
 */
@ExtendWith(HeadlessFx.class)
class PageAidsTest {
  private static final String VISIT = "Visit of the building site";

  /** Invented. */
  private static final String HOUSE =
      """
      #+title: House by the lake
      * House by the lake
      ** TODO Visit of the building site
      SCHEDULED: <2026-12-02 Wed 09:30-11:00>
      The scaffold is up on the south side.

      Ask about the rails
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
    files.write("days/2026-12-02.org", "#+title: 2026-12-02\nFrozen ground.\n");
    files.write("notes/plan.org", "#+title: Plan of the lake room\n* Windows\n* Floor\n");
    files.write("notes/tiles.org", "#+title: Tiles that were ordered\n* Grey ones\n");
    files.write(
        "notes/suppliers/long.org",
        "#+title: Everything that the suppliers of the kitchen have promised so far\n"
            + "* Delivery of the worktop and of the two sinks\n");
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
    HeadlessFx.show(window.stage(), width, 700);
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
    // A selected line keeps the note of the day; Enter opens its page (M14-T08).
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

  @SuppressWarnings("unchecked")
  private ListView<Suggestion> list() {
    return (ListView<Suggestion>) scene.getRoot().lookup(".completion-rows");
  }

  private void awaitList(int rows) {
    HeadlessFx.waitUntil("list", () -> list() != null && list().getItems().size() == rows);
    HeadlessFx.awaitLayout(scene);
  }

  private void openAtTheRails(String settings, double width) {
    open(settings, width);
    awaitPage();
    select(VISIT);
    clickIn("Ask about the rails", 5);
    awaitEditor();
    HeadlessFx.run(() ->
        editor()
            .moveTo(
                editor().text().indexOf("Ask about the rails") + "Ask about the rails".length()));
    HeadlessFx.awaitLayout(scene);
  }

  private Node bar() {
    return pane().lookup(".writing-bar");
  }

  private Button tool(CommandId id) {
    return bar().lookupAll(".icon-button").stream()
        .map(Button.class::cast)
        .filter(button -> button.getText().equals(window.commands().get(id).title()))
        .findFirst()
        .orElseThrow();
  }

  /** What the command of the menu writes for the same choice. */
  private String written(CommandId command, String typed) {
    openAtTheRails("[ids]\nlink_with_id = false\n", 1000);
    HeadlessFx.run(window.commands().get(command)::run);
    HeadlessFx.waitUntil("sheet", () -> scene.lookup(".link-sheet") instanceof LinkSheet);
    LinkSheet sheet = fx(() -> (LinkSheet) scene.lookup(".link-sheet"));
    HeadlessFx.run(() -> sheet.field().setText(typed));
    HeadlessFx.waitUntil("places", () -> !sheet.isSearching());
    HeadlessFx.run(sheet::requestFocus);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("link", () -> editor().text().contains("]["));
    pause();
    HeadlessFx.waitUntil("saved", () -> files.read(house).contains("]["));
    String text = files.read(house);
    closeWindow();
    files.edit(house, text, HOUSE);
    return text;
  }

  @ParameterizedTest
  @CsvSource({"LINK_TO_NOTE,tiles", "INSERT_LINK,*grey"})
  void theListWritesOnAPageWhatTheCommandDoes(CommandId command, String typed) {
    String expected = written(command, typed);
    openAtTheRails("[ids]\nlink_with_id = false\n", 1000);
    write("[[" + typed);
    awaitList(1);
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("link", () -> editor().text().contains("]["));
    pause();
    awaitFile(expected);
    assertTrue(fx(() -> pane().isEditor()));
  }

  @Test
  void escapeClosesTheListThenThePage() {
    openAtTheRails("", 1000);
    write(" [[");
    HeadlessFx.waitUntil("list", () -> list() != null);
    type(KeyCode.ESCAPE);
    assertNull(fx(this::list));
    assertTrue(fx(() -> pane().isEditor()));
    assertTrue(fx(() -> editor().text()).contains("rails [["));
    type(KeyCode.ESCAPE);
    awaitRead();
  }

  /** What the end of the pause in typing does. */
  private void pause() {
    HeadlessFx.run(workbench.notes()::saveByItself);
  }

  private void awaitFile(String text) {
    HeadlessFx.waitUntil("written", () -> files.read(house).equals(text));
    HeadlessFx.waitUntil("saved", () -> !workbench.notes().isBusy());
  }

  // --- The bar ---------------------------------------------------------------

  @Test
  void theBarIsThereWhileThePageIsWrittenAndMovesNothing() {
    open("", 1000);
    awaitPage();
    select(VISIT);
    double before = fx(() -> placeOf("The scaffold", 0).getY());
    assertNull(fx(this::bar));
    clickIn("The scaffold", 4);
    awaitEditor();
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> isVisible(bar())));
    assertEquals(before, fx(() -> placeOf("The scaffold", 0).getY()), 1);
    assertEquals(7, IconButtons.check(fx(this::bar)).size());
    for (ButtonBase button : IconButtons.check(fx(this::bar))) {
      assertFalse(fx(() -> button.getAccessibleText()).isBlank());
      assertTrue(fx(() -> button.getTooltip().getText()).startsWith(button.getText()));
    }
    HeadlessFx.run(page()::requestFocus);
    HeadlessFx.waitUntil("hidden", () -> bar() == null || !isVisible(bar()));
  }

  @Test
  void aClickRunsTheCommandAndLeavesTheKeyboardToTheText() {
    openAtTheRails("", 1000);
    List<Boolean> focus = new ArrayList<>();
    HeadlessFx.run(() -> editor().focusedProperty().addListener((_, _, now) -> focus.add(now)));
    HeadlessFx.click(scene, () -> tool(CommandId.INSERT_TIME));
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> editor().text()).contains("Ask about the rails09:40"));
    assertEquals(List.of(), focus);
    write("!");
    assertTrue(fx(() -> editor().text()).contains("rails09:40!"));
    HeadlessFx.click(scene, () -> tool(CommandId.TOGGLE_ITEM));
    assertTrue(fx(() -> editor().text()).contains("\n- Ask about"));
    HeadlessFx.click(scene, () -> tool(CommandId.MAKE_TASK));
    assertTrue(fx(() -> editor().text()).contains("* TODO Ask about"));
    HeadlessFx.click(scene, () -> tool(CommandId.TOGGLE_HEADING));
    assertFalse(fx(() -> editor().text()).contains("* TODO Ask about"));
    HeadlessFx.click(scene, () -> tool(CommandId.INSERT_LINK));
    HeadlessFx.waitUntil("sheet", () -> scene.lookup(".link-sheet") != null);
  }

  @Test
  void theKeyboardReachesTheBarAndComesBack() {
    openAtTheRails("", 1000);
    String text = fx(() -> editor().text());
    controlTab();
    HeadlessFx.awaitLayout(scene);
    assertEquals(fx(() -> tool(CommandId.MAKE_TASK)), fx(scene::getFocusOwner));
    assertTrue(fx(() -> isVisible(bar())));
    type(KeyCode.TAB);
    assertEquals(fx(() -> tool(CommandId.MAKE_CHECKBOX)), fx(scene::getFocusOwner));
    type(KeyCode.ESCAPE);
    assertTrue(fx(() -> editor().focusedProperty().get()));
    assertTrue(fx(() -> pane().isEditor()));
    assertEquals(text, fx(() -> editor().text()));
    controlTab();
    HeadlessFx.run(tool(CommandId.INSERT_TIME)::requestFocus);
    type(KeyCode.SPACE);
    assertTrue(fx(() -> editor().text()).contains("Ask about the rails09:40"));
    assertTrue(fx(() -> editor().focusedProperty().get()));
  }

  private void controlTab() {
    HeadlessFx.run(() ->
        Event.fireEvent(
            scene.getFocusOwner(),
            new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.TAB, false, true, false, false)));
  }

  @Test
  void theBarIsBesideTheModeOfTheKeys() {
    openAtTheRails("[editor]\nkeymap = \"vim\"\n", 1000);
    HeadlessFx.awaitLayout(scene);
    fx(() -> {
      Node mode =
          scene.getRoot().lookupAll(".mode-indicator").stream()
              .filter(this::isVisible)
              .findFirst()
              .orElseThrow();
      Node last = tool(CommandId.INSERT_TIME);
      assertTrue(
          last.localToScene(last.getLayoutBounds()).getMaxX()
              <= mode.localToScene(mode.getLayoutBounds()).getMinX());
      return null;
    });
    Snapshots.save("page-bar-vim", scene);
  }

  // --- Looks -----------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) {
    messages = Messages.load(language);
    String end = "-" + language.name().toLowerCase(Locale.ROOT);
    openAtTheRails("", 1000);
    Snapshots.save("page-bar" + end, scene);
    write(" [[");
    HeadlessFx.waitUntil("list", () -> list() != null);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("page-completion" + end, scene);
    write("*");
    HeadlessFx.waitUntil(
        "headings",
        () ->
            list() != null
                && list().getItems().stream().anyMatch(one -> one.label().equals("Grey ones")));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("page-completion-headings" + end, scene);
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void imagesOfDays(Language language) {
    messages = Messages.load(language);
    String end = "-" + language.name().toLowerCase(Locale.ROOT);
    openAtTheRails("", 1000);
    write(language == Language.FRENCH ? " [[demain" : " [[tomorrow");
    awaitList(1);
    Snapshots.save("page-completion-day" + end, scene);
  }

  @Test
  void theBoxOfTheBarMakesABoxThenChecksIt() {
    openAtTheRails("", 1000);
    HeadlessFx.click(scene, () -> tool(CommandId.MAKE_CHECKBOX));
    assertTrue(fx(() -> editor().text()).contains("\n- [ ] Ask about the rails"));
    write("!");
    HeadlessFx.click(scene, () -> tool(CommandId.MAKE_CHECKBOX));
    assertTrue(fx(() -> editor().text()).contains("\n- [X] Ask about the rails!"));
  }

  @Test
  void imagesInANarrowWindow() {
    openAtTheRails("", 760);
    Snapshots.save("page-bar-760", scene);
    write(" [[");
    HeadlessFx.waitUntil("list", () -> list() != null);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("page-completion-760", scene);
  }

  @Test
  void theListAndTheBarHaveTheirNamesAndTheirContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    openAtTheRails("", 1000);
    write(" [[");
    HeadlessFx.waitUntil("list", () -> list() != null);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      audit.readNames("page with a list of links", scene.getRoot());
      audit.readSizes("page with a list of links", scene.getRoot());
    });
    audit.measure("page with a list of links", scene, scene::getRoot);
    AccessibilityBaseline.check("page-aids", audit);
  }
}
