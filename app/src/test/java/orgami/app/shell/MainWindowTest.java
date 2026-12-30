package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Control;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Background;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.PaneLayout;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.DecodedPng;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.engine.preferences.InterfacePreferences;

@ExtendWith(HeadlessFx.class)
class MainWindowTest {
  private MainWindow window;
  private Stage stage;
  private Scene scene;

  private void show(Messages messages, WindowState state, double width, double height) {
    // The menu of the system is fixed so that the tests see the same window on every host.
    window =
        HeadlessFx.call(() ->
            new MainWindow(
                StageStyle.EXTENDED,
                () -> false,
                InterfacePreferences.DEFAULTS,
                messages,
                new Commands(messages, Map.of()),
                state));
    stage = window.stage();
    scene = HeadlessFx.call(stage::getScene);
    HeadlessFx.show(stage, width, height);
  }

  private void show() {
    show(Messages.load(Language.ENGLISH), WindowState.DEFAULT, 1000, 700);
  }

  /** Records how long the window takes; the limit only says that nothing waits for a workspace. */
  @Test
  void startsEmptyAtOnce() {
    long start = System.nanoTime();
    show();
    long millis = (System.nanoTime() - start) / 1_000_000;

    System.out.println("MainWindow: built, shown and laid out in " + millis + " ms (headless)");
    assertTrue(millis < 5_000, millis + " ms");
    assertEquals(
        List.of("No folder yet"),
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".content-pane .message-title").stream()
                .map(node -> ((Labeled) node).getText())
                .toList()));
    assertEquals(
        "root", HeadlessFx.call(() -> scene.getFocusOwner() == scene.getRoot() ? "root" : "other"));
  }

  @Test
  void showsThreePanesSideBySide() {
    show();

    Bounds sidebar = boundsOf(".sidebar-pane");
    Bounds content = boundsOf(".content-pane");
    Bounds inspector = boundsOf(".inspector-pane");
    assertEquals(PaneLayout.DEFAULT.sidebarWidth(), sidebar.getWidth(), 1);
    assertEquals(PaneLayout.DEFAULT.inspectorWidth(), inspector.getWidth(), 1);
    assertEquals(sidebar.getMaxX(), content.getMinX(), 0.01);
    assertEquals(content.getMaxX(), inspector.getMinX(), 0.01);
    assertEquals(HeadlessFx.call(scene::getWidth), inspector.getMaxX(), 0.01);
  }

  @Test
  void dividersResizeThePanesWithThePointerAndTheKeyboard() {
    show();
    double width = boundsOf(".sidebar-pane").getWidth();
    double contentRight = boundsOf(".content-pane").getMaxX();
    List<Node> dividers = HeadlessFx.call(() -> divided());

    HeadlessFx.drag(dividers.getFirst(), 60, 0);
    HeadlessFx.awaitLayout(scene);
    assertEquals(width + 60, boundsOf(".sidebar-pane").getWidth(), 1);
    assertEquals(contentRight, boundsOf(".content-pane").getMaxX(), 1);

    double inspector = boundsOf(".inspector-pane").getWidth();
    HeadlessFx.run(() -> dividers.get(1).requestFocus());
    HeadlessFx.type(KeyCode.RIGHT);
    HeadlessFx.awaitLayout(scene);
    assertEquals(inspector - 16, boundsOf(".inspector-pane").getWidth(), 1);
    assertEquals(
        inspector - 16,
        HeadlessFx.call(
            () -> (double) dividers.get(1).queryAccessibleAttribute(AccessibleAttribute.VALUE)),
        1);
    assertEquals(
        new PaneLayout(true, width + 60, true, inspector - 16),
        HeadlessFx.call(() -> window.state().panes()));
  }

  @Test
  void shortcutsHideAndShowThePanesAndTheStateRemembersIt() {
    show();
    HeadlessFx.run(() -> window.commands().get(CommandId.TOGGLE_SIDEBAR).run());
    HeadlessFx.run(() -> window.commands().get(CommandId.TOGGLE_INSPECTOR).run());
    HeadlessFx.awaitLayout(scene);

    assertFalse(HeadlessFx.call(() -> scene.lookup(".sidebar-pane").isVisible()));
    assertFalse(HeadlessFx.call(() -> scene.lookup(".inspector-pane").isVisible()));
    assertEquals(HeadlessFx.call(scene::getWidth), boundsOf(".content-pane").getWidth(), 0.01);

    WindowState state = HeadlessFx.call(window::state);
    HeadlessFx.run(stage::close);
    show(Messages.load(Language.ENGLISH), state, 1000, 700);
    assertFalse(HeadlessFx.call(() -> scene.lookup(".sidebar-pane").isVisible()));

    HeadlessFx.run(() -> window.commands().get(CommandId.TOGGLE_SIDEBAR).run());
    HeadlessFx.awaitLayout(scene);
    assertEquals(PaneLayout.DEFAULT.sidebarWidth(), boundsOf(".sidebar-pane").getWidth(), 1);
  }

  @Test
  void theStateIsToldAfterEachChangeAndRestored() {
    show();
    List<WindowState> told = new ArrayList<>();
    HeadlessFx.run(() -> {
      window.onStateChange(told::add);
      stage.setX(40);
      stage.setY(60);
      stage.setWidth(900);
    });
    HeadlessFx.run(() -> window.commands().get(CommandId.TOGGLE_SIDEBAR).run());
    HeadlessFx.awaitLayout(scene);
    WindowState last = HeadlessFx.call(told::getLast);
    assertEquals(HeadlessFx.call(window::state), last);
    assertEquals(Optional.of(new WindowState.Position(40, 60)), last.position());
    assertEquals(900, last.width());

    // The size of the full screen is not that of the window.
    HeadlessFx.run(() -> stage.setFullScreen(true));
    HeadlessFx.awaitLayout(scene);
    WindowState full = HeadlessFx.call(window::state);
    assertTrue(full.fullScreen());
    assertEquals(900, full.width());
    assertEquals(last.position(), full.position());
    HeadlessFx.run(stage::hide);

    // Not shown by the helper of the tests, which puts every window in the corner.
    MainWindow next =
        HeadlessFx.call(() ->
            new MainWindow(
                StageStyle.EXTENDED,
                () -> false,
                InterfacePreferences.DEFAULTS,
                Messages.load(Language.ENGLISH),
                new Commands(Messages.load(Language.ENGLISH), Map.of()),
                last));
    assertEquals(40, HeadlessFx.call(next.stage()::getX));
    assertEquals(60, HeadlessFx.call(next.stage()::getY));
  }

  @Test
  void aNarrowWindowKeepsItsContentAndItsControls() {
    show(Messages.load(Language.FRENCH), WindowState.DEFAULT, WindowState.MIN_WIDTH, 420);

    assertTrue(boundsOf(".content-pane").getWidth() >= 400);
    assertFalse(HeadlessFx.call(() -> scene.lookup(".inspector-pane").isVisible()));
    double right = HeadlessFx.call(scene::getWidth);
    assertEquals(right, boundsOf(".window-header").getWidth());
    assertEquals(right, boundsOf(".content-pane").getMaxX());
    for (Bounds bounds :
        HeadlessFx.call(() ->
            ((Region) scene.lookup(".window-header"))
                .getChildrenUnmodifiable().stream()
                    .filter(Node::isVisible)
                    .map(node -> node.localToScene(node.getLayoutBounds()))
                    .toList())) {
      assertTrue(bounds.getMaxX() <= right, "" + bounds);
    }
    Snapshots.save("window-empty-narrow", scene);
  }

  @Test
  void shortcutsRunCommands() {
    show();
    HeadlessFx.typeShortcut(KeyCode.F);
    assertTrue(HeadlessFx.call(() -> scene.getFocusOwner() instanceof TextInputControl));

    HeadlessFx.typeShortcut(KeyCode.W);
    assertFalse(HeadlessFx.call(stage::isShowing));
  }

  @Test
  void theFullScreenIsLeftByTheCommandAndNotByEscape() {
    show();
    Command fullScreen = window.commands().get(CommandId.FULL_SCREEN);

    HeadlessFx.run(fullScreen::run);
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(HeadlessFx.call(stage::isFullScreen));
    HeadlessFx.run(fullScreen::run);
    assertFalse(HeadlessFx.call(stage::isFullScreen));
  }

  @Test
  void theMenuBarHasEveryCommandOnceDisabledWhenItDoesNothing() {
    show();
    List<MenuItem> items = HeadlessFx.call(this::menuItems);

    for (Command command : HeadlessFx.call(() -> window.commands().all())) {
      List<MenuItem> found =
          items.stream().filter(item -> command.title().equals(title(item))).toList();
      assertEquals(command.present().get() ? 1 : 0, found.size(), command.id().action());
      if (found.isEmpty()) {
        continue;
      }
      assertEquals(command.disabled().get(), found.getFirst().isDisable(), command.id().action());
      assertEquals(command.shortcut().orElse(null), found.getFirst().getAccelerator());
    }
    assertTrue(HeadlessFx.call(() -> window.commands().get(CommandId.CAPTURE).disabled().get()));
  }

  @Test
  void aboutSaysTheVersionsAndGoesAway() {
    show();
    HeadlessFx.run(() -> window.commands().get(CommandId.ABOUT).run());
    Set<Node> shown = HeadlessFx.call(() -> scene.getRoot().lookupAll(".sheet .label"));
    List<String> texts =
        HeadlessFx.call(() -> shown.stream().map(node -> ((Labeled) node).getText()).toList());
    assertTrue(texts.contains("orgami"), "" + texts);
    assertTrue(texts.contains("Started from its sources, without a version"), "" + texts);
    assertTrue(
        texts.stream().anyMatch(text -> text.startsWith("Java " + Runtime.version().feature())),
        "" + texts);
    assertTrue(HeadlessFx.call(() -> window.sheets().openProperty().get()));

    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(HeadlessFx.call(() -> window.sheets().openProperty().get()));
  }

  /**
   * Shows the window in a language of brackets: a text without them does not come from a bundle.
   */
  @Test
  void everyTextComesFromTheMessages() {
    show(new Messages(Language.ENGLISH, key -> "[" + key + "]"), WindowState.DEFAULT, 1000, 700);
    HeadlessFx.run(() -> {
      window.showStatus(
          new WindowStatus(
              new WindowStatus.Loaded(3, 2, 1),
              WindowStatus.Safety.ATTENTION,
              WindowStatus.Settings.GOOD));
    });
    HeadlessFx.awaitLayout(scene);

    List<String> texts = HeadlessFx.call(this::texts);
    assertTrue(texts.size() > 60, "" + texts.size());
    assertEquals(
        List.of(),
        texts.stream().filter(text -> !text.isEmpty() && !text.startsWith("[")).toList());
  }

  @Test
  void everyControlIsReachedByTheTabKeyAndHasAName() {
    show();
    HeadlessFx.type(KeyCode.TAB);
    Set<Node> visited = new HashSet<>();
    Node focused = HeadlessFx.call(scene::getFocusOwner);
    while (visited.add(focused)) {
      Node control = focused;
      if (control != scene.getRoot()) {
        assertTrue(HeadlessFx.call(() -> isNamed(control)), "no name: " + control);
        assertTrue(HeadlessFx.call(control::isFocusVisible), "no ring: " + control);
      }
      HeadlessFx.type(KeyCode.TAB);
      focused = HeadlessFx.call(scene::getFocusOwner);
    }

    Set<Node> controls =
        HeadlessFx.call(() ->
            new HashSet<>(
                all(scene.getRoot())
                    .filter(node -> node.isFocusTraversable() && !node.isDisabled())
                    .filter(node -> !(node instanceof MenuBar))
                    .toList()));
    assertTrue(controls.size() >= 5, "" + controls);
    controls.removeAll(visited);
    assertEquals(Set.of(), controls);
  }

  @Test
  void changingTheAppearanceRestylesTheWindow() {
    show();
    List<String> stylesheets = HeadlessFx.call(() -> List.copyOf(scene.getStylesheets()));
    Background light = sidebarBackground();

    selectScheme(ColorScheme.DARK);
    assertNotEquals(light, sidebarBackground());

    selectScheme(ColorScheme.LIGHT);
    assertEquals(light, sidebarBackground());
    assertEquals(stylesheets, HeadlessFx.call(() -> List.copyOf(scene.getStylesheets())));
  }

  @Test
  void extendedStyleFallsBackToDecoratedWhereUnsupported() {
    // The headless platform has no extended windows, whatever the host.
    assertFalse(HeadlessFx.call(() -> Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW)));
    show();

    assertEquals(StageStyle.DECORATED, HeadlessFx.call(stage::getStyle));
    assertTrue(
        HeadlessFx.call(() -> all(scene.getRoot()).noneMatch(HeaderBar.class::isInstance)),
        "header bar in a decorated window");
  }

  @Test
  void rendersInBothAppearances() throws IOException {
    show();
    Snapshots.Images images = Snapshots.save("window-empty", scene);

    DecodedPng light = DecodedPng.decode(Files.readAllBytes(images.light()));
    DecodedPng dark = DecodedPng.decode(Files.readAllBytes(images.dark()));
    for (DecodedPng image : List.of(light, dark)) {
      assertEquals(HeadlessFx.call(scene::getWidth), image.width());
      assertEquals(HeadlessFx.call(scene::getHeight), image.height());
      assertTrue(Arrays.stream(image.argb()).distinct().count() > 1, "uniform image");
    }
    assertFalse(Arrays.equals(light.argb(), dark.argb()), "same image in light and dark");
  }

  private List<Node> divided() {
    return scene.getRoot().lookupAll(".pane-divider").stream()
        .sorted((a, b) -> Double.compare(a.getLayoutX(), b.getLayoutX()))
        .toList();
  }

  private Bounds boundsOf(String selector) {
    return HeadlessFx.call(() -> {
      Node node = scene.lookup(selector);
      return node.localToScene(node.getLayoutBounds());
    });
  }

  private void selectScheme(ColorScheme scheme) {
    HeadlessFx.run(() -> scene.getPreferences().setColorScheme(scheme));
    HeadlessFx.awaitLayout(scene);
  }

  private Background sidebarBackground() {
    return HeadlessFx.call(() -> ((Region) scene.lookup(".sidebar-pane")).getBackground());
  }

  private static boolean isNamed(Node node) {
    Object text = node.queryAccessibleAttribute(AccessibleAttribute.TEXT);
    return node.getAccessibleText() != null || text != null && !text.toString().isBlank();
  }

  private List<MenuItem> menuItems() {
    return ((MenuBar) scene.lookup(".menu-bar"))
        .getMenus().stream()
            .flatMap(MainWindowTest::withItems)
            .filter(item -> !(item instanceof SeparatorMenuItem))
            .toList();
  }

  private static Stream<MenuItem> withItems(MenuItem item) {
    return item instanceof Menu menu
        ? Stream.concat(
            Stream.of(menu), menu.getItems().stream().flatMap(MainWindowTest::withItems))
        : Stream.of(item);
  }

  /** In a menu inside a menu the item leaves out what the name of its menu says. */
  private static String title(MenuItem item) {
    Menu parent = item.getParentMenu();
    return parent != null && parent.getParentMenu() != null
        ? parent.getText() + ": " + item.getText()
        : item.getText();
  }

  /** Everything that a user reads or hears in the window. */
  private List<String> texts() {
    List<String> texts = new ArrayList<>();
    texts.add(stage.getTitle());
    menuItems().forEach(item -> texts.add(item.getText()));
    all(scene.getRoot())
        .forEach(node -> {
          if (node.getAccessibleText() != null) {
            texts.add(node.getAccessibleText());
          }
          if (node instanceof Labeled labeled) {
            texts.add(labeled.getText());
          }
          if (node instanceof Text text) {
            texts.add(text.getText());
          }
          if (node instanceof TextInputControl input) {
            texts.add(input.getPromptText());
          }
          if (node instanceof Control control && control.getTooltip() != null) {
            texts.add(control.getTooltip().getText());
          }
        });
    return texts;
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(MainWindowTest::all))
        : Stream.of(node);
  }
}
