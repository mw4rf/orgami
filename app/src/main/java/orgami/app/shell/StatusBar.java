package orgami.app.shell;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalDouble;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import orgami.app.command.Commands;
import orgami.app.controls.ClockIndicator;
import orgami.app.i18n.Messages;
import orgami.app.theme.Icon;

/**
 * The line under the panes: state of the workspace on the left, safety of the files on the right.
 * Where the window has tabs, the file of the page is before all that, and the state of its text
 * after it.
 */
final class StatusBar extends HBox {
  private static final PseudoClass NOT_SAVED = PseudoClass.getPseudoClass("not-saved");

  private final Messages messages;
  private final Label workspace = new Label();
  private final Hyperlink diagnostics = new Hyperlink();
  private final Hyperlink settings = new Hyperlink();
  private final Label restart = new Label();
  private final Label safety = new Label();
  private Optional<ClockIndicator> clock = Optional.empty();
  private final Label file = new Label();
  private final Label text = new Label();
  private final ZoomButtons zoom;
  private boolean narrow;

  /** Whether the line is about the page first, and about the workspace if there is room. */
  private boolean paged;

  private Runnable onDiagnostics = () -> {};
  private Runnable onSettings = () -> {};

  StatusBar(Messages messages, Commands commands) {
    this.messages = messages;
    this.zoom = new ZoomButtons(messages, commands);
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
    file.getStyleClass().add("status-file");
    file.setMinWidth(0);
    text.getStyleClass().add("status-text");
    text.setMinWidth(0);
    getChildren().addAll(workspace, diagnostics, settings, restart, space, safety);
    showFile(Optional.empty());
    showText(TextState.NONE);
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

  /**
   * In a narrow window, what the menus have too is there only if it has room: the number of remarks
   * and, before it, the counts of the workspace. The rest is cut and never wider than the window.
   */
  void setNarrow(boolean value) {
    narrow = value;
    safety.setMinWidth(narrow ? 0 : USE_PREF_SIZE);
    clock.ifPresent(indicator -> indicator.setNarrow(narrow));
    requestLayout();
  }

  /** Has the file and the text of the page there, before the counts, which leave first. */
  void setPaged(boolean value) {
    paged = value;
    // Elsewhere they are not even there: the counts are the first thing of the line.
    if (file.getText().isEmpty() || !paged) {
      getChildren().remove(file);
    } else if (!getChildren().contains(file)) {
      getChildren().addFirst(file);
    }
    if (text.getText().isEmpty() || !paged) {
      getChildren().remove(text);
    } else if (!getChildren().contains(text)) {
      getChildren().add(text);
    }
    if (getChildren().contains(zoom)) {
      // Always at the end of the line.
      zoom.toFront();
    }
    requestLayout();
  }

  /** Shows how large the hours of the page are, with the buttons that change it; or nothing. */
  void showZoom(OptionalDouble value) {
    if (value.isEmpty()) {
      getChildren().remove(zoom);
      return;
    }
    zoom.show(value.getAsDouble());
    if (!getChildren().contains(zoom)) {
      getChildren().add(zoom);
    }
  }

  /** Sets the file that the page shows. */
  void showFile(Optional<Path> shown) {
    String name = shown.map(path -> path.getFileName().toString()).orElse("");
    file.setText(name);
    file.setAccessibleText(name.isEmpty() ? "" : messages.text("status.file", name));
    setPaged(paged);
  }

  /** Sets what became of the text of the page. */
  void showText(TextState state) {
    String words =
        switch (state.kind()) {
          case NONE -> "";
          case SAVED -> messages.text("status.text.saved");
          case MODIFIED -> messages.text("status.text.modified");
          case NOT_SAVED -> messages.text("status.text.not-saved", state.reason());
        };
    text.setText(words);
    text.setGraphic(state.kind() == TextState.Kind.SAVED ? Icon.CHECK.node() : null);
    // It may be cut in a narrow window.
    text.setTooltip(words.isEmpty() ? null : new Tooltip(words));
    text.pseudoClassStateChanged(NOT_SAVED, state.kind() == TextState.Kind.NOT_SAVED);
    setPaged(paged);
  }

  @Override
  protected void layoutChildren() {
    boolean remarks = !diagnostics.getText().isEmpty();
    boolean first = !(narrow || paged) || width(true, remarks) <= getWidth();
    present(workspace, first);
    present(diagnostics, remarks && (first || width(false, true) <= getWidth()));
    super.layoutChildren();
  }

  /** The width that all would take, with or without what may give way. */
  private double width(boolean counts, boolean remarks) {
    double all = snappedLeftInset() + snappedRightInset() - getSpacing();
    for (Node child : getChildren()) {
      if (child == workspace ? counts : child == diagnostics ? remarks : child.isManaged()) {
        all += Math.ceil(child.prefWidth(-1)) + getSpacing();
      }
    }
    return all;
  }

  private static void present(Node node, boolean there) {
    if (node.isManaged() != there) {
      node.setVisible(there);
      node.setManaged(there);
    }
  }

  /** Shows the clock that runs, beside the state of the files. */
  void setClock(ClockIndicator clock) {
    this.clock = Optional.of(clock);
    clock.setNarrow(narrow);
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
    // It may be cut in a narrow window.
    label.setTooltip(shown ? new Tooltip(text) : null);
    label.setVisible(shown);
    label.setManaged(shown);
  }
}
