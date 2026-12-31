package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javafx.application.ColorScheme;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Text;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemMenu;
import orgami.app.shell.WindowTop.MenuPlace;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.Typeface;
import orgami.app.theme.Theme;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.MenuPreferences;
import orgami.engine.preferences.MenuPreferences.Form;

/** The menus in the window: in a row, or behind a button ({@code ui.menu}). */
@ExtendWith(HeadlessFx.class)
class MenuPlaceTest {
  private static final MenuPreferences ROW = new MenuPreferences(true, Form.BAR);
  private static final MenuPreferences BUTTON = new MenuPreferences(true, Form.BUTTON);

  private MainWindow window;
  private Stage stage;
  private Scene scene;

  @AfterEach
  void close() {
    if (stage != null) {
      HeadlessFx.run(stage::hide);
    }
  }

  private static InterfacePreferences with(Layout layout, MenuPreferences menu) {
    return InterfacePreferences.DEFAULTS.with(layout).with(menu);
  }

  private void open(InterfacePreferences preferences, Language language, double width) {
    Messages messages = Messages.load(language);
    window =
        fx(() ->
            new MainWindow(
                StageStyle.EXTENDED,
                () -> false,
                preferences,
                messages,
                new Commands(messages, Map.of()),
                WindowState.DEFAULT));
    stage = window.stage();
    scene = fx(stage::getScene);
    HeadlessFx.show(stage, width, 600);
    HeadlessFx.awaitLayout(scene);
  }

  private void follow(InterfacePreferences preferences) {
    HeadlessFx.run(() -> window.follow(preferences));
    HeadlessFx.awaitLayout(scene);
  }

  private WindowTop top() {
    return EntryWindow.all(scene.getRoot())
        .filter(WindowTop.class::isInstance)
        .map(WindowTop.class::cast)
        .findFirst()
        .orElseThrow();
  }

  /** The names of the menus of the row; empty if there is no row. */
  private List<String> row() {
    return fx(() ->
        scene.lookup(".menu-bar") instanceof MenuBar bar
            ? bar.getMenus().stream().map(Menu::getText).toList()
            : List.of());
  }

  /** The names of the menus behind the button; empty if there is no button. */
  private List<String> behind() {
    return fx(() ->
        top().menuButton().getScene() == null
            ? List.of()
            : top().menuButton().getItems().stream().map(MenuItem::getText).toList());
  }

  private static final List<String> NAMES =
      List.of("File", "Edit", "Entry", "Format", "View", "Window", "Help");

  @ParameterizedTest
  @CsvSource({
    "MACOS, false, BAR, SYSTEM",
    "MACOS, false, BUTTON, SYSTEM",
    "MACOS, true, BAR, ROW",
    "MACOS, true, BUTTON, BUTTON",
    "WINDOWS, false, BAR, ROW",
    "WINDOWS, true, BAR, ROW",
    "WINDOWS, false, BUTTON, BUTTON",
    "LINUX, false, BAR, ROW",
    "LINUX, false, BUTTON, BUTTON",
  })
  void theMenusAreWhereTheSystemAndThePreferencesPutThem(
      OperatingSystem system, boolean inWindow, Form form, MenuPlace place) {
    assertEquals(place, MenuPlace.of(SystemMenu.of(system), new MenuPreferences(inWindow, form)));
  }

  @Test
  void theMenuBarOfTheSystemIsAskedForOnlyWhereTheMenusAreInIt() {
    for (boolean system : List.of(true, false)) {
      Messages messages = Messages.load(Language.ENGLISH);
      MainWindow one =
          fx(() ->
              new MainWindow(
                  StageStyle.EXTENDED,
                  () -> system,
                  InterfacePreferences.DEFAULTS,
                  messages,
                  new Commands(messages, Map.of()),
                  WindowState.DEFAULT));
      MenuBar bar = fx(() -> (MenuBar) one.stage().getScene().lookup(".menu-bar"));
      assertEquals(system, bar.isUseSystemMenuBar());
      if (system) {
        HeadlessFx.run(() -> one.follow(with(Layout.JOURNAL, ROW)));
        assertFalse(bar.isUseSystemMenuBar());
        assertEquals(bar, fx(() -> one.stage().getScene().lookup(".menu-row .menu-bar")));
        HeadlessFx.run(() -> one.follow(InterfacePreferences.DEFAULTS));
        assertTrue(bar.isUseSystemMenuBar());
      }
    }
  }

