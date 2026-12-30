package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.ListCell;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.UpkeepSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.model.TagFilter;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;

/** A tag that gets another name, goes into another one, or goes away, in every file. */
@ExtendWith(HeadlessFx.class)
class TagActionsTest {
  private static final String NO_ALIGNMENT = "[tags]\ncolumn = 0\n";

  private static final String A =
      """
      #+FILETAGS: :work:
      #+TAGS: { work(w) home(h) }
      * TODO A1 :work:
      ** A2
      * A3 :home:work:
      """;
  private static final String B = "* B1 :work:\n* B2 :other:\n";
  private static final String OLD = "* Old :work:\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private EntryWindow at;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    if (at != null) {
      HeadlessFx.run(at.window.stage()::close);
    }
    files.close();
  }

  private void open(String preferences) {
    files.write("b.org", B);
    files.write("old.org_archive", OLD);
    at = EntryWindow.of(files, messages, A, preferences);
  }

  private String read(String name) {
    return files.read(files.root().resolve(name));
  }

  private Command command(CommandId id) {
    return at.window.commands().get(id);
  }

  private UpkeepSheet sheet() {
    HeadlessFx.waitUntil(
        "sheet", () -> at.sheet().filter(UpkeepSheet.class::isInstance).isPresent());
    HeadlessFx.awaitLayout(at.scene);
    return (UpkeepSheet) at.sheet().orElseThrow();
  }

  private UpkeepSheet ask(CommandId id, String tag) {
    at.run(id);
    UpkeepSheet sheet = sheet();
    HeadlessFx.run(() -> sheet.word().setValue(tag));
    return sheet;
  }

  private String remark(UpkeepSheet sheet) {
    return HeadlessFx.call(sheet::remark);
  }

  private boolean refuses(CommandId id) {
    return HeadlessFx.call(
        () -> at.button(messages.text("upkeep." + id.action() + ".yes")).isDisabled());
  }

  private void agree(CommandId id) {
    at.press(at.button(messages.text("upkeep." + id.action() + ".yes")));
  }

  private void await(String a, String b) {
    HeadlessFx.waitUntil("a.org", () -> read("a.org").equals(a));
    HeadlessFx.waitUntil("b.org", () -> read("b.org").equals(b));
    HeadlessFx.waitUntil("idle", () -> !command(CommandId.RENAME_TAG).disabled().get());
    HeadlessFx.awaitLayout(at.scene);
    assertEquals(OLD, read("old.org_archive"));
  }

  private void undoneInOneStep() {
    at.run(CommandId.UNDO);
    await(A, B);
    assertTrue(HeadlessFx.call(() -> command(CommandId.UNDO).disabled().get()), "one step");
  }

  @Test
  void aNewNameIsWrittenWhereTheTagIsAndIsOneStep() {
    open(
        NO_ALIGNMENT
            + "persistent = [\"work\"]\n[[reminder]]\nquery = \"tag:work\"\nbefore = [\"1h\"]\n");
    UpkeepSheet sheet = ask(CommandId.RENAME_TAG, "work");
    assertEquals("work", HeadlessFx.call(() -> sheet.name().getText()));
    assertTrue(refuses(CommandId.RENAME_TAG), "the same name");
    HeadlessFx.run(() -> sheet.name().setText("duty"));
    assertEquals(
        String.join(
            "\n",
            "3 entries will change, in 2 files.",
            messages.count("upkeep.tag.lines", 2),
            messages.text("upkeep.left", "old.org_archive"),
            messages.text("upkeep.preferences", "tags.persistent, reminder[0].query")),
        remark(sheet));
    HeadlessFx.awaitLayout(at.scene);
    Snapshots.save("rename-tag", at.scene);
    agree(CommandId.RENAME_TAG);
    await(A.replaceAll("work", "duty"), B.replace("work", "duty"));

    List<String> having =
        HeadlessFx.call(() ->
            at.session.stateProperty().get().content().index().files().stream()
                .flatMap(file -> file.outline().entries().stream())
                .filter(entry -> entry.tags().contains("work"))
                .map(EntryInfo::title)
                .toList());
    assertEquals(List.of("Old"), having);
    undoneInOneStep();
  }

  @Test
  void aNameThatIsNoTagIsRefusedBeforeAnythingIsWritten() {
    open(NO_ALIGNMENT);
    UpkeepSheet sheet = ask(CommandId.RENAME_TAG, "work");
    for (String wrong : List.of("a b", "a-b", "a:b", "é!")) {
      HeadlessFx.run(() -> sheet.name().setText(wrong));
      assertEquals(messages.text("operation.invalid-tag"), remark(sheet));
      assertTrue(refuses(CommandId.RENAME_TAG));
    }
    HeadlessFx.run(() -> sheet.name().setText(" "));
    assertTrue(refuses(CommandId.RENAME_TAG));
    HeadlessFx.run(sheet.name()::requestFocus);
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(at.sheet().isPresent());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> at.sheet().isEmpty());
    assertEquals(List.of(A, B), List.of(read("a.org"), read("b.org")));
  }

  @Test
  void anEntryThatHasBothHasTheOtherOnce() {
    open(NO_ALIGNMENT);
    UpkeepSheet sheet = ask(CommandId.MERGE_TAG, "work");
    assertTrue(refuses(CommandId.MERGE_TAG));
    assertEquals(
        List.of("home", "other"), HeadlessFx.call(() -> List.copyOf(sheet.other().getItems())));
    HeadlessFx.run(() -> sheet.other().setValue("home"));
    assertTrue(remark(sheet).contains(messages.text("upkeep.tag.both")));
    agree(CommandId.MERGE_TAG);
    await(
        """
        #+FILETAGS: :home:
        #+TAGS: { home(h) }
        * TODO A1 :home:
        ** A2
        * A3 :home:
        """,
        "* B1 :home:\n* B2 :other:\n");
    undoneInOneStep();
  }

  /** The preferences may ask for an identifier in each entry that a command changes. */
  @Test
  void theEntriesThatChangeGetIdentifiersIfAllDo() {
    open(NO_ALIGNMENT + "[ids]\nensure = \"touched\"\n");
    ask(CommandId.REMOVE_TAG, "work");
    agree(CommandId.REMOVE_TAG);
    Pattern id = Pattern.compile(":PROPERTIES:\n:ID: +\\S+\n:END:\n");
    HeadlessFx.waitUntil("b.org", () -> !read("b.org").equals(B));
    assertEquals("* B1\nID\n* B2 :other:\n", id.matcher(read("b.org")).replaceAll("ID\n"));
    assertEquals(
        "#+FILETAGS:\n#+TAGS: { home(h) }\n* TODO A1\nID\n** A2\n* A3 :home:\nID\n",
        id.matcher(read("a.org")).replaceAll("ID\n"));
  }

  @Test
  void aDryRunSaysSoAndWritesNothing() {
    open(NO_ALIGNMENT + "[safety]\ndry_run = true\n");
    UpkeepSheet sheet = ask(CommandId.REMOVE_TAG, "work");
    assertTrue(remark(sheet).endsWith(messages.text("write.blocked.dry-run")));
    agree(CommandId.REMOVE_TAG);
    HeadlessFx.waitUntil(
        "pages",
        () ->
            at.sheet().filter(ChangeSheet.class::isInstance).stream()
                .anyMatch(shown -> ((ChangeSheet) shown).pages().size() == 2));
    assertEquals(List.of(A, B), List.of(read("a.org"), read("b.org")));
  }

  @Test
  void theCommandsNeedATagAndNoOpenEditor() {
    at = EntryWindow.of(files, messages, "* A1\n", "");
    assertTrue(HeadlessFx.call(() -> command(CommandId.REMOVE_TAG).disabled().get()));
    files.refresh(at.session, files.write("b.org", "* B1 :b:\n"));
    HeadlessFx.waitUntil("a tag", () -> !command(CommandId.REMOVE_TAG).disabled().get());
    at.select("B1");
    at.run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", () -> command(CommandId.REMOVE_TAG).disabled().get());
  }

  // --- The sidebar -----------------------------------------------------------

  private Optional<Node> line(Class<? extends SidebarItem.Key> kind, String name) {
    return EntryWindow.fx(() ->
        at.scene.getRoot().lookupAll(".sidebar-row").stream()
            .filter(node ->
                node instanceof ListCell<?> cell
                    && cell.getItem() instanceof Row row
                    && kind.isInstance(row.key())
                    && row.label().equals(name))
            .findFirst());
  }

  private static List<MenuItem> menu() {
    return EntryWindow.fx(() ->
        Window.getWindows().stream()
            .filter(window -> window.isShowing() && window instanceof PopupWindow)
            .flatMap(window ->
                window instanceof javafx.scene.control.ContextMenu menu
                    ? menu.getItems().stream()
                    : Stream.<MenuItem>empty())
            .toList());
  }

  @ParameterizedTest
  @EnumSource
  void theLineOfATagHasAMenu(Way way) {
    open(NO_ALIGNMENT);
    HeadlessFx.waitUntil("tag", () -> line(SidebarItem.Tag.class, "work").isPresent());
    request(line(SidebarItem.View.class, "All").orElseThrow(), way);
    assertEquals(List.of(), menu());
    request(line(SidebarItem.Tag.class, "work").orElseThrow(), way);
    HeadlessFx.waitUntil("menu", () -> !menu().isEmpty());
    assertEquals(
        Stream.of("rename-tag", "merge-tag", "remove-tag")
            .map(name -> messages.text("command." + name))
            .toList(),
        HeadlessFx.call(() ->
            menu().stream()
                .dropWhile(item -> !(item instanceof SeparatorMenuItem))
                .skip(1)
                .map(MenuItem::getText)
                .toList()));
    HeadlessFx.run(() -> menu().get(menu().size() - 3).fire());
    UpkeepSheet sheet = sheet();
    assertEquals("work", HeadlessFx.call(() -> sheet.word().getValue()));
    assertTrue(HeadlessFx.call(() -> sheet.name().isFocused()));
    assertFalse(remark(sheet).isEmpty());
  }

  private void awaitFilter(TagFilter filter) {
    HeadlessFx.waitUntil("filter", () -> at.window.tagsProperty().get().equals(filter));
  }

  /** The archive cannot be written: some entry still has the old name, and Undo brings it back. */
  @Test
  void theFilterFollowsATagThatChanges() {
    open(NO_ALIGNMENT);
    HeadlessFx.waitUntil("tag", () -> line(SidebarItem.Tag.class, "work").isPresent());
    HeadlessFx.click(at.scene, () -> line(SidebarItem.Tag.class, "work").orElseThrow());
    awaitFilter(new TagFilter(false, List.of("work"), List.of()));

    UpkeepSheet sheet = ask(CommandId.RENAME_TAG, "work");
    HeadlessFx.run(() -> sheet.name().setText("duty"));
    agree(CommandId.RENAME_TAG);
    awaitFilter(new TagFilter(false, List.of("duty"), List.of()));
    HeadlessFx.waitUntil("line", () -> line(SidebarItem.Tag.class, "duty").isPresent());
    awaitFilter(new TagFilter(false, List.of("duty"), List.of()));
    HeadlessFx.waitUntil("idle", () -> !command(CommandId.UNDO).disabled().get());
    at.run(CommandId.UNDO);
    awaitFilter(new TagFilter(false, List.of("work"), List.of()));

    HeadlessFx.waitUntil("idle", () -> !command(CommandId.REMOVE_TAG).disabled().get());
    ask(CommandId.REMOVE_TAG, "work");
    agree(CommandId.REMOVE_TAG);
    awaitFilter(TagFilter.NONE);
  }

  private enum Way {
    MOUSE,
    KEYBOARD
  }

  private void request(Node line, Way way) {
    HeadlessFx.awaitLayout(at.scene);
    HeadlessFx.run(() -> {
      ListCell<?> cell = (ListCell<?>) line;
      if (way == Way.KEYBOARD) {
        cell.getListView().requestFocus();
        cell.getListView().getSelectionModel().select(cell.getIndex());
      }
      Node target = way == Way.KEYBOARD ? cell.getListView() : cell;
      var scene = cell.localToScene(5, 5);
      var screen = cell.localToScreen(5, 5);
      javafx.event.Event.fireEvent(
          target,
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              scene.getX(),
              scene.getY(),
              screen.getX(),
              screen.getY(),
              way == Way.KEYBOARD,
              null));
    });
  }
}
