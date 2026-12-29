package orgami.app.shell;

import java.util.Set;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.BannerBar;
import orgami.app.controls.MessagePane;
import orgami.app.controls.SheetPane;
import orgami.app.controls.ThreePanes;
import orgami.app.i18n.Messages;
import orgami.app.platform.SystemMenu;
import orgami.app.theme.Theme;
import orgami.app.views.Pages;
import orgami.engine.preferences.InterfacePreferences;

/**
 * The main window: menu bar, header, three panes and status bar (plan/UI.md §3). It starts empty
 * and complete, without a workspace; others then put their views in its panes. Used on the JavaFX
 * Application Thread.
 */
public final class MainWindow {
  private final Stage stage = new Stage();
  private final Scene scene;
  private final BorderPane root = new BorderPane();
  private final ThreePanes panes;
  private final WindowHeader header;
  private final StatusBar status;
  private final BannerBar banners;
  private final SheetPane sheets;
  private final Commands commands;
  private final Messages messages;
  private final ObjectProperty<Set<String>> sidebarGroups =
      new SimpleObjectProperty<>(this, "sidebarGroups");

  /** Builds the window without showing it. */
  public MainWindow(
      StageStyle requestedStyle,
      SystemMenu systemMenu,
      InterfacePreferences preferences,
      Messages messages,
      Commands commands,
      WindowState state) {
    this.messages = messages;
    this.commands = commands;
    // JavaFX would downgrade an unsupported style silently and leave our header bar in place.
    StageStyle style =
        requestedStyle == StageStyle.EXTENDED
                && !Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW)
            ? StageStyle.DECORATED
            : requestedStyle;

    header = new WindowHeader(commands, messages);
    panes =
        new ThreePanes(
            messages.text("window.sidebar-width"), messages.text("window.inspector-width"));
    panes.layoutProperty().set(state.panes());
    sidebarGroups.set(state.sidebarGroups());
    status = new StatusBar(messages);
    scene = new Scene(root, state.width(), state.height());
    root.setTop(
        new VBox(
            MenuBars.of(commands, messages, systemMenu, scene),
            style == StageStyle.EXTENDED ? header.inTitleBar() : header));
    VBox.setVgrow(panes, Priority.ALWAYS);
    banners = new BannerBar(messages);
    sheets = new SheetPane(new VBox(banners, panes));
    root.setCenter(sheets);
    root.setBottom(status);
    Theme.apply(scene, preferences);

    implementCommands();
    showNoWorkspace();

    stage.initStyle(style);
    stage.setTitle(messages.text("app.name"));
    stage.setMinWidth(WindowState.MIN_WIDTH);
    stage.setMinHeight(WindowState.MIN_HEIGHT);
    stage.setScene(scene);
    stage.setFullScreen(state.fullScreen());
    // Escape closes popovers and leaves fields; only the command leaves the full screen.
    stage.setFullScreenExitKeyCombination(KeyCombination.NO_MATCH);
    stage.setFullScreenExitHint("");
    // Else the first control has the focus ring before a key is pressed.
    root.requestFocus();
  }

  public Stage stage() {
    return stage;
  }

  public Commands commands() {
    return commands;
  }

  /** Returns what to give to the next window to make it look like this one. */
  public WindowState state() {
    return new WindowState(
        scene.getWidth(),
        scene.getHeight(),
        stage.isFullScreen(),
        panes.layoutProperty().get(),
        sidebarGroups.get());
  }

  /**
   * Shows a view in the middle pane.
   *
   * @param kind the command that shows this kind of view, marked in the header
   */
  public void showContent(String title, CommandId kind, Node content) {
    showTitle(title, kind);
    panes.setContent(content);
  }

  /** Changes the title of what the middle pane shows. */
  public void showTitle(String title, CommandId kind) {
    header.titleProperty().set(title);
    header.select(kind);
  }

  /** The groups of the sidebar that are not as at first; the sidebar keeps it up to date. */
  public ObjectProperty<Set<String>> sidebarGroupsProperty() {
    return sidebarGroups;
  }

  public void showSidebar(Node sidebar) {
    panes.setSidebar(sidebar);
  }

  public void showInspector(Node inspector) {
    panes.setInspector(inspector);
  }

  /** What the user must know, above the panes. */
  public BannerBar banners() {
    return banners;
  }

  /** What the user must answer, in front of the panes. */
  public SheetPane sheets() {
    return sheets;
  }

  public void showStatus(WindowStatus value) {
    status.show(value);
  }

  /** Shows the window without workspace. */
  private void showNoWorkspace() {
    showContent("", null, new Pages(commands, messages).welcome());
    panes.setSidebar(new MessagePane(messages.text("empty.sidebar.title"), ""));
    panes.setInspector(new MessagePane(messages.text("empty.inspector.title"), ""));
    status.show(WindowStatus.START);
  }

  private void implementCommands() {
    commands.on(CommandId.CLOSE_WINDOW, stage::close);
    commands.on(CommandId.QUIT, Platform::exit);
    commands.on(
        CommandId.MINIMIZE, () -> stage.setIconified(true), stage.fullScreenProperty().not());
    commands.on(CommandId.FULL_SCREEN, () -> stage.setFullScreen(!stage.isFullScreen()));
    commands.on(CommandId.TOGGLE_SIDEBAR, panes::toggleSidebar);
    commands.on(CommandId.TOGGLE_INSPECTOR, panes::toggleInspector);
    commands.on(CommandId.SEARCH, header.search()::requestFocus);
  }
}