  /**
   * JavaFX makes the buttons of a row for a menu bar that is told so outside a window, and does not
   * take them back. The headless platform has no menu bar of the system: this is only the order.
   */
  @Test
  void theMenuBarIsGivenToTheSystemOnceItIsInTheWindowWithItsMenus() {
    Messages messages = Messages.load(Language.ENGLISH);
    window =
        fx(() ->
            new MainWindow(
                StageStyle.EXTENDED,
                () -> true,
                InterfacePreferences.DEFAULTS,
                messages,
                new Commands(messages, Map.of()),
                WindowState.DEFAULT));
    stage = window.stage();
    scene = fx(stage::getScene);
    HeadlessFx.show(stage, 1000, 600);
    MenuBar bar = fx(() -> (MenuBar) scene.lookup(".menu-bar"));
    List<String> given = new ArrayList<>();
    HeadlessFx.run(() ->
        bar.useSystemMenuBarProperty()
            .subscribe((_, system) -> {
              if (system) {
                given.add((bar.getScene() == scene) + " " + bar.getMenus().size());
              }
            }));
    for (MenuPreferences menu : List.of(BUTTON, ROW)) {
      follow(with(Layout.JOURNAL, menu));
      follow(InterfacePreferences.DEFAULTS);
    }
    assertEquals(List.of("true 7", "true 7"), given);
  }

  @ParameterizedTest
  @EnumSource
  void theSameMenusGoFromTheRowToTheButtonAndBack(Layout layout) {
    open(with(layout, ROW), Language.ENGLISH, 1000);
    assertEquals(NAMES, row());
    assertEquals(List.of(), behind());

    follow(with(layout, BUTTON));
    assertEquals(List.of(), row());
    assertEquals(NAMES, behind());
    Bounds button = boundsOf(".main-menu-button");
    String bar = layout == Layout.JOURNAL ? ".top-bar" : ".window-header";
    assertTrue(boundsOf(bar).getMaxX() <= button.getMinX() + 0.5, "after the bar");
    assertTrue(button.getMaxX() <= fx(scene::getWidth) + 0.5, "in the window");
    assertTrue(button.getMinX() - lastOfTheBar(layout) <= 12.5, "beside that of the panel");

    follow(with(layout, ROW));
    assertEquals(NAMES, row());
    assertEquals(List.of(), behind());
  }

  /** Where the last button of the bar ends. */
  private double lastOfTheBar(Layout layout) {
    String bar = layout == Layout.JOURNAL ? ".top-bar" : ".window-header";
    return fx(() ->
        EntryWindow.all(scene.lookup(bar))
            .filter(Button.class::isInstance)
            .filter(node -> node.getStyleClass().contains("icon-button") && node.isVisible())
            .mapToDouble(node -> node.localToScene(node.getLayoutBounds()).getMaxX())
            .max()
            .orElseThrow());
  }

  /** The button after the bar does not push the tabs out of the middle. */
  @Test
  void theTabsStayInTheMiddleOfTheWindow() {
    open(with(Layout.JOURNAL, ROW), Language.ENGLISH, 1000);
    for (MenuPreferences menu : List.of(ROW, BUTTON)) {
      follow(with(Layout.JOURNAL, menu));
      Bounds tabs = boundsOf(".top-bar-tabs");
      assertEquals(500, (tabs.getMinX() + tabs.getMaxX()) / 2, 1, menu.toString());
    }
  }

  /** Two owners of a menu would run its command twice, and none not at all. */
  @Test
  void aShortcutRunsItsCommandOnceWhereverTheMenusAre() {
    open(with(Layout.JOURNAL, ROW), Language.ENGLISH, 1000);
    AtomicInteger runs = new AtomicInteger();
    HeadlessFx.run(() -> window.commands().on(CommandId.CAPTURE, runs::incrementAndGet));
    int expected = 0;
    for (MenuPreferences menu : List.of(ROW, BUTTON, ROW, BUTTON)) {
      for (Layout layout : List.of(Layout.JOURNAL, Layout.PANES)) {
        follow(with(layout, menu));
        HeadlessFx.typeShortcut(KeyCode.N);
        assertEquals(++expected, runs.get(), menu + " in " + layout);
      }
    }
  }

