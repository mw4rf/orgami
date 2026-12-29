package orgami.app.shell;

import java.util.Locale;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;

/**
 * The line under the panes: state of the workspace on the left, safety of the files on the right.
 */
final class StatusBar extends HBox {
  private final Messages messages;
  private final Label workspace = new Label();
  private final Hyperlink diagnostics = new Hyperlink();
  private final Hyperlink settings = new Hyperlink();
  private final Label restart = new Label();
  private final Label safety = new Label();
  private Runnable onDiagnostics = () -> {};
  private Runnable onSettings = () -> {};

  StatusBar(Messages messages) {
    this.messages = messages;
    getStyleClass().add("status-bar");
    diagnostics.getStyleClass().add("status-notice");
    safety.getStyleClass().add("status-notice");
    Region space = new Region();
    HBox.setHgrow(space, Priority.ALWAYS);
    // The counts give way before the state of the files does.
    workspace.setMinWidth(0);
    diagnostics.setMinWidth(0);
    safety.setMinWidth(Region.USE_PREF_SIZE);
    settings.getStyleClass().add("status-notice");
    settings.setMinWidth(0);
    restart.setMinWidth(0);
    diagnostics.setOnAction(_ -> {
      diagnostics.setVisited(false);
      onDiagnostics.run();
    });
    settings.setOnAction(_ -> {
      settings.setVisited(false);
      onSettings.run();
    });
    getChildren().addAll(workspace, diagnostics, settings, restart, space, safety);
    show(WindowStatus.START);
  }

  /** What a click on the number of remarks does. */
  void setOnDiagnostics(Runnable action) {
    onDiagnostics = action;
  }

  /** What a click on the notice about the preferences does. */
  void setOnSettings(Runnable action) {
    onSettings = action;
  }

  /** Shows the clock that runs, beside the state of the files. */
  void setClock(Node clock) {
    getChildren().add(getChildren().indexOf(safety), clock);
  }

  /** Shows the state of something else, beside the state of the files. */
  void add(Node state) {
    getChildren().add(getChildren().indexOf(safety), state);
  }

  void show(WindowStatus status) {
    int findings = 0;
    switch (status.workspace()) {
      case WindowStatus.NoWorkspace _ -> workspace.setText(messages.text("status.workspace.none"));
      case WindowStatus.Loading(int read, int total) ->
          workspace.setText(
              total == 0
                  ? messages.text("status.workspace.loading")
                  : messages.text(
                      "status.workspace.loading-files",
                      messages.whole(read),
                      messages.whole(total)));
      case WindowStatus.Loaded(int files, int entries, int found) -> {
        workspace.setText(
            messages.text(
                "status.workspace.loaded",
                messages.count("count.files", files),
                messages.count("count.entries", entries)));
        findings = found;
      }
    }
    show(diagnostics, findings > 0, messages.count("count.diagnostics", findings));
    diagnostics.setDisable(!diagnostics.isVisible());
    WindowStatus.Settings preferences = status.settings();
    show(
        settings,
        preferences.errors() + preferences.warnings() > 0,
        preferences.errors() > 0
            ? messages.count("count.preference-errors", preferences.errors())
            : messages.count("count.preference-warnings", preferences.warnings()));
    settings.setDisable(!settings.isVisible());
    show(restart, preferences.restart(), messages.text("status.restart"));
    show(
        safety,
        status.safety() != WindowStatus.Safety.NORMAL,
        messages.text("status.safety." + status.safety().name().toLowerCase(Locale.ROOT)));
  }

  private static void show(Labeled label, boolean shown, String text) {
    label.setText(shown ? text : "");
    label.setVisible(shown);
    label.setManaged(shown);
  }
}
