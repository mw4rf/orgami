package orgami.app.controls;

import javafx.scene.control.Label;
import javafx.scene.layout.Region;

/** Makes the texts of a sheet. */
final class SheetLabels {
  private SheetLabels() {}

  /** Returns a text in as many lines as it needs. */
  static Label of(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    return label;
  }
}
