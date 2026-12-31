package orgami.app.controls;

import javafx.css.PseudoClass;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;

/**
 * The state of the synchronisation in the status bar; a click does what the state asks for. A mark
 * says without animation that git runs. It takes no place as long as nothing is shown.
 */
public final class SyncIndicator extends HBox {
  private static final PseudoClass RUNNING = PseudoClass.getPseudoClass("running");
  private static final PseudoClass FAILED = PseudoClass.getPseudoClass("failed");

  private final Region mark = new Region();
  private final Hyperlink text = new Hyperlink();

  /**
   * What is shown.
   *
   * @param text the state in a few words
   * @param whole all that there is to say, for a screen reader and under the pointer; may be empty
   * @param failed whether something is not as the user wants it, which the words say too
   * @param help what a click does, for a screen reader
   */
  public record Shown(
      String text, String whole, boolean running, boolean failed, String help, Runnable action) {}

  private Runnable action = () -> {};

  public SyncIndicator() {
    getStyleClass().add("sync-indicator");
    mark.getStyleClass().add("sync-mark");
    text.setMnemonicParsing(false);
    text.setMinWidth(0);
    text.setOnAction(_ -> {
      text.setVisited(false);
      action.run();
    });
    getChildren().addAll(mark, text);
    hide();
  }

  /** Shows a state. */
  public void show(Shown state) {
    action = state.action();
    text.setText(state.text());
    text.setAccessibleHelp(state.help());
    text.setAccessibleText(
        state.whole().isEmpty() ? null : (state.text() + ". " + state.whole()).strip());
    text.setTooltip(state.whole().isEmpty() ? null : new Tooltip(state.whole()));
    mark.setVisible(state.running());
    mark.setManaged(state.running());
    pseudoClassStateChanged(RUNNING, state.running());
    pseudoClassStateChanged(FAILED, state.failed());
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
