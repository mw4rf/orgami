package orgami.app.note;

import java.util.List;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

/**
 * What the user must know about the text that is open, above it, with what can be done about it.
 */
final class NoteNotice extends VBox {
  /** A button. */
  record Action(String name, Runnable run) {}

  /** Where the style class of the colour is among those of this node. */
  private static final int TONE = 1;

  private final Label title = new Label();

  NoteNotice() {
    getStyleClass().setAll("banner", "banner-refusal", "note-notice");
    setAccessibleRole(AccessibleRole.TEXT);
    setMinHeight(USE_PREF_SIZE);
    title.getStyleClass().add("banner-title");
    title.setWrapText(true);
    hide();
  }

  /** Says something that is no trouble. */
  void inform(String heading, String text, List<Action> actions) {
    show(heading, text, actions);
    getStyleClass().set(TONE, "banner-information");
  }

  /** Says what keeps the text from being saved. */
  void show(String heading, String text, List<Action> actions) {
    getStyleClass().set(TONE, "banner-refusal");
    Label words = new Label(text);
    words.getStyleClass().add("banner-text");
    words.setWrapText(true);
    words.setMinHeight(USE_PREF_SIZE);
    FlowPane buttons = new FlowPane();
    buttons.getStyleClass().add("banner-actions");
    for (Action action : actions) {
      Button button = new Button(action.name());
      button.setOnAction(_ -> action.run().run());
      buttons.getChildren().add(button);
    }
    getChildren().setAll(title, words, buttons);
    setHeading(heading);
    setAccessibleText(heading + " " + text);
    setVisible(true);
    setManaged(true);
  }

  void setHeading(String heading) {
    title.setText(heading);
  }

  void hide() {
    getChildren().clear();
    setVisible(false);
    setManaged(false);
  }

  /** Goes to the first button. */
  void focus() {
    if (getChildren().size() == 3 && getChildren().get(2) instanceof FlowPane buttons) {
      buttons.getChildren().stream().findFirst().ifPresent(node -> node.requestFocus());
    }
  }
}
