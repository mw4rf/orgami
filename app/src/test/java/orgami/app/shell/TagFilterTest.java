package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.command.CommandId;
import orgami.app.editor.KeyStroke.Modifier;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.model.TagFilter;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;

/** The tags of the sidebar as a tree, and the entries that they leave in the list. */
@ExtendWith(HeadlessFx.class)
class TagFilterTest {
  private static final String TEXT =
      """
      #+TAGS: [ work : lab office ]
      * One :work:
      * Two :lab:
      * Three :office:home:
      * Four :home:
      * Five
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow window;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    window = new NoteWindow(files, TEXT, "");
  }

  @AfterEach
  void close() {
    window.close();
    files.close();
  }

  /** Returns the lines of the tags in sight, with what they are under. */
  private List<String> tags() {
    return NoteWindow.fx(() ->
        window.workbench.sidebar().rows().stream()
            .filter(row -> row.key() instanceof SidebarItem.Tag)
            .map(row -> "  ".repeat(row.depth()) + row.label())
            .toList());
  }

  private ListView<?> sidebar() {
    return NoteWindow.fx(() -> (ListView<?>) window.scene.lookup(".sidebar-list"));
  }

  private Node line(String tag) {
    return NoteWindow.fx(() -> {
      ListView<?> list = sidebar();
      List<Row> rows = window.workbench.sidebar().rows();
      int at = 0;
      while (!(rows.get(at).key() instanceof SidebarItem.Tag(String name, _) && name.equals(tag))) {
        at++;
      }
      int index = at;
      list.scrollTo(index);
      list.layout();
      return list.lookupAll(".sidebar-row").stream()
          .filter(node -> node instanceof ListCell<?> cell && cell.getIndex() == index)
          .findFirst()
          .orElseThrow();
    });
  }

  private void click(String tag) {
    HeadlessFx.click(window.scene, () -> line(tag));
    HeadlessFx.awaitLayout(window.scene);
  }

  private List<String> shown() {
    return NoteWindow.fx(() ->
        window.list().listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(item -> ((EntryRow) item).plainTitle())
            .toList());
  }

  private void await(String... titles) {
    HeadlessFx.waitUntil("list", () -> shown().equals(List.of(titles)));
    HeadlessFx.awaitLayout(window.scene);
  }

  @Test
  void aGroupIsOpenedByItsArrowAndChosenByTheRestOfItsLine() {
    assertEquals(List.of("home", "work"), tags());

    HeadlessFx.click(window.scene, () -> line("work").lookup(".icon"));
    HeadlessFx.waitUntil("open", () -> tags().equals(List.of("home", "work", "  lab", "  office")));
    await("One", "Two", "Three", "Four", "Five");
    assertEquals(Set.of("tag:work"), NoteWindow.fx(() -> window.window.state().sidebarGroups()));

    click("work");
    await("One", "Two", "Three");
    assertEquals(4, tags().size());
    click("work");
    await("One", "Two", "Three", "Four", "Five");
  }

  @Test
  void theKeysOpenAndChooseAGroup() {
    HeadlessFx.run(() -> {
      sidebar().requestFocus();
      sidebar().getSelectionModel().select(((ListCell<?>) line("work")).getIndex());
    });
    HeadlessFx.type(KeyCode.RIGHT, KeyCode.DOWN, KeyCode.ENTER);
    await("Two");
    assertTrue(NoteWindow.fx(() -> line("lab").getAccessibleText()).endsWith("shown"));

    HeadlessFx.type(KeyCode.SPACE, KeyCode.LEFT, KeyCode.SPACE);
    await("One", "Two", "Three");
    HeadlessFx.type(KeyCode.LEFT);
    HeadlessFx.waitUntil("closed", () -> tags().size() == 2);
    // The first press went to the group, as the line of a tag has nothing to close.
    await("One", "Two", "Three");
  }

  // --- All, any and without --------------------------------------------------

  private void clickWith(Modifier held, String tag) {
    HeadlessFx.click(window.scene, held, () -> line(tag));
    HeadlessFx.awaitLayout(window.scene);
  }

  private String words() {
    return NoteWindow.fx(() -> {
      Node line = window.scene.lookup(".filter-line");
      return line.isVisible() ? ((Label) line.lookup(".label")).getText() : "";
    });
  }

  private ContextMenu menu(int index) {
    HeadlessFx.run(() -> {
      sidebar().requestFocus();
      sidebar().getSelectionModel().select(index);
      sidebar()
          .fireEvent(
              new ContextMenuEvent(
                  ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, true, null));
    });
    return NoteWindow.fx(() ->
        (ContextMenu)
            Window.getWindows().stream()
                .filter(one -> one instanceof ContextMenu && one.isShowing())
                .findFirst()
                .orElseThrow());
  }

  private void choose(ContextMenu menu, String text) {
    HeadlessFx.run(() -> {
      menu.getItems().stream()
          .filter(item -> text.equals(item.getText()) && !item.isDisable())
          .findFirst()
          .orElseThrow()
          .fire();
      menu.hide();
    });
    HeadlessFx.awaitLayout(window.scene);
  }

  private int indexOf(String tag) {
    return ((ListCell<?>) line(tag)).getIndex();
  }

  @Test
  void theKeysHeldWithAClickAddATagOrLeaveItOut() {
    click("work");
    await("One", "Two", "Three");
    assertEquals("Tags: work", words());

    clickWith(Modifier.SHORTCUT, "home");
    await("Three");
    assertEquals("Tags: home and work", words());
    assertTrue(NoteWindow.fx(() -> window.says(" · home and work")));

    clickWith(Modifier.ALT, "home");
    await("One", "Two");
    assertEquals("Tags: work, without home", words());
    Node home = line("home");
    assertTrue(NoteWindow.fx(home::getAccessibleText).endsWith("left out"));
    assertTrue(NoteWindow.fx(() -> NoteWindow.isInSight(home.lookup(".mark-left-out"))));
    assertFalse(NoteWindow.fx(() -> NoteWindow.isInSight(home.lookup(".mark-chosen"))));
    assertTrue(NoteWindow.fx(() -> NoteWindow.isInSight(line("work").lookup(".mark-chosen"))));
    Snapshots.save("filter-by-tags", window.scene);

    clickWith(Modifier.ALT, "home");
    clickWith(Modifier.SHORTCUT, "home");
    clickWith(Modifier.SHORTCUT, "work");
    await("Three", "Four");
    // A click alone takes that tag alone, then none.
    clickWith(Modifier.SHORTCUT, "work");
    click("home");
    await("Three", "Four");
    click("home");
    await("One", "Two", "Three", "Four", "Five");
    assertEquals("", words());
  }

  /** What counts is the tag and the keys under the button when it went down. */
  @ParameterizedTest
  @CsvSource({"SHORTCUT, true", "ALT, false"})
  void theFilesAreReadWhileTheButtonIsDown(Modifier held, boolean added) {
    HeadlessFx.run(() -> HeadlessFx.fireHeld(line("home"), MouseEvent.MOUSE_PRESSED, Set.of(held)));
    int before = indexOf("home");
    // Lines come above it, and it is in a group now.
    files.write("b.org", "#+TAGS: [ all : home ]\n* Six :above:\n");
    files.refresh(window.session, files.root().resolve("b.org"));
    HeadlessFx.waitUntil("group", () -> tags().equals(List.of("above", "all", "work")));
    HeadlessFx.run(() -> {
      ListCell<?> all = (ListCell<?>) line("all");
      assertNotEquals(before, all.getIndex());
      HeadlessFx.fireHeld(line("above"), MouseEvent.MOUSE_CLICKED, Set.of());
    });
    HeadlessFx.awaitLayout(window.scene);
    assertEquals("", words(), "its line is out of sight");

    HeadlessFx.run(() -> HeadlessFx.fireHeld(line("work"), MouseEvent.MOUSE_PRESSED, Set.of(held)));
    files.write("a-first.org", "* Seven :a_first:\n");
    files.refresh(window.session, files.root().resolve("a-first.org"));
    HeadlessFx.waitUntil("line", () -> tags().contains("a_first"));
    HeadlessFx.run(() -> HeadlessFx.fireHeld(line("above"), MouseEvent.MOUSE_CLICKED, Set.of()));
    HeadlessFx.waitUntil(
        "filter", () -> words().equals(added ? "Tags: work" : "Tags: without work"));
  }

  @Test
  void theMenusHaveTheSameAndTheChoiceBetweenAllAndAny() {
    ContextMenu first = menu(indexOf("home"));
    assertEquals(
        List.of("Only This Tag", "Add to the Filter", "Leave Out"),
        NoteWindow.fx(() -> first.getItems().stream().limit(3).map(MenuItem::getText).toList()));
    choose(first, "Add to the Filter");
    await("Three", "Four");
    ContextMenu second = menu(indexOf("home"));
    assertTrue(NoteWindow.fx(() -> second.getItems().getFirst().isDisable()), "it is alone");
    choose(second, "Remove from the Filter");
    choose(menu(indexOf("home")), "Leave Out");
    await("One", "Two", "Five");
    assertEquals("Tags: without home", words());
    choose(menu(indexOf("home")), "No Longer Leave Out");
    choose(menu(indexOf("home")), "Only This Tag");
    choose(menu(indexOf("work")), "Add to the Filter");
    await("Three");

    int title =
        NoteWindow.fx(() ->
            window.workbench.sidebar().rows().stream()
                .map(Row::key)
                .toList()
                .indexOf(SidebarItem.Section.TAGS));
    choose(menu(title), "Any of the Tags");
    await("One", "Two", "Three", "Four");
    assertEquals("Tags: home or work", words());

    // The control above the list takes the tags off, and is reached with the keyboard.
    Node button = NoteWindow.fx(() -> window.scene.lookup(".filter-line .button"));
    assertTrue(NoteWindow.fx(button::isFocusTraversable));
    HeadlessFx.run(button::requestFocus);
    HeadlessFx.type(KeyCode.SPACE);
    await("One", "Two", "Three", "Four", "Five");
    assertEquals(
        new TagFilter(true, List.of(), List.of()),
        NoteWindow.fx(() -> window.window.state().tags()));
  }

  @Test
  void theCommandsActOnTheLineOfTheCursor() {
    assertFalse(window.isEnabled(CommandId.ONLY_TAG));
    int home = indexOf("home");
    HeadlessFx.run(() -> sidebar().getSelectionModel().select(home));
    window.run(CommandId.LEAVE_OUT_TAG);
    await("One", "Two", "Five");
    int work = indexOf("work");
    HeadlessFx.run(() -> sidebar().getSelectionModel().select(work));
    window.run(CommandId.ADD_TAG);
    await("One", "Two");
    window.run(CommandId.ONLY_TAG);
    await("One", "Two", "Three");
    // The outline of a file has another filter.
    HeadlessFx.run(() -> window.workbench.openFile(window.file));
    assertEquals("", words());
  }

  @Test
  void theFilterIsThereAgainInTheNextWindow() {
    click("home");
    clickWith(Modifier.ALT, "work");
    await("Four");
    WindowState state = NoteWindow.fx(() -> window.window.state());
    window.close();

    window = new NoteWindow(files, window.file, window.messages, state);
    await("Four");
    assertEquals("Tags: home, without work", words());
  }

  @Test
  void theFilterOfASearchIsForgottenAndThatOfAListIsNot() {
    click("home");
    await("Three", "Four");
    HeadlessFx.run(() -> {
      window.window.searchField().requestFocus();
      window.window.searchField().setText("not done");
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("search", () -> window.isEnabled(CommandId.SAVE_SEARCH));
    assertEquals("", words());
    click("work");
    HeadlessFx.waitUntil("filtered", () -> words().equals("Tags: work"));
    TagFilter home = new TagFilter(false, List.of("home"), List.of());
    assertEquals(home, NoteWindow.fx(() -> window.window.state().tags()));

    // From a view that is chosen in the middle of it, the filter goes on.
    HeadlessFx.run(() -> window.workbench.openFile(window.file));
    window.run(CommandId.GO_TODAY);
    HeadlessFx.waitUntil("day", () -> words().equals("Tags: work"));
    TagFilter work = new TagFilter(false, List.of("work"), List.of());
    assertEquals(work, NoteWindow.fx(() -> window.window.state().tags()));
  }

  /** The view has the same entries once the filter is gone. */
  @Test
  void aSearchThatBecomesAViewKeepsTheFilter() {
    HeadlessFx.run(() -> {
      window.window.searchField().requestFocus();
      window.window.searchField().setText("not done");
    });
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("search", () -> window.isEnabled(CommandId.SAVE_SEARCH));
    click("home");
    clickWith(Modifier.SHORTCUT, "work");
    clickWith(Modifier.ALT, "home");
    HeadlessFx.waitUntil(
        "found", () -> window.workbench.search().list().listProperty().get().rows() == 2);

    window.run(CommandId.SAVE_SEARCH);
    HeadlessFx.run(() -> ((TextField) window.scene.getFocusOwner()).setText("Duties"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("view", () -> window.says("Duties"));
    await("One", "Two");
    assertEquals("", words());
    assertTrue(
        files
            .read(files.preferencesFile())
            .contains("query = \"not done and tag:work and not tag:home\""));
  }
}
