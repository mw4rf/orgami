package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import javafx.scene.Node;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.testing.HeadlessFx;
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
}
