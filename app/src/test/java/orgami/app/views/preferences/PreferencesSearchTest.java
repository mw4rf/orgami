package orgami.app.views.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.css.PseudoClass;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TreeCell;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.session.Session;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.PreferencePath;

/** The tree, the search, the filter and the rows of the window, with the keys and the pointer. */
@ExtendWith(HeadlessFx.class)
class PreferencesSearchTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private PreferencesWindow window;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.withDemo();
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void show(Language language) {
    session = files.session(Optional.empty());
    session.start();
    TestWorkspace.await(
        session, state -> state.phase() instanceof Ready || state.phase() instanceof NoWorkspace);
    Messages messages = Messages.load(language);
    window =
        HeadlessFx.call(() ->
            new PreferencesWindow(
                session,
                messages,
                new Commands(messages, Map.of()),
                (_, _, _, _) -> {},
                new ReadOnlyStringWrapper(""),
                new ReadOnlyStringWrapper(""),
                () -> Place.MENU_BAR,
                OperatingSystem.MACOS));
    HeadlessFx.run(window::show);
    HeadlessFx.show(window.stage(), PreferencesWindow.LEAST_WIDTH, PreferencesWindow.LEAST_HEIGHT);
    scene = HeadlessFx.call(window.stage()::getScene);
    HeadlessFx.awaitLayout(scene);
  }

  private void type(String text) {
    HeadlessFx.run(() -> window.navigation().field().setText(text));
    HeadlessFx.awaitLayout(scene);
  }

  private Node focus() {
    return HeadlessFx.call(scene::getFocusOwner);
  }

  private boolean isSearching() {
    return HeadlessFx.call(() -> window.results().node().isVisible());
  }

  private String head() {
    return HeadlessFx.call(window::head);
  }

  private List<String> titles() {
    return HeadlessFx.call(() -> window.navigation().titles());
  }

  private List<String> foundKeys() {
    return HeadlessFx.call(
        () -> window.results().node().getItems().stream().map(hit -> hit.setting().key()).toList());
  }

  private Control control(String key) {
    return HeadlessFx.call(() -> window.editor(path(key)).orElseThrow().control());
  }

  private static PreferencePath path(String key) {
    return PreferencePath.of(key.split("\\."));
  }

  private static Stream<Node> all(Node node) {
    return !node.isVisible()
        ? Stream.of()
        : node instanceof Parent parent
            ? Stream.concat(
                Stream.of(node),
                parent.getChildrenUnmodifiable().stream().flatMap(PreferencesSearchTest::all))
            : Stream.of(node);
  }

  // --- The search ------------------------------------------------------------

  @Test
  void enterOpensTheFirstResultAtItsControl() {
    show(Language.ENGLISH);
    HeadlessFx.typeShortcut(KeyCode.F);
    assertSame(window.navigation().field(), focus());
    type("clock drawer");
    assertTrue(isSearching());
    List<String> tree = titles();
    assertEquals("log.clock_into_drawer", foundKeys().getFirst());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);

    assertFalse(isSearching());
    assertEquals("", HeadlessFx.call(() -> window.navigation().field().getText()));
    assertEquals("Org text › Logging", head());
    assertSame(control("log.clock_into_drawer"), focus());
    assertInSight(control("log.clock_into_drawer"));
    assertTrue(HeadlessFx.call(() -> window.scroll().getVvalue()) > 0);
    Snapshots.save("preferences-found", scene);
    // The row is marked as long as the keyboard is in it.
    assertEquals(1, foundRows());
    Control other = control("log.into_drawer");
    HeadlessFx.run(other::requestFocus);
    assertEquals(0, foundRows());
    assertTrue(tree.contains("Org text"));
  }

  private long foundRows() {
    return HeadlessFx.call(() ->
        all(window.page())
            .filter(
                node -> node.getPseudoClassStates().contains(PseudoClass.getPseudoClass("found")))
            .count());
  }

  private void assertInSight(Node node) {
    HeadlessFx.run(() -> {
      double top = window.scroll().localToScene(0, 0).getY();
      double y = node.localToScene(0, 0).getY();
      assertTrue(y >= top, y + " above " + top);
      assertTrue(
          y + node.getLayoutBounds().getHeight() <= top + window.scroll().getHeight(),
          y + " below " + (top + window.scroll().getHeight()));
    });
  }

  @Test
  void theListOfResultsIsUsedWithTheKeysAndThePointer() {
    show(Language.ENGLISH);
    HeadlessFx.typeShortcut(KeyCode.F);
    type("drawer");
    HeadlessFx.type(KeyCode.DOWN);
    assertSame(window.results().node(), focus());
    HeadlessFx.type(KeyCode.UP);
    assertSame(window.navigation().field(), focus());
    HeadlessFx.type(KeyCode.DOWN, KeyCode.DOWN);
    String second = foundKeys().get(1);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
    assertFalse(isSearching());
    assertSame(control(second), focus());

    type("week_start");
    String first = foundKeys().getFirst();
    HeadlessFx.click(
        scene,
        () ->
            window.results().node().lookupAll(".list-cell").stream()
                .filter(cell -> ((ListCell<?>) cell).getIndex() == 0)
                .findFirst()
                .orElseThrow());
    HeadlessFx.awaitLayout(scene);
    assertFalse(isSearching());
    assertSame(control(first), focus());
  }

  @Test
  void escapeReturnsToThePageWhereItWas() {
    show(Language.ENGLISH);
    HeadlessFx.run(() -> window.select(Catalog.page("org-text/logging")));
    HeadlessFx.awaitLayout(scene);
    Control control = control("log.into_drawer");
    HeadlessFx.run(() -> {
      window.scroll().setVvalue(0.7);
      control.requestFocus();
    });
    for (boolean inTheList : List.of(false, true)) {
      HeadlessFx.typeShortcut(KeyCode.F);
      type("zebra");
      assertTrue(isSearching());
      assertEquals(List.of(), foundKeys());
      assertTrue(
          HeadlessFx.call(() ->
              all(window.results().node())
                  .anyMatch(node ->
                      node instanceof Label label
                          && label.getText().equals("No setting matches."))));
      type("day");
      assertEquals(foundKeys().size() + " settings found", head());
      if (inTheList) {
        HeadlessFx.type(KeyCode.DOWN);
      }
      HeadlessFx.type(KeyCode.ESCAPE);
      HeadlessFx.awaitLayout(scene);
      assertFalse(isSearching());
      assertEquals("Org text › Logging", head());
      assertEquals(0.7, HeadlessFx.call(() -> window.scroll().getVvalue()), 0.001);
      assertSame(control, focus());
    }
  }

  @Test
  void nothingThatTheUserHasEnteredIsFound() {
    show(Language.ENGLISH);
    HeadlessFx.run(() -> window.select(Catalog.page("agenda/views")));
    // The name of a view of the example.
    assertTrue(files.read(files.preferencesFile()).contains("\"To bill\""));
    type("to bill");
    assertEquals(List.of(), foundKeys());
  }

  /** Whatever is found leads somewhere: also what is in a list that has no item. */
  @ParameterizedTest
  @EnumSource(names = "ENGLISH")
  void everySettingCanBeReached(Language language) {
    files.preferences("");
    show(language);
    Messages messages = Messages.load(language);
    for (Setting setting : Catalog.settings(new Host(Place.MENU_BAR, OperatingSystem.MACOS))) {
      HeadlessFx.run(() -> {
        window.navigation().field().setText(setting.key());
        window.results().node().getSelectionModel().select(foundIndex(setting));
        window.results().openChosen();
        assertEquals(setting.page(), window.navigation().current());
        assertTrue(
            Stream.iterate(scene.getFocusOwner(), one -> one != null, Node::getParent)
                .anyMatch(one -> one == window.page() || one == window.navigation().node()),
            () -> setting.key() + " / " + setting.title(messages) + ": " + scene.getFocusOwner());
      });
    }
  }

  private int foundIndex(Setting setting) {
    List<SettingSearch.Hit> hits = window.results().node().getItems();
    for (int i = 0; i < hits.size(); i++) {
      if (hits.get(i).setting().equals(setting)) {
        return i;
      }
    }
    throw new AssertionError(setting.key());
  }

  @Test
  void theColumnIsAsWideAsTheUserWants() {
    show(Language.ENGLISH);
    double before = HeadlessFx.call(() -> window.navigation().node().getWidth());
    assertEquals(230, before);
    HeadlessFx.run(() -> scene.lookup(".pane-divider").requestFocus());
    HeadlessFx.type(KeyCode.RIGHT);
    HeadlessFx.awaitLayout(scene);
    assertTrue(HeadlessFx.call(() -> window.navigation().node().getWidth()) > before);
    type("usual name");
    Snapshots.save("preferences-search-explanation", scene);
  }

  // --- The filter ------------------------------------------------------------

  @Test
  void onlyWhatTheFileSetsIsLeft() {
    files.preferences(
        """
        [log]
        into_drawer = "HISTORY"

        [[view]]
        name = "One"
        [[view.block]]
        query = "done"

        [[view]]
        name = "Two"
        key = "t"
        [[view.block]]
        query = "done"
        """);
    show(Language.ENGLISH);
    List<String> before = titles();
    HeadlessFx.click(window.navigation().changedOnlyButton());
    HeadlessFx.awaitLayout(scene);
    // The demo's folders are not in the file; the first page that has something is shown.
    assertEquals(List.of("Agenda", "  Views", "Org text", "  Logging"), titles());
    assertEquals("Agenda › Views", head());
    HeadlessFx.run(() -> window.select(Catalog.page("org-text/logging")));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("preferences-changed-only", scene);
    assertEquals(List.of("Drawer for the records"), rowTitles());

    type("drawer");
    assertEquals(List.of("log.into_drawer"), foundKeys());
    // The item that has the key, not the first one.
    type("view[].key");
    assertEquals("view[].key", foundKeys().getFirst());
    HeadlessFx.run(() -> window.results().openChosen());
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("Name", "Selection key", "Query"), rowTitles());

    HeadlessFx.click(window.navigation().changedOnlyButton());
    HeadlessFx.awaitLayout(scene);
    assertTrue(titles().containsAll(before));
    assertTrue(rowTitles().size() > 1);
  }

  @Test
  void theFilterSaysThatNothingIsChanged() {
    files.preferences("");
    show(Language.ENGLISH);
    HeadlessFx.click(window.navigation().changedOnlyButton());
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(), titles());
    assertEquals(List.of(), rowTitles());
    assertTrue(
        HeadlessFx.call(() ->
            all(window.page())
                .anyMatch(node ->
                    node instanceof Label label
                        && label.getText().startsWith("No setting is changed"))));
  }

  private List<String> rowTitles() {
    return HeadlessFx.call(() ->
        all(window.page())
            .filter(node -> node.getStyleClass().contains("preference-name"))
            .map(node -> ((Label) node).getText())
            .toList());
  }

  // --- The tree --------------------------------------------------------------

  @Test
  void theTreeIsUsedWithTheKeys() {
    show(Language.ENGLISH);
    assertSame(window.navigation().tree(), focus());
    assertEquals(
        List.of("Files", "  Folders", "  Settings file", "  Areas", "  Attachments", "Appearance"),
        titles().subList(0, 6));
    assertEquals("Files › Folders", head());
    HeadlessFx.type(KeyCode.DOWN, KeyCode.DOWN);
    assertEquals("Files › Areas", head());
    // Up to the category, whose page that was seen last stays; then closed.
    HeadlessFx.type(KeyCode.LEFT);
    assertEquals("Files › Areas", head());
    HeadlessFx.type(KeyCode.LEFT);
    assertEquals(List.of("Files", "Appearance"), titles().subList(0, 2));
    HeadlessFx.type(KeyCode.DOWN);
    assertEquals("Appearance › Theme and colours", head());
    HeadlessFx.type(KeyCode.RIGHT);
    assertEquals("  Theme and colours", titles().get(2));
    HeadlessFx.type(KeyCode.DOWN, KeyCode.DOWN);
    assertEquals("Appearance › Layout", head());
    HeadlessFx.type(KeyCode.UP, KeyCode.UP, KeyCode.UP);
    assertEquals("Files › Areas", head());
  }

  @Test
  void aClickOnACategoryOpensItAtThePageSeenLast() {
    show(Language.ENGLISH);
    clickLine("Appearance", 60);
    assertEquals("Appearance › Theme and colours", head());
    assertTrue(titles().contains("  Layout"));
    clickLine("Layout", 60);
    assertEquals("Appearance › Layout", head());
    clickLine("Files", 60);
    assertEquals("Files › Folders", head());
    // The arrow opens and closes, and the page stays.
    clickLine("Appearance", 18);
    assertFalse(titles().contains("  Layout"));
    assertEquals("Files › Folders", head());
    clickLine("Appearance", 60);
    assertEquals("Appearance › Layout", head());

    // A click while something is searched ends the search, also on the page that is shown.
    type("day");
    clickLine("Layout", 60);
    assertFalse(isSearching());
    assertEquals("Appearance › Layout", head());

    // The window opens again on the page seen last.
    HeadlessFx.run(() -> window.stage().hide());
    HeadlessFx.run(window::show);
    assertEquals("Appearance › Layout", head());
  }

  private void clickLine(String title, double x) {
    HeadlessFx.awaitLayout(scene);
    TreeCell<?> cell =
        HeadlessFx.call(() ->
            window.navigation().tree().lookupAll(".tree-cell").stream()
                .map(one -> (TreeCell<?>) one)
                .filter(one -> one.isVisible() && title.equals(one.getAccessibleText()))
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(() -> {
      Point2D at = cell.localToScreen(x, cell.getHeight() / 2);
      Robot robot = new Robot();
      robot.mouseMove(at);
      robot.mouseClick(MouseButton.PRIMARY);
    });
    HeadlessFx.awaitLayout(scene);
  }

  // --- The rows --------------------------------------------------------------

  /** A screen reader hears the title at the control, and the explanation as its help. */
  @ParameterizedTest
  @EnumSource
  void everyControlHasItsTitleAndItsExplanation(Language language) {
    show(language);
    Messages messages = Messages.load(language);
    int explained = 0;
    for (Setting setting : Catalog.settings(new Host(Place.MENU_BAR, OperatingSystem.MACOS))) {
      if (setting.field().isEmpty()) {
        continue;
      }
      HeadlessFx.run(() -> window.select(setting.page()));
      Optional<Section.Spot> spot =
          HeadlessFx.call(() ->
              window
                  .sections()
                  .flatMap(section -> section.spot(setting).stream())
                  .filter(one -> one.node() instanceof SettingRow)
                  .findFirst());
      if (spot.isEmpty()) {
        continue; // In a list without an item.
      }
      Node control = spot.get().control();
      String title = setting.title(messages);
      assertTrue(
          control.getAccessibleText().endsWith(title),
          setting.key() + ": " + control.getAccessibleText());
      if (setting.explanation(messages).isPresent()) {
        explained++;
        assertTrue(
            control.getAccessibleHelp().startsWith(setting.explanation(messages).get()),
            setting.key() + ": " + control.getAccessibleHelp());
      }
      if (setting.nextStart()) {
        assertTrue(
            control.getAccessibleHelp().contains(messages.text("preferences.next-start")),
            setting.key());
      }
    }
    assertTrue(explained > 20);
  }

  /** What the tooltips say, and the return to the default, which the button announces. */
  @Test
  void aRowSaysItsKeyItsDefaultAndWhenItApplies() {
    files.preferences(
        """
        [agenda]
        deadline_warning_days = 3
        """);
    show(Language.ENGLISH);
    HeadlessFx.run(() -> window.select(Catalog.page("appearance/language")));
    assertEquals(
        1,
        HeadlessFx.call(() ->
            all(window.page())
                .filter(node ->
                    node instanceof Label label
                        && label.getText().equals("Applies at the next start."))
                .count()));
    HeadlessFx.run(() -> window.select(Catalog.page("agenda/content")));
    String key = "agenda.deadline_warning_days";
    assertEquals(
        "Key: agenda.deadline_warning_days\nIn Org: org-deadline-warning-days",
        HeadlessFx.call(() ->
            all(window.page())
                .filter(node -> node.getStyleClass().contains("preference-name"))
                .map(node -> (Label) node)
                .filter(label ->
                    label.getLabelFor() == window.editor(path(key)).orElseThrow().control())
                .findFirst()
                .orElseThrow()
                .getTooltip()
                .getText()));
    Button reset =
        HeadlessFx.call(() -> window.form(path(key)).resetButton(path(key)).orElseThrow());
    assertEquals("Use the default (14)", reset.getTooltip().getText());
    assertTrue(reset.isVisible());
    HeadlessFx.run(() -> {
      reset.requestFocus();
      reset.fire();
    });
    HeadlessFx.waitUntil("written", window::isIdle);
    assertFalse(files.read(files.preferencesFile()).contains("deadline_warning_days"));
    assertFalse(reset.isVisible());
    assertSame(control(key), focus());
  }
}
