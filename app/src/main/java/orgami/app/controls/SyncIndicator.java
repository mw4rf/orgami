package orgami.app.controls;

import javafx.css.PseudoClass;
import javafx.scene.control.Hyperlink;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

/**
 * The state of the synchronisation in the status bar; a click opens its log. A mark says without
 * animation that git runs. It takes no place as long as nothing is shown.
 */
public final class SyncIndicator extends HBox {
  private static final PseudoClass RUNNING = PseudoClass.getPseudoClass("running");
  private static final PseudoClass FAILED = PseudoClass.getPseudoClass("failed");

  private final Region mark = new Region();
  private final Hyperlink text = new Hyperlink();

  /**
   * @param help what a click does, for a screen reader
   */
  public SyncIndicator(String help, Runnable openLog) {
    getStyleClass().add("sync-indicator");
    mark.getStyleClass().add("sync-mark");
    text.setMnemonicParsing(false);
    text.setMinWidth(0);
    text.setAccessibleHelp(help);
    text.setOnAction(_ -> {
      text.setVisited(false);
      openLog.run();
    });
    getChildren().addAll(mark, text);
    hide();
  }

  /** Shows a state. */
  public void show(String state, boolean running, boolean failed) {
    text.setText(state);
    mark.setVisible(running);
    mark.setManaged(running);
    pseudoClassStateChanged(RUNNING, running);
    pseudoClassStateChanged(FAILED, failed);
    setVisible(true);
    setManaged(true);
  }

  /** Shows nothing. */
  public void hide() {
    setVisible(false);
    setManaged(false);
  }

  /** What is shown. */
  public String text() {
    return isVisible() ? text.getText() : "";
  }
}
