package orgami.app.controls;

import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import orgami.app.theme.Tint;

/**
 * A word on a background of its colour: a keyword or a tag. The background is a node of its own, so
 * that the stylesheet can make it pale with an opacity: JavaFX has no other way to lighten a colour
 * that it looks up, and the user may choose any.
 */
class Pill extends StackPane {
  private final Label label = new Label();

  Pill(String styleClass) {
    Region background = new Region();
    background.getStyleClass().add("pill-background");
    label.getStyleClass().add("pill-text");
    getStyleClass().addAll("pill", styleClass);
    getChildren().addAll(background, label);
    // JavaFX warns of a colour that is looked up and not found, even before there is a text.
    Tint.NEUTRAL.apply(this);
  }

  final void show(String text, Tint tint) {
    label.setText(text);
    tint.apply(this);
  }

  final String text() {
    return label.getText();
  }
}
