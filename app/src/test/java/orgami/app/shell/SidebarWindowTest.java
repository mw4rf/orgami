package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.model.KeptPlaces;
import orgami.app.model.KeptPlaces.Opening;
import orgami.app.model.KeptPlaces.Place;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarModel.Row;
import orgami.app.model.SidebarOrder;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;

/** The groups of the sidebar, their order, the pinned files and those opened last. */
@ExtendWith(HeadlessFx.class)
class SidebarWindowTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private NoteWindow window;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.write("notes/1.org", "#+title: Ash\n");
    files.write("notes/2.org", "#+title: Birch\n");
    files.write("notes/3.org", "#+title: Cedar\n");
  }

  @AfterEach
  void close() {
    window.close();
    files.close();
  }

  private void open(String settings) {
    window = new NoteWindow(files, "* One :garden:\n", settings);
  }

  private Path path(String name) {
    return files.root().resolve(name);
  }

  /** Returns the lines in sight of a group, without those that another group has. */
  private List<String> lines(Section section) {
    return NoteWindow.fx(() -> {
      List<Row> rows = window.workbench.sidebar().rows();
      int start = rows.stream().map(Row::key).toList().indexOf(section);
      return start < 0
          ? List.of()
          : rows.stream()
              .skip(start + 1)
              .takeWhile(row -> !(row.key() instanceof Section))
              .map(Row::label)
              .toList();
    });
  }

  private void await(Section section, String... lines) {
    HeadlessFx.waitUntil("group", () -> lines(section).equals(List.of(lines)));
    HeadlessFx.awaitLayout(window.scene);
  }

  private Node cell(Section section, String label) {
    return NoteWindow.fx(() -> {
      ListView<?> list = (ListView<?>) window.scene.lookup(".sidebar-list");
      List<Row> rows = window.workbench.sidebar().rows();
      int at = rows.stream().map(Row::key).toList().indexOf(section);
      while (!label.isEmpty() && !rows.get(at).label().equals(label)) {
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

  private void click(Section section, String label) {
    HeadlessFx.click(window.scene, () -> cell(section, label));
    HeadlessFx.awaitLayout(window.scene);
  }

  private static ContextMenu menu() {
    return (ContextMenu)
        Window.getWindows().stream()
            .filter(one -> one instanceof ContextMenu && one.isShowing())
            .findFirst()
            .orElseThrow();
  }

  /**
   * Opens the menu of a line as the mouse does, and returns its lines that can be chosen, without
   * those of the file itself: see {@link FileActionsTest}.
   */
  private List<String> openMenu(Section section, String label) {
    Node cell = cell(section, label);
    HeadlessFx.run(() ->
        cell.fireEvent(
            new ContextMenuEvent(
                ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5, 50, 50, false, null)));
    return NoteWindow.fx(() ->
        menu().getItems().stream()
            .takeWhile(item -> !(item instanceof SeparatorMenuItem))
            .filter(item -> !item.isDisable())
            .map(MenuItem::getText)
            .toList());
  }

  private void choose(String text) {
    HeadlessFx.run(() -> {
      ContextMenu menu = menu();
      menu.getItems().stream()
          .filter(item -> item.getText().equals(text))
          .findFirst()
          .orElseThrow()
          .fire();
      menu.hide();
    });
  }

  // --- Pinned files ----------------------------------------------------------

  @Test
  void aLineIsPinnedMovedAndUnpinnedFromItsMenu() {
    open("");
    assertEquals(List.of(), lines(Section.PINNED));
    for (String title : List.of("Ash", "Birch", "Cedar")) {
      assertEquals(List.of("Pin in the Sidebar"), openMenu(Section.NOTES, title));
      choose("Pin in the Sidebar");
    }
    await(Section.PINNED, "Ash", "Birch", "Cedar");
    assertEquals(
        List.of("Unpin from the Sidebar", "Move Pinned Down"), openMenu(Section.PINNED, "Ash"));
    choose("Move Pinned Down");
    await(Section.PINNED, "Birch", "Ash", "Cedar");
    assertEquals(
        List.of("Unpin from the Sidebar", "Move Pinned Up"), openMenu(Section.PINNED, "Cedar"));
    choose("Move Pinned Up");
    await(Section.PINNED, "Birch", "Cedar", "Ash");
    openMenu(Section.NOTES, "Birch");
    choose("Unpin from the Sidebar");
    await(Section.PINNED, "Cedar", "Ash");
    // The groups above and below are as they were.
    assertEquals(List.of("Ash", "Birch", "Cedar"), lines(Section.NOTES));

    click(Section.PINNED, "Cedar");
    HeadlessFx.waitUntil("editor", window::isEditing);
    Snapshots.save("sidebar-pinned", window.scene);
  }

  @Test
  void theFileInSightIsPinnedAndMovedByCommands() {
    open("");
    click(Section.FILES, "a.org");
    window.run(CommandId.PIN);
    await(Section.PINNED, "a.org");
    assertFalse(window.isEnabled(CommandId.PIN));
    assertFalse(window.isEnabled(CommandId.MOVE_PIN_UP));
    assertFalse(window.isEnabled(CommandId.MOVE_PIN_DOWN));

    click(Section.NOTES, "Birch");
    HeadlessFx.waitUntil("editor", window::isEditing);
    assertFalse(window.isEnabled(CommandId.UNPIN));
    window.run(CommandId.PIN);
    await(Section.PINNED, "a.org", "Birch");
    window.run(CommandId.MOVE_PIN_UP);
    await(Section.PINNED, "Birch", "a.org");
    window.run(CommandId.MOVE_PIN_DOWN);
    await(Section.PINNED, "a.org", "Birch");
    window.run(CommandId.UNPIN);
    await(Section.PINNED, "a.org");
  }

  /** Those of another workspace are kept in their order, and a move goes over them. */
  @Test
  void aFileThatIsNotThereIsNotShown() throws IOException {
    open("");
    Path elsewhere = directory.resolve("elsewhere.org").toAbsolutePath();
    HeadlessFx.run(() ->
        window
            .window
            .placesProperty()
            .set(
                KeptPlaces.NONE
                    .pin(new Place(path("notes/1.org"), Opening.EDITOR))
                    .pin(new Place(elsewhere, Opening.OUTLINE))
                    .pin(new Place(path("a.org"), Opening.OUTLINE))));
    await(Section.PINNED, "Ash", "a.org");
    openMenu(Section.PINNED, "a.org");
    choose("Move Pinned Up");
    await(Section.PINNED, "a.org", "Ash");
    assertEquals(3, NoteWindow.fx(() -> window.window.placesProperty().get().pinned().size()));

    Files.delete(path("notes/1.org"));
    HeadlessFx.run(window.session::refresh);
    await(Section.PINNED, "a.org");
  }

  @Test
  void aFileThatIsRenamedStaysPinned() throws IOException {
    open("");
    openMenu(Section.NOTES, "Ash");
    choose("Pin in the Sidebar");
    await(Section.PINNED, "Ash");
    Files.move(path("notes/1.org"), path("notes/9.org"));
    HeadlessFx.run(
        () -> window.workbench.sidebarActions().moved(path("notes/1.org"), path("notes/9.org")));
    HeadlessFx.run(window.session::refresh);
    HeadlessFx.waitUntil(
        "renamed",
        () ->
            window
                .session
                .stateProperty()
                .get()
                .content()
                .files()
                .containsKey(path("notes/9.org")));
    await(Section.PINNED, "Ash");
  }

  /** A file that is only out of reach, or of another workspace, is not lost. */
  @Test
  void aLostFileIsForgottenWhenTheFilesAreOpened() {
    open("");
    Path elsewhere = directory.resolve("elsewhere.org").toAbsolutePath();
    KeptPlaces places =
        KeptPlaces.NONE
            .pin(new Place(path("gone.org"), Opening.OUTLINE))
            .pin(new Place(elsewhere, Opening.OUTLINE))
            .pin(new Place(path("a.org"), Opening.OUTLINE))
            .opened(new Place(path("gone.org"), Opening.OUTLINE));
    HeadlessFx.run(() -> {
      window.window.placesProperty().set(places);
      window.workbench.sidebarActions().follow(window.session.stateProperty().get(), true);
    });
    KeptPlaces kept = NoteWindow.fx(() -> window.window.placesProperty().get());
    assertEquals(
        List.of(elsewhere, path("a.org")), kept.pinned().stream().map(Place::file).toList());
    assertEquals(List.of(), kept.recent());
  }

  // --- Files opened last -----------------------------------------------------

  @Test
  void theFilesOpenedLastAreListedTheLatestFirst() {
    open("");
    assertEquals(List.of(), lines(Section.RECENT));
    click(Section.NOTES, "Birch");
    await(Section.RECENT, "Birch");
    click(Section.FILES, "a.org");
    await(Section.RECENT, "a.org", "Birch");
    click(Section.RECENT, "Birch");
    HeadlessFx.waitUntil("editor", window::isEditing);
    await(Section.RECENT, "Birch", "a.org");
  }

  // --- The order -------------------------------------------------------------

  private void setTime(String name, int second) throws IOException {
    Files.setLastModifiedTime(
        path(name), FileTime.from(Instant.ofEpochSecond(1_700_000_000 + second)));
  }

  @Test
  void theOrderIsChosenInTheMenuOfTheTitleAndFollowsOtherPrograms() throws IOException {
    setTime("notes/1.org", 20);
    setTime("notes/2.org", 30);
    setTime("notes/3.org", 10);
    open("");
    assertEquals(
        List.of(
            "Title, A to Z",
            "Title, Z to A",
            "Last change, oldest first",
            "Last change, latest first",
            "File name, A to Z",
            "File name, Z to A",
            "Creation, oldest first",
            "Creation, latest first"),
        openMenu(Section.NOTES, ""));
    choose("Last change, latest first");
    await(Section.NOTES, "Birch", "Ash", "Cedar");
    assertEquals(
        SidebarOrder.CHANGED_DESCENDING,
        NoteWindow.fx(() -> window.window.state().sidebarOrders().notes()));
    assertEquals(
        SidebarOrder.TITLE, NoteWindow.fx(() -> window.window.state().sidebarOrders().files()));

    // Another program writes a file.
    files.write("notes/3.org", "#+title: Cedar\nMore.\n");
    HeadlessFx.run(window.session::refresh);
    await(Section.NOTES, "Cedar", "Birch", "Ash");
    // Nothing but the time is another one: the window looks when the user comes back to it.
    setTime("notes/1.org", 2_000_000_000 - 1_700_000_000);
    HeadlessFx.run(() -> window.workbench.sidebarActions().lookAgain());
    await(Section.NOTES, "Ash", "Cedar", "Birch");
  }

  private void awaitFile(String name) {
    HeadlessFx.run(window.session::refresh);
    HeadlessFx.waitUntil(
        "read",
        () -> window.session.stateProperty().get().content().files().containsKey(path(name)));
  }

  @Test
  void theNotesAreByNameWhateverTheirTitles() {
    open("");
    openMenu(Section.NOTES, "");
    choose("File name, Z to A");
    await(Section.NOTES, "Cedar", "Birch", "Ash");
    // Made by another program: its title would be the last one.
    files.write("notes/0.org", "#+title: Zelkova\n");
    awaitFile("notes/0.org");
    await(Section.NOTES, "Cedar", "Birch", "Ash", "Zelkova");
  }

  @Test
  void aNoteThatAnotherProgramMakesIsTheLatest() throws IOException, InterruptedException {
    // They are of one second, which is all that some systems tell.
    Thread.sleep(1100);
    files.write("notes/0.org", "#+title: Zelkova\n");
    open("");
    openMenu(Section.NOTES, "");
    choose("Creation, latest first");
    HeadlessFx.waitUntil("order", () -> lines(Section.NOTES).getFirst().equals("Zelkova"));
    assertEquals(
        SidebarOrder.MADE_DESCENDING,
        NoteWindow.fx(() -> window.window.state().sidebarOrders().notes()));

    Thread.sleep(1100);
    files.write("notes/4.org", "#+title: Maple\n");
    awaitFile("notes/4.org");
    HeadlessFx.waitUntil(
        "order", () -> lines(Section.NOTES).subList(0, 2).equals(List.of("Maple", "Zelkova")));
  }

  @Test
  void theIconOfATitleAndTheKeyOfTheMenuOpenTheSameMenu() {
    open("");
    HeadlessFx.click(window.scene, () -> cell(Section.FILES, "").lookup(".sidebar-order"));
    assertEquals(8, NoteWindow.fx(() -> menu().getItems().size()).intValue());
    assertFalse(lines(Section.FILES).isEmpty(), "the group is still open");
    choose("Title, Z to A");
    await(Section.FILES, "notes", "a.org");

    ListView<?> list = (ListView<?>) NoteWindow.fx(() -> window.scene.lookup(".sidebar-list"));
    int notes =
        NoteWindow.fx(() ->
            window.workbench.sidebar().rows().stream()
                .map(Row::key)
                .toList()
                .indexOf(Section.NOTES));
    HeadlessFx.run(() -> {
      list.requestFocus();
      list.getSelectionModel().select(notes);
      list.fireEvent(
          new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, true, null));
    });
    choose("Title, Z to A");
    await(Section.NOTES, "Cedar", "Birch", "Ash");
    // A line that has no order has no target for it.
    assertFalse(
        NoteWindow.fx(() -> cell(Section.CATEGORIES, "").lookup(".sidebar-order").isVisible()));
  }

  // --- The groups ------------------------------------------------------------

  private void setGroups(String groups) {
    files.preferences(
        "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n[ui.sidebar]\ngroups = ["
            + groups
            + "]\n");
    HeadlessFx.run(window.session::refresh);
  }

  /** A filter that nothing shows could not be taken off. */
  @Test
  void theFilterOfAGroupThatIsHiddenIsTakenOff() {
    open("");
    click(Section.TAGS, "garden");
    HeadlessFx.waitUntil("filtered", () -> window.says(" · garden"));
    setGroups("\"notes\", \"views\"");
    HeadlessFx.waitUntil("hidden", () -> lines(Section.TAGS).isEmpty());
    HeadlessFx.waitUntil("not filtered", () -> !window.says(" · garden"));
    assertEquals(
        Section.NOTES, NoteWindow.fx(() -> window.workbench.sidebar().rows().getFirst().key()));
  }
}
