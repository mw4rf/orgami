package orgami.app.editor;

import java.util.function.IntSupplier;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.text.Text;

/** The sign at the end of a line whose fold hides others: a button for a screen reader. */
final class FoldMark extends Text {
  private static final String SIGN = " …";

  /** What the control knows of its folds. */
  interface Folds {
    /** What the fold of a line hides, in words. */
    String describe(int line);

    void open(int line);
  }

  private final IntSupplier line;
  private final Folds folds;

  FoldMark(IntSupplier line, Folds folds) {
    super(SIGN);
    this.line = line;
    this.folds = folds;
    getStyleClass().addAll("text", "fold-mark");
    setAccessibleRole(AccessibleRole.BUTTON);
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return attribute == AccessibleAttribute.TEXT
        ? folds.describe(line.getAsInt())
        : super.queryAccessibleAttribute(attribute, parameters);
  }

  @Override
  public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
    if (action == AccessibleAction.FIRE) {
      folds.open(line.getAsInt());
    } else {
      super.executeAccessibleAction(action, parameters);
    }
  }
}
