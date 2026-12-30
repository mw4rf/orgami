package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.geometry.Point2D;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.PickResult;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.controls.ChoiceButton;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarModel.Row;
import orgami.app.shell.StructureActionsTest.PlannedText;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.operations.SetTags;

/**
 * The letters of the states, tags and views, and the groups of which an entry has one tag, in the
 * window.
 */
@ExtendWith(HeadlessFx.class)
class SelectionKeysTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private EntryWindow at;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    if (at != null) {
      HeadlessFx.run(at.window.stage()::close);
    }
    files.close();
  }

  private static <T> T fx(Callable<T> question) {
    return EntryWindow.fx(question);
  }

  /** Opens files with the preferences of a sample. */
  private void open(String resource, String folder, String a, String b) throws IOException {
    files.write("a.org", a);
    files.write("b.org", b);
    files.preferences(
        Files.readString(Path.of("..", "fixtures" + resource))
                .replace("\"" + folder + "\"", TestWorkspace.quoted(files.root()))
                // Nothing but the change itself is looked at here.
                .replace("ensure = \"file\"", "ensure = \"never\"")
            + EntryWindow.ALL);
    at = EntryWindow.opened(files, messages);
  }

  private String read(String name) {
    return files.read(files.root().resolve(name));
  }

  private void await(String name, String start) {
    HeadlessFx.waitUntil(name + " with " + start, () -> read(name).startsWith(start));
    HeadlessFx.waitUntil(
        "idle", () -> !at.window.commands().get(CommandId.SCHEDULE).disabled().get());
    HeadlessFx.awaitLayout(at.scene);
  }

  private void selectAll(String... titles) {
    Set<String> wanted = Set.of(titles);
    HeadlessFx.run(() -> {
      at.list().requestFocus();
      assertTrue(
          at.list()
              .select(
                  at.list().listProperty().get().items().stream()
                      .filter(EntryRow.class::isInstance)
                      .map(item -> ((EntryRow) item).entry())
                      .filter(entry -> wanted.contains(entry.title()))
                      .toList()));
    });
    HeadlessFx.waitUntil("form", () -> at.workbench.inspector().several().isPresent());
    HeadlessFx.awaitLayout(at.scene);
  }

  private static Optional<ContextMenu> menu() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(ContextMenu.class::isInstance)
            .map(ContextMenu.class::cast)
            .filter(ContextMenu::isShowing)
            .filter(
                menu -> !menu.getItems().isEmpty() && menu.getItems().getFirst().getText() != null)
            .findFirst());
  }

  private static List<String> keys(List<MenuItem> items) {
    return fx(() ->
        items.stream()
            .map(item ->
                item.getText()
                    + (item.getGraphic() instanceof Label key ? "=" + key.getText() : ""))
            .toList());
  }

  private static Stream<Window> openMenus() {
    return Window.getWindows().stream()
        .filter(window -> window instanceof ContextMenu && window.isShowing());
  }

  /** What a screen reader is told of the lines of the open menus. */
  private static List<Object> spokenItems() {
    return fx(() ->
        openMenus()
            .flatMap(menu -> menu.getScene().getRoot().lookupAll(".menu-item").stream())
            .map(item -> item.queryAccessibleAttribute(AccessibleAttribute.TEXT))
            .toList());
  }

  private void openRowMenu() {
    HeadlessFx.run(() -> {
      Node row = at.list().leadRow().orElseThrow();
      Point2D place = row.localToScene(200, 8);
      Point2D screen = row.localToScreen(200, 8);
      row.fireEvent(
          new ContextMenuEvent(
              ContextMenuEvent.CONTEXT_MENU_REQUESTED,
              place.getX(),
              place.getY(),
              screen.getX(),
              screen.getY(),
              false,
              new PickResult(row, place.getX(), place.getY())));
    });
    HeadlessFx.waitUntil("menu", () -> menu().isPresent());
  }

  private ChoiceButton openStates() {
    return openList("inspector.state");
  }

  private ChoiceButton openList(String name) {
    HeadlessFx.awaitLayout(at.scene);
    ChoiceButton states = at.find(ChoiceButton.class, messages.text(name));
    HeadlessFx.run(() -> {
      states.requestFocus();
      states.show();
    });
    HeadlessFx.awaitLayout(at.scene);
    return states;
  }

  // --- States ----------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "/demo/preferences.toml, ~/org, W, AWAITING, I, IMPERATIF, E, EVENT",
    "/second-sample/preferences.toml, ~/toolshed, B, BOOKED, Q, REQUESTED, O, CHORE",
  })
  void aLetterOfThePreferencesChoosesTheStateInEveryMenu(
      String resource,
      String folder,
      KeyCode ofRow,
      String stateOfRow,
      KeyCode ofEntry,
      String stateOfEntry,
      KeyCode ofSeveral,
      String stateOfSeveral)
      throws IOException {
    open(resource, folder, "* A1\n", "* B1\n");

    at.select("A1");
    openRowMenu();
    List<String> shown = keys(menu().orElseThrow().getItems());
    assertTrue(shown.contains(stateOfRow + "=" + ofRow.getName().toLowerCase(Locale.ROOT)));
    HeadlessFx.type(ofRow);
    await("a.org", "* " + stateOfRow + " A1\n");
    assertTrue(menu().isEmpty());

    at.select("A1");
    ChoiceButton states = openStates();
    assertTrue(
        keys(states.getItems())
            .contains(stateOfEntry + "=" + ofEntry.getName().toLowerCase(Locale.ROOT)));
    HeadlessFx.type(ofEntry);
    await("a.org", "* " + stateOfEntry + " A1\n");
    assertFalse(fx(states::isShowing));

    selectAll("A1", "B1");
    openStates();
    HeadlessFx.type(ofSeveral);
    await("a.org", "* " + stateOfSeveral + " A1\n");
    await("b.org", "* " + stateOfSeveral + " B1\n");
  }

  /** As in Emacs, the lines of the file replace the letters too; a letter of no state is left. */
  @Test
  void theLettersAreThoseOfTheFileIfItHasItsOwnStates() throws IOException {
    open(
        "/demo/preferences.toml", "~/org", "#+TODO: OPEN(x) HELD | SHUT(y)\n* OPEN A1\n", "* B1\n");
    at.select("A1");
    ChoiceButton states = openStates();
    assertEquals(List.of("OPEN=x", "HELD", "SHUT=y", "No state"), keys(states.getItems()));
    assertEquals(List.of("OPEN, key x", "HELD", "SHUT, key y", "No state"), spokenItems());
    HeadlessFx.type(KeyCode.T);
    assertTrue(fx(states::isShowing));
    HeadlessFx.type(KeyCode.Y);
    await("a.org", "#+TODO: OPEN(x) HELD | SHUT(y)\n* SHUT A1\n");
    assertFalse(fx(states::isShowing));
    // Without its menu the button takes no letter.
    HeadlessFx.type(KeyCode.X);
    HeadlessFx.awaitLayout(at.scene);
    assertTrue(read("a.org").contains("* SHUT A1\n"));
  }

  // --- Tags ------------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "/demo/preferences.toml, ~/org, '#+TAGS: { near(n) wide(w) }\n', N, near, W, wide",
    "/second-sample/preferences.toml, ~/toolshed, '', N, @north_shed, S, @south_shed",
  })
  void aLetterAddsOrRemovesATagInEveryList(
      String resource,
      String folder,
      String lines,
      KeyCode keyOfOne,
      String one,
      KeyCode keyOfTwo,
      String two)
      throws IOException {
    String a = lines + "* A1 :own:\n";
    String b = lines + "* B1 :" + one + ":\n";
    open(resource, folder, a, b);
    PlannedText planned = new PlannedText(at.session.stateProperty().get().preferences());
    Path fileA = files.root().resolve("a.org");
    Path fileB = files.root().resolve("b.org");
    String ownAndOne = planned.after(new SetTags(List.of("own", one)), fileA, a, 0);
    String ownAndTwo = planned.after(new SetTags(List.of("own", two)), fileA, a, 0);

    String ownAlone = planned.after(new SetTags(List.of("own")), fileA, ownAndTwo, 0);

    // In the menu of a row, the letters are those of the tags while these are shown.
    at.select("A1");
    openRowMenu();
    Menu tags =
        (Menu)
            fx(() ->
                menu().orElseThrow().getItems().stream()
                    .filter(item -> messages.text("inspector.tags").equals(item.getText()))
                    .findFirst()
                    .orElseThrow());
    assertTrue(
        keys(tags.getItems()).contains(one + "=" + keyOfOne.getName().toLowerCase(Locale.ROOT)));
    HeadlessFx.run(() ->
        menu().orElseThrow().getScene().getRoot().lookupAll(".menu-item").stream()
            .filter(line ->
                tags.getText().equals(line.queryAccessibleAttribute(AccessibleAttribute.TEXT)))
            .forEach(Node::requestFocus));
    HeadlessFx.type(KeyCode.RIGHT);
    HeadlessFx.waitUntil("submenu", () -> openMenus().count() == 2);
    assertTrue(
        spokenItems().contains(one + ", key " + keyOfOne.getName().toLowerCase(Locale.ROOT)));
    HeadlessFx.type(keyOfOne);
    await("a.org", ownAndOne);
    assertTrue(menu().isEmpty());

    at.select("A1");
    ChoiceButton list = openList("inspector.tags.add");
    assertTrue(
        fx(() ->
            list.getItems().stream()
                .filter(item -> one.equals(item.getText()))
                .allMatch(item -> ((CheckMenuItem) item).isSelected())));
    HeadlessFx.type(keyOfTwo);
    await("a.org", ownAndTwo);
    assertFalse(fx(list::isShowing));
    openList("inspector.tags.add");
    HeadlessFx.type(keyOfTwo);
    await("a.org", ownAlone);

    // It comes to the entries that lack it, and goes once all have it.
    selectAll("A1", "B1");
    openList("inspector.tags.add");
    HeadlessFx.type(keyOfOne);
    await("a.org", ownAndOne);
    assertEquals(b, read("b.org"));
    selectAll("A1", "B1");
    HeadlessFx.waitUntil(
        "all have it",
        () ->
            fx(() -> at.find(ChoiceButton.class, messages.text("inspector.tags.add")))
                .getItems()
                .stream()
                .anyMatch(item ->
                    one.equals(item.getText())
                        && item instanceof CheckMenuItem check
                        && check.isSelected()));
    openList("inspector.tags.add");
    HeadlessFx.type(keyOfOne);
    await("b.org", planned.after(new SetTags(List.of()), fileB, b, 0));
    await("a.org", ownAlone);
  }

  // --- Views -----------------------------------------------------------------

  private String shown() {
    return fx(() ->
        at.window.shownProperty().get().orElseThrow() instanceof WindowState.ShownView view
            ? view.name()
            : "");
  }

  private void awaitShown(String name) {
    HeadlessFx.waitUntil("view " + name, () -> shown().equals(name));
    HeadlessFx.awaitLayout(at.scene);
  }

  private boolean isPaletteOpen() {
    return fx(() -> {
      Node palette = at.scene.lookup(".palette");
      return palette != null && EntryWindow.isInSight(palette);
    });
  }

  private List<String> spokenLines() {
    return fx(() ->
        at.scene.getRoot().lookupAll(".palette-row").stream()
            .filter(node -> node instanceof ListCell<?> cell && !cell.isEmpty())
            .map(Node::getAccessibleText)
            .toList());
  }

  @ParameterizedTest
  @CsvSource({
    "/demo/preferences.toml, ~/org, H, h, Hearings",
    "/second-sample/preferences.toml, ~/toolshed, O, o, Out on loan",
  })
  void theKeyOfAViewOpensIt(String resource, String folder, KeyCode key, String typed, String name)
      throws IOException {
    open(resource, folder, "* A1\n", "* B1\n");
    assertEquals("All", shown());

    at.run(CommandId.GO_TO_VIEW);
    assertTrue(isPaletteOpen());
    String line = messages.text("palette.view", name);
    assertTrue(spokenLines().contains(messages.text("palette.key", line, typed)));
    HeadlessFx.type(key);
    awaitShown(name);
    assertFalse(isPaletteOpen());

    // In the palette of the commands it chooses the line, and Enter opens it.
    at.run(CommandId.SHOW_LAST_LIST);
    HeadlessFx.click(sidebarLine("All"));
    awaitShown("All");
    at.run(CommandId.PALETTE);
    HeadlessFx.type(key);
    HeadlessFx.awaitLayout(at.scene);
    assertEquals("All", shown());
    HeadlessFx.type(KeyCode.ENTER);
    awaitShown(name);

    ListCell<?> cell = sidebarLine(name);
    String said = messages.text("sidebar.view-key", typed);
    assertEquals(said, fx(() -> cell.getTooltip().getText()));
    assertTrue(fx(cell::getAccessibleText).contains(said));
    assertNull(fx(() -> sidebarLine("All").getTooltip()));
  }

  private ListCell<?> sidebarLine(String name) {
    return fx(() ->
        (ListCell<?>)
            at.scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell
                        && cell.getItem() instanceof Row row
                        && row.label().equals(name))
                .findFirst()
                .orElseThrow());
  }

  /** As in the agenda dispatcher of Org; where a key starts another one, Enter ends it. */
  @Test
  void theCharactersOfAKeyAreTypedInTurn() throws IOException {
    files.write("a.org", "* A1\n");
    files.preferences(
        "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n"
            + Stream.of("g", "gx", "nn")
                .map(key ->
                    "[[view]]\nname = \"View "
                        + key
                        + "\"\nkey = \""
                        + key
                        + "\"\n[[view.block]]\nquery = \"done or not done\"\n")
                .collect(Collectors.joining())
            + EntryWindow.ALL);
    at = EntryWindow.opened(files, messages);
    at.run(CommandId.GO_TO_VIEW);
    HeadlessFx.type(KeyCode.N);
    HeadlessFx.awaitLayout(at.scene);
    assertTrue(isPaletteOpen());
    HeadlessFx.type(KeyCode.N);
    awaitShown("View nn");
    at.run(CommandId.GO_TO_VIEW);
    HeadlessFx.type(KeyCode.G);
    HeadlessFx.awaitLayout(at.scene);
    assertTrue(isPaletteOpen());
    assertEquals("View nn", shown());
    HeadlessFx.type(KeyCode.ENTER);
    awaitShown("View g");
    at.run(CommandId.GO_TO_VIEW);
    HeadlessFx.type(KeyCode.G, KeyCode.X);
    awaitShown("View gx");
    // Another letter is no key, and Escape leaves everything as it is.
    at.run(CommandId.GO_TO_VIEW);
    HeadlessFx.type(KeyCode.Q);
    HeadlessFx.awaitLayout(at.scene);
    assertTrue(at.says(messages.text("palette.views.none")));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(at.scene);
    assertFalse(isPaletteOpen());
    assertEquals("View gx", shown());
  }

  // --- Groups of tags --------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "/demo/preferences.toml, ~/org, '#+TAGS: { near(n) wide(w) }\n', near, wide",
    "/second-sample/preferences.toml, ~/toolshed, '', @north_shed, @south_shed",
  })
  void aTagTakesTheOthersOfItsGroupOff(
      String resource, String folder, String lines, String one, String two) throws IOException {
    String a = lines + "* A1 :" + one + ":own:\n** A2 :" + two + ":\n";
    String b = lines + "* B1 :" + one + ":\n";
    open(resource, folder, a, b);
    PlannedText planned = new PlannedText(at.session.stateProperty().get().preferences());
    Path fileA = files.root().resolve("a.org");
    Path fileB = files.root().resolve("b.org");
    String said = messages.text("inspector.tags.exclusive", one);

    at.select("A1");
    assertFalse(at.says(said));
    at.choose(messages.text("inspector.tags.add"), two);
    String changed = planned.after(new SetTags(List.of("own", two)), fileA, a, 0);
    await("a.org", changed);
    HeadlessFx.waitUntil("said", () -> at.says(said));

    // The change is one step, and what is said goes with it.
    at.run(CommandId.UNDO);
    await("a.org", a);
    HeadlessFx.waitUntil("not said", () -> !at.says(said));

    selectAll("A1", "A2", "B1");
    assertFalse(at.says(said));
    at.type(messages.text("inspector.tags.other"), two);
    await("b.org", planned.after(new SetTags(List.of(two)), fileB, b, 0));
    assertEquals(changed, read("a.org"));
    HeadlessFx.waitUntil("said", () -> at.says(said));
    at.run(CommandId.UNDO);
    await("a.org", a);
    await("b.org", b);
  }

  // --- What it looks like ----------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) throws IOException {
    messages = Messages.load(language);
    String suffix = "-" + language.name().toLowerCase(Locale.ROOT);
    open(
        "/second-sample/preferences.toml",
        "~/toolshed",
        "* LENT Drill :@north_shed:heavy:\n",
        "* CHORE Sweep the floor :@north_shed:\n");
    at.select("Drill");
    at.choose(messages.text("inspector.tags.add"), "@south_shed");
    HeadlessFx.waitUntil(
        "said", () -> at.says(messages.text("inspector.tags.exclusive", "@north_shed")));
    ChoiceButton states = openStates();
    Snapshots.save("selection-inspector" + suffix, at.scene);
    Snapshots.save(
        "selection-letters" + suffix,
        fx(() ->
            Window.getWindows().stream()
                .filter(window -> window instanceof ContextMenu && window.isShowing())
                .findFirst()
                .orElseThrow()
                .getScene()));
    HeadlessFx.run(states::hide);
    at.run(CommandId.GO_TO_VIEW);
    Snapshots.save("selection-views" + suffix, at.scene);
  }
}
