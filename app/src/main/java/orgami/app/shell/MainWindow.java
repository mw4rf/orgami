package orgami.app.shell;

import java.util.Locale;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.HeaderDragType;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import orgami.app.platform.SystemMenu;

/** The main window: navigation, content and detail panes, with placeholder content. */
final class MainWindow {
  private static final String TITLE = "orgami";

  private final Stage stage = new Stage();
  private final Scene scene;

  /** Builds the window without showing it. Runs on the JavaFX Application Thread. */
  MainWindow(StageStyle requestedStyle, SystemMenu systemMenu) {
    // JavaFX would downgrade an unsupported style silently and leave our header bar in place.
    StageStyle style =
        requestedStyle == StageStyle.EXTENDED
                && !Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW)
            ? StageStyle.DECORATED
            : requestedStyle;

    VBox top = new VBox(menuBar(systemMenu));
    if (style == StageStyle.EXTENDED) {
      top.getChildren().addFirst(headerBar());
    }
    BorderPane root = new BorderPane(panes());
    root.setTop(top);

    scene = new Scene(root, 1200, 760);
    // The scene preference follows the system unless it is overridden.
    scene.getPreferences().colorSchemeProperty().subscribe(scheme -> apply(Theme.of(scheme)));

    stage.initStyle(style);
    stage.setTitle(TITLE);
    stage.setMinWidth(640);
    stage.setMinHeight(400);
    stage.setScene(scene);
  }

  Stage stage() {
    return stage;
  }

  private void apply(Theme theme) {
    scene.getStylesheets().setAll(theme.url());
  }

  private static HeaderBar headerBar() {
    Label title = new Label(TITLE);
    HeaderBar.setDragType(title, HeaderDragType.DRAGGABLE);
    HeaderBar headerBar = new HeaderBar(null, title, null);
    headerBar.getStyleClass().add("header-bar");
    return headerBar;
  }

  private MenuBar menuBar(SystemMenu systemMenu) {
    MenuItem close = new MenuItem("Close Window");
    close.setAccelerator(KeyCombination.valueOf("Shortcut+W"));
    close.setOnAction(event -> stage.close());
    Menu file = new Menu("File", null, close);
    if (!systemMenu.providesQuit()) {
      MenuItem quit = new MenuItem("Quit");
      quit.setAccelerator(KeyCombination.valueOf("Shortcut+Q"));
      quit.setOnAction(event -> Platform.exit());
      file.getItems().add(quit);
    }
    MenuBar menuBar = new MenuBar(file);
    // Ignored on systems without a system menu bar.
    menuBar.setUseSystemMenuBar(true);
    return menuBar;
  }

  private static SplitPane panes() {
    Node navigation = pane("Navigation", 160);
    Node content = pane("Content", 280);
    Node detail = pane("Detail", 180);
    SplitPane panes = new SplitPane(navigation, content, detail);
    panes.setDividerPositions(0.2, 0.76);
    // Resizing the window resizes the content; the side panes keep their width.
    SplitPane.setResizableWithParent(navigation, false);
    SplitPane.setResizableWithParent(detail, false);
    return panes;
  }

  private static Node pane(String name, double minWidth) {
    StackPane pane = new StackPane(new Label(name));
    pane.getStyleClass().add(name.toLowerCase(Locale.ROOT) + "-pane");
    pane.setMinWidth(minWidth);
    return pane;
  }
}
