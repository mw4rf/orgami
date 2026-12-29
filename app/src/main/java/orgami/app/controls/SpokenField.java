package orgami.app.controls;

import javafx.scene.AccessibleAttribute;
import javafx.scene.control.Label;
import javafx.scene.control.Skin;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.TextFieldSkin;

/**
 * A field whose accessible text is its name and does not hide what is written in it: JavaFX gives a
 * screen reader the accessible text in place of the content. The name is that of a label, which is
 * not seen and is there if no other label is for it.
 */
public final class SpokenField extends TextField {
  private final Label name = new Label();

  public SpokenField() {
    name.textProperty().bind(accessibleTextProperty());
    name.setManaged(false);
    name.setVisible(false);
  }

  @Override
  protected Skin<?> createDefaultSkin() {
    return new Named(this);
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case TEXT -> getLength() > 0 ? getText() : getPromptText();
      case LABELED_BY -> {
        Object label = super.queryAccessibleAttribute(attribute, parameters);
        yield label != null || getAccessibleText() == null ? label : name;
      }
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }

  /** Has the label among its nodes, as a screen reader asks only what is in a window. */
  private static final class Named extends TextFieldSkin {
    Named(SpokenField field) {
      super(field);
      getChildren().add(field.name);
    }
  }
}