  @Test
  void theButtonOpensTheMenusAndLeavesTheKeyboardWhereItIs() {
    open(with(Layout.PANES, BUTTON), Language.ENGLISH, 1000);
    HeadlessFx.run(window::startSearch);
    Node field = fx(scene::getFocusOwner);
    HeadlessFx.click(fx(() -> top().menuButton()));
    HeadlessFx.waitUntil("menus", () -> top().menuButton().isShowing());
    assertEquals(field, fx(scene::getFocusOwner));
    MenuItem selectAll =
        fx(() ->
            top().menuButton().getItems().stream()
                .flatMap(menu -> ((Menu) menu).getItems().stream())
                .filter(item -> "Select All".equals(item.getText()))
                .findFirst()
                .orElseThrow());
    assertFalse(fx(selectAll::isDisable), "it is for the field");
    HeadlessFx.run(() -> top().menuButton().hide());
  }

  @Test
  void theKeyOfTheMenusOpensTheButton() {
    open(with(Layout.JOURNAL, BUTTON), Language.ENGLISH, 1000);
    boolean mac = OperatingSystem.current() == OperatingSystem.MACOS;
    HeadlessFx.run(() ->
        scene
            .getRoot()
            .fireEvent(
                new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F10, false, mac, false, false)));
    assertTrue(fx(() -> top().menuButton().isShowing()));
    HeadlessFx.run(() -> top().menuButton().hide());
  }

  /** The button that had the icon of the menus opens the sidebar. */
  @Test
  void theSidebarHasItsOwnIcon() {
    open(with(Layout.JOURNAL, BUTTON), Language.ENGLISH, 1000);
    String menus = fx(() -> path(".main-menu-button"));
    assertNotNull(menus);
    assertFalse(menus.equals(fx(() -> path(".top-bar-sidebar"))));
    assertTrue(fx(() -> scene.lookup(".top-bar-sidebar .icon").getScaleX()) < 0, "from the right");
  }

  private String path(String button) {
    return ((SVGPath) scene.lookup(button + " .icon-shape")).getContent();
  }

  @ParameterizedTest
  @CsvSource({
    "JOURNAL, 640, 1.0, SYSTEM",
    "JOURNAL, 640, 1.3, WIDE",
    "PANES, 640, 1.3, WIDE",
    "STRIP, 300, 1.0, SYSTEM",
    "STRIP, 300, 1.0, WIDE",
  })
  void noNameIsCutInANarrowWindow(Layout layout, double width, double scale, Typeface font) {
    for (MenuPreferences menu : List.of(ROW, BUTTON)) {
      open(font.in(with(layout, menu).withFontScale(scale)), Language.FRENCH, width);
      HeadlessFx.run(() -> stage.setWidth(width));
      HeadlessFx.awaitLayout(scene);
      assertTrue(boundsOf(".bar-row").getMaxX() <= width + 0.5, "the bar ends in the window");
      if (menu.equals(ROW)) {
        for (Node name : fx(() -> scene.getRoot().lookupAll(".menu-bar .menu-button"))) {
          assertTrue(boundsOf(name).getMaxX() <= width, "in the window");
          Labeled label = fx(() -> (Labeled) name.lookup(".label"));
          assertEquals(
              fx(label::getText), fx(() -> ((Text) label.lookup(".text")).getText()), "whole");
        }
      } else {
        Bounds button = boundsOf(".main-menu-button");
        assertTrue(button.getWidth() > 0 && button.getMaxX() <= width + 0.5, "in the window");
        assertTrue(lastOfTheBar(layout) <= button.getMinX() + 0.5, "beside the others");
      }
      HeadlessFx.run(stage::hide);
    }
  }

  /**
   * The title bar that the application makes. The headless platform has no extended window: the
   * rows are arranged as in one, without the buttons of the system.
   */
  @ParameterizedTest
  @CsvSource({
    "BAR, WIDE, .menu-row, .bar-row",
    "BAR, STRIP, .bar-row, .menu-row",
    "BUTTON, WIDE, .bar-row, ",
    "BUTTON, STRIP, .bar-row, ",
  })
  void theFirstRowIsTheTitleBar(Form form, Arrangement.Frame frame, String first, String second) {
    Messages messages = Messages.load(Language.ENGLISH);
    Commands commands = new Commands(messages, Map.of());
    WindowHeader header = fx(() -> new WindowHeader(commands, messages));
    stage =
        fx(() -> {
          BorderPane root = new BorderPane();
          Scene made = new Scene(root, 1000, 300);
          WindowTop rows =
              new WindowTop(
                  MenuBars.of(commands, messages, () -> true, made),
                  header,
                  messages,
                  () -> true,
                  made,
                  true,
                  OperatingSystem.MACOS);
          root.setTop(rows);
          Theme.apply(made, InterfacePreferences.DEFAULTS.with(Layout.PANES));
          // From the menu bar of the system, and from the other order.
          rows.arrange(header, Arrangement.Frame.WIDE, MenuPreferences.DEFAULTS);
          rows.arrange(header, Arrangement.Frame.WIDE, ROW);
          rows.arrange(header, Arrangement.Frame.STRIP, ROW);
          rows.arrange(header, frame, new MenuPreferences(true, form));
          Stage one = new Stage();
          one.setScene(made);
          return one;
        });
    HeadlessFx.show(stage, 1000, 300);
    scene = fx(stage::getScene);
    HeadlessFx.awaitLayout(scene);

    Node title =
        fx(() ->
            EntryWindow.all(scene.getRoot())
                .filter(HeaderBar.class::isInstance)
                .findFirst()
                .orElseThrow());
    assertEquals(title, fx(() -> scene.lookup(first).getParent()));
    assertEquals(0, boundsOf(first).getMinY(), 0.5);
    assertTrue(fx(() -> ((Region) scene.lookup(first)).getWidth()) >= 999, "as wide as the bar");
    if (second == null) {
      assertNull(fx(() -> scene.lookup(".menu-row")));
    } else {
      assertEquals(boundsOf(first).getMaxY(), boundsOf(second).getMinY(), 1.5);
    }
    Snapshots.save(("menus-title-" + form + "-" + frame).toLowerCase(Locale.ROOT), scene);
  }

  private Bounds boundsOf(String type) {
    return boundsOf(fx(() -> scene.lookup(type)));
  }

  private static Bounds boundsOf(Node node) {
    return fx(() -> node.localToScene(node.getLayoutBounds()));
  }

  // --- To be looked at -----------------------------------------------------------------

  /** A menu is a window of its own; it opens in the appearance of the one it belongs to. */
  @ParameterizedTest
  @CsvSource({"LIGHT, BAR", "DARK, BAR", "LIGHT, BUTTON", "DARK, BUTTON"})
  void openMenuHasTheAppearanceOfTheWindow(ColorScheme scheme, Form form) {
    open(with(Layout.JOURNAL, new MenuPreferences(true, form)), Language.ENGLISH, 1000);
    ColorScheme other = scheme == ColorScheme.DARK ? ColorScheme.LIGHT : ColorScheme.DARK;
    for (ColorScheme next : List.of(scheme, other, scheme)) {
      HeadlessFx.run(() -> scene.getPreferences().setColorScheme(next));
      HeadlessFx.awaitLayout(scene);
      Scene popup = openFirst(form);
      Color text = fx(() -> (Color) ((Text) popup.getRoot().lookup(".text")).getFill());
      assertEquals(next == ColorScheme.DARK, text.getBrightness() > 0.5, next + ": " + text);
      HeadlessFx.run(() -> {
        if (form == Form.BUTTON) {
          top().menuButton().hide();
        } else {
          ((MenuBar) scene.lookup(".menu-bar")).getMenus().getFirst().hide();
        }
      });
    }
  }

  private Scene openFirst(Form form) {
    HeadlessFx.run(() -> {
      if (form == Form.BUTTON) {
        top().menuButton().show();
      } else {
        ((MenuBar) scene.lookup(".menu-bar")).getMenus().getFirst().show();
      }
    });
    HeadlessFx.awaitLayout(scene);
    return fx(() ->
        Window.getWindows().stream()
            .filter(PopupWindow.class::isInstance)
            .map(Window::getScene)
            .findFirst()
            .orElseThrow());
  }

  @Test
  void images() {
    for (Layout layout : List.of(Layout.JOURNAL, Layout.PANES, Layout.STRIP)) {
      for (MenuPreferences menu : List.of(ROW, BUTTON)) {
        open(with(layout, menu), Language.FRENCH, layout == Layout.STRIP ? 360 : 1000);
        String name = ("menus-" + layout + "-" + menu.form()).toLowerCase(Locale.ROOT);
        Snapshots.save(name, scene);
        if (layout != Layout.STRIP) {
          Scene popup = openFirst(menu.form());
          Snapshots.save(name + "-open", popup);
          Snapshots.save(name + "-pressed", scene);
        }
        HeadlessFx.run(stage::hide);
      }
    }
  }
}
