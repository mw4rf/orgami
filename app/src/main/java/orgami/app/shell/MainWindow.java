package orgami.app.shell;

import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.MessagePane;
import orgami.app.controls.ThreePanes;
import orgami.app.i18n.Messages;
import orgami.app.platform.SystemMenu;
import orgami.app.theme.Theme;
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
  private final Commands commands;
  private final Messages messages;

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
    status = new StatusBar(messages);
    scene = new Scene(root, state.width(), state.height());
    root.setTop(
        new VBox(
            MenuBars.of(commands, messages, systemMenu, scene),
            style == StageStyle.EXTENDED ? header.inTitleBar() : header));
    root.setCenter(panes);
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
        scene.getWidth(), scene.getHeight(), stage.isFullScreen(), panes.layoutProperty().get());
  }

  /**
   * Shows a view in the middle pane.
   *
   * @param kind the command that shows this kind of view, marked in the header
   */
  public void showContent(String title, CommandId kind, Node content) {
    header.titleProperty().set(title);
    header.select(kind);
    panes.setContent(content);
  }

  public void showSidebar(Node sidebar) {
    panes.setSidebar(sidebar);
  }

  public void showInspector(Node inspector) {
    panes.setInspector(inspector);
  }

  public void showStatus(WindowStatus value) {
    status.show(value);
  }

  /** Shows the window without workspace. */
  private void showNoWorkspace() {
    Command choose = commands.get(CommandId.CHOOSE_WORKSPACE);
    Button button = new Button(choose.title());
    button.getStyleClass().add("primary-button");
    button.disableProperty().bind(choose.disabled());
    button.setOnAction(event -> choose.run());
    header.titleProperty().set("");
    header.select(null);
    panes.setContent(
        new MessagePane(
            messages.text("empty.workspace.title"), messages.text("empty.workspace.text"), button));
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
