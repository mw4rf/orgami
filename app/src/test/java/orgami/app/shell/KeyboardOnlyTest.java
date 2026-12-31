package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListView;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.PickResult;
import javafx.scene.robot.Robot;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.controls.NoteSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.platform.OperatingSystem;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;

/**
 * What the milestones promise, done with keys alone: after the window has opened, nothing here
 * touches a node or runs a command. Whether the Tab key goes everywhere is for {@link
 * AccessibilityTest}; the moves in the calendar are those of {@code TimeGridMoveTest}.
 */
@ExtendWith(HeadlessFx.class)
class KeyboardOnlyTest {
  private static final String TASKS = "* TODO Walk\n* TODO Read\n";
  private static final String TEMPLATE =
      """
      [[capture.template]]
      name = "Errand"
      key = "e"
      target = { file = "a.org" }
      keyword = "TODO"
      """;

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private EntryWindow window;

  @BeforeEach
  void open() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = LocalDate.of(2024, 2, 29);
    if (!settings().isEmpty()) {
      files.layout = Optional.empty();
    }
    window = EntryWindow.of(files, messages, TASKS, TEMPLATE + settings());
    HeadlessFx.run(() -> window.scene.getRoot().requestFocus());
  }

  @AfterEach
  void close() {
    files.close();
  }

  /** Further preferences. */
  String settings() {
    return "";
  }

  /** Goes to the list of the sidebar. */
  void toSidebar() {
    tabTo("sidebar-list");
  }

  /** Where the keyboard is after a file is chosen in the sidebar. */
  String afterChoice() {
    return "sidebar-list";
  }

  // --- Support ---------------------------------------------------------------

  private void keys(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(window.scene);
    }
  }

  private void shortcut(boolean shift, KeyCode key) {
    if (!shift) {
      HeadlessFx.typeShortcut(key);
    } else {
      HeadlessFx.run(() -> {
        Robot robot = new Robot();
        robot.keyPress(KeyCode.SHIFT);
        KeyEvent control =
            new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, true, false, false);
        KeyCode modifier = control.isShortcutDown() ? KeyCode.CONTROL : KeyCode.COMMAND;
        robot.keyPress(modifier);
        robot.keyType(key);
        robot.keyRelease(modifier);
        robot.keyRelease(KeyCode.SHIFT);
      });
    }
    HeadlessFx.awaitLayout(window.scene);
  }

  /** Types a text where the keyboard is, letter by letter. */
  private void write(String text) {
    HeadlessFx.run(() ->
        text.codePoints()
            .forEach(c -> {
              // The editor waits for the key before its character.
              fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED);
              fire(KeyEvent.KEY_TYPED, Character.toString(c));
            }));
    HeadlessFx.awaitLayout(window.scene);
  }

  private void fire(EventType<KeyEvent> type, String character) {
    focus()
        .fireEvent(
            new KeyEvent(type, character, "", KeyCode.UNDEFINED, false, false, false, false));
  }

  private Node focus() {
    return fx(() -> window.scene.getFocusOwner());
  }

  private boolean isIn(String styleClass) {
    return fx(() ->
        Stream.iterate(window.scene.getFocusOwner(), node -> node != null, Node::getParent)
            .anyMatch(node -> node.getStyleClass().contains(styleClass)));
  }

  void tabTo(String styleClass) {
    for (int i = 0; i < 40 && !isIn(styleClass); i++) {
      keys(KeyCode.TAB);
    }
    assertTrue(isIn(styleClass), "the Tab key reaches " + styleClass);
  }

  private void awaitText(String text) {
    HeadlessFx.waitUntil("file", () -> files.read(window.file).equals(text));
    HeadlessFx.waitUntil("rows", () -> !window.rows().isEmpty());
    HeadlessFx.awaitLayout(window.scene);
  }

  /** Runs a command by its name. */
  void palette(CommandId id) {
    shortcut(false, KeyCode.K);
    assertTrue(isIn("palette"));
    write(messages.text(id.messageKey()));
    keys(KeyCode.ENTER);
  }

  private void selectFirst() {
    tabTo("agenda-list");
    keys(KeyCode.HOME);
    HeadlessFx.waitUntil(
        "selection", () -> window.workbench.selectedEntriesProperty().get().size() == 1);
  }

  // --- What is done without a pointer ---------------------------------------------

  @Test
  void aFileIsOpenedFromTheSidebar() {
    toSidebar();
    ListView<?> list = (ListView<?>) window.scene.lookup(".sidebar-list");
    keys(KeyCode.HOME);
    // The right key opens a group and leaves the others alone.
    for (int i = 0; i < 40 && !(fx(() -> chosen(list)) instanceof SidebarItem.OrgFile); i++) {
      keys(KeyCode.DOWN, KeyCode.RIGHT);
    }
    keys(KeyCode.ENTER);
    HeadlessFx.waitUntil("outline", () -> window.workbench.outline().node().getScene() != null);
    HeadlessFx.awaitLayout(window.scene);
    assertTrue(isIn(afterChoice()), "the keyboard is in " + afterChoice());
  }

  private static Object chosen(ListView<?> list) {
    return list.getSelectionModel().getSelectedItem() instanceof Row row ? row.key() : null;
  }

  @Test
  void aTaskIsFinishedAndOpenedAgain() {
    selectFirst();
    shortcut(false, KeyCode.ENTER);
    awaitText("* DONE Walk\n* TODO Read\n");
    assertTrue(isIn("agenda-list"), "the keyboard stays in the list");
    HeadlessFx.waitUntil(
        "undo", () -> !window.window.commands().get(CommandId.UNDO).disabled().get());
    shortcut(false, KeyCode.Z);
    awaitText(TASKS);
  }

  @Test
  void aTagIsAdded() {
    selectFirst();
    shortcut(true, KeyCode.T);
    HeadlessFx.waitUntil("field", () -> isIn("text-field"));
    write("garden");
    keys(KeyCode.ENTER);
    HeadlessFx.waitUntil("file", () -> files.read(window.file).contains(":garden:"));
    HeadlessFx.awaitLayout(window.scene);
    assertTrue(focus() != null && focus() != window.scene.getRoot(), "the keyboard is not lost");
  }

  @Test
  void anEntryIsCaptured() {
    selectFirst();
    shortcut(false, KeyCode.N);
    HeadlessFx.waitUntil("sheet", () -> window.sheet().isPresent());
    keys(KeyCode.E);
    write("Shop");
    shortcut(false, KeyCode.ENTER);
    awaitText("* TODO Shop\n" + TASKS);
    HeadlessFx.waitUntil("closed", () -> window.sheet().isEmpty());
    assertTrue(isIn("agenda-list"), "the keyboard is back in the list");
  }

  /**
   * On Windows the system asks for the menu, which the platform of these tests does not do: there
   * the test asks in its place. Elsewhere the window does.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theMenuKeyOpensTheMenuOfTheRow(boolean functionKey) {
    selectFirst();
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      if (functionKey) {
        robot.keyPress(KeyCode.SHIFT);
        robot.keyType(KeyCode.F10);
        robot.keyRelease(KeyCode.SHIFT);
      } else {
        robot.keyType(KeyCode.CONTEXT_MENU);
      }
      askAsWindowsDoes();
    });
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
    ContextMenu menu = fx(() -> menu().orElseThrow());
    assertTrue(fx(() -> menu.getItems().stream().anyMatch(item -> "DONE".equals(item.getText()))));
    HeadlessFx.run(menu::hide);
    assertTrue(isIn("agenda-list"), "the keyboard is back in the list");
  }

  private void askAsWindowsDoes() {
    if (OperatingSystem.current() == OperatingSystem.WINDOWS) {
      Node owner = window.scene.getFocusOwner();
      owner.fireEvent(
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              0,
              0,
              0,
              0,
              true,
              new PickResult(owner, 0, 0)));
    }
  }

  /** With Alt it is the menu of the list, although an entry is selected. */
  @Test
  void theListHasItsOwnMenuOnTheKeyboard() {
    selectFirst();
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.ALT);
      robot.keyPress(KeyCode.SHIFT);
      robot.keyType(KeyCode.F10);
      robot.keyRelease(KeyCode.SHIFT);
      robot.keyRelease(KeyCode.ALT);
    });
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
    ContextMenu menu = fx(() -> menu().orElseThrow());
    String title = messages.text("sort.title");
    assertTrue(fx(() -> menu.getItems().stream().anyMatch(item -> title.equals(item.getText()))));
    HeadlessFx.run(menu::hide);
    assertTrue(isIn("agenda-list"), "the keyboard is back in the list");
    assertEquals(1, fx(() -> window.workbench.selectedEntriesProperty().get().size()));
  }

  private static Optional<ContextMenu> menu() {
    return Window.getWindows().stream()
        .filter(shown -> shown instanceof ContextMenu && shown.isShowing())
        .map(ContextMenu.class::cast)
        .findFirst();
  }

  /** The same in a view, in the outline of a file and in what a search has found. */
  @ParameterizedTest
  @ValueSource(strings = {"view", "outline", "search"})
  void theReturnKeyOpensTheEntry(String place) {
    switch (place) {
      case "outline" -> aFileIsOpenedFromTheSidebar();
      case "search" -> {
        shortcut(false, KeyCode.F);
        write("Walk");
        HeadlessFx.waitUntil("found", () -> window.scene.lookup(".search-results") != null);
        HeadlessFx.awaitLayout(window.scene);
      }
      default -> {}
    }
    selectFirst();
    keys(KeyCode.ENTER);
    HeadlessFx.waitUntil("editor", () -> isIn("org-editor"));
  }

  @Test
  void aDayIsChosenInTheMonth() {
    selectFirst();
    shortcut(true, KeyCode.S);
    HeadlessFx.waitUntil("popover", () -> isIn("date-popover"));
    tabTo("month-header");
    tabTo("month-days");
    keys(KeyCode.RIGHT, KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "file", () -> files.read(window.file).contains("SCHEDULED: <2024-03-01 Fri>"));
    HeadlessFx.waitUntil("list", () -> isIn("agenda-list"));
  }

  /** The keyboard goes round in a sheet, and what has the focus shows it. */
  @Test
  void theFocusIsSeenAllAroundASheet() {
    selectFirst();
    palette(CommandId.DELETE_ENTRY);
    HeadlessFx.waitUntil("sheet", () -> window.sheet().isPresent());
    for (int i = 0; i < 5; i++) {
      keys(KeyCode.TAB);
      assertTrue(isIn("sheet"));
      assertTrue(focus().isFocusVisible(), "stop " + i);
    }
  }

  /** What has no shortcut has a name in the palette. */
  @Test
  void aCommandWithoutShortcutIsRunFromThePalette() {
    selectFirst();
    palette(CommandId.ADD_NOTE);
    HeadlessFx.waitUntil(
        "note", () -> window.sheet().filter(NoteSheet.class::isInstance).isPresent());
    HeadlessFx.awaitLayout(window.scene);
    write("Rain");
    shortcut(false, KeyCode.ENTER);
    HeadlessFx.waitUntil("file", () -> files.read(window.file).contains("Rain"));
    HeadlessFx.waitUntil("closed", () -> window.sheet().isEmpty());
    assertTrue(isIn("agenda-list"), "the keyboard is back in the list");
  }

  @Test
  void everyCommandIsInThePalette() {
    List<String> titles =
        fx(() -> window.window.paletteItems().stream().map(item -> item.title()).toList());
    for (CommandId id : CommandId.values()) {
      var command = window.window.commands().get(id);
      if (fx(() -> command.present().get())) {
        assertTrue(titles.contains(fx(command::title)), id.action());
      }
    }
  }

  @Test
  void aNoteIsWrittenAndSavedInTheEditor() {
    selectFirst();
    shortcut(false, KeyCode.E);
    HeadlessFx.waitUntil("editor", () -> isIn("org-editor"));
    write("Far.");
    shortcut(false, KeyCode.S);
    awaitText("* TODO Walk\nFar.\n* TODO Read\n");
    HeadlessFx.waitUntil("saved", () -> !window.workbench.notes().editor().isModified());
    keys(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("list", () -> isIn("agenda-list"));
    assertFalse(isIn("org-editor"));
    assertEquals(1, fx(() -> window.workbench.selectedEntriesProperty().get().size()));
  }
}
