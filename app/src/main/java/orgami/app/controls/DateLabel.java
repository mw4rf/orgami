package orgami.app.controls;

import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import orgami.app.model.DateMark;
import orgami.app.theme.Icon;

/** A date with the icon of its kind, coloured when it is near or past. */
public final class DateLabel extends Region {
  private static final double ICON_GAP = 4;
  private static final PseudoClass SOON = PseudoClass.getPseudoClass("soon");
  private static final PseudoClass LATE = PseudoClass.getPseudoClass("late");
  private static final PseudoClass OVERDUE = PseudoClass.getPseudoClass("overdue");

  private final DateMark.Kind kind;
  private final Node icon;
  private final Label label = new Label();

  public DateLabel(DateMark.Kind kind) {
    this.kind = kind;
    Icon shape =
        switch (kind) {
          case SCHEDULED, OTHER -> Icon.SCHEDULED;
          case DEADLINE -> Icon.DEADLINE;
          case CLOSED -> Icon.CHECK;
        };
    icon = shape.node();
    getStyleClass().add("date-label");
    getChildren().add(label);
    getChildren().add(icon);
  }

  DateMark.Kind kind() {
    return kind;
  }

  public void show(DateMark mark) {
    label.setText(mark.text());
    pseudoClassStateChanged(SOON, mark.tone() == DateMark.Tone.SOON);
    pseudoClassStateChanged(LATE, mark.tone() == DateMark.Tone.LATE);
    pseudoClassStateChanged(OVERDUE, mark.tone() == DateMark.Tone.OVERDUE);
  }

  @Override
  protected double computePrefWidth(double height) {
    return icon.prefWidth(-1) + ICON_GAP + label.prefWidth(-1);
  }

  @Override
  protected void layoutChildren() {
    double size = icon.prefWidth(-1);
    double height = label.prefHeight(-1);
    double x = size + ICON_GAP;
    icon.resizeRelocate(0, Math.round((getHeight() - size) / 2), size, size);
    label.resizeRelocate(x, Math.round((getHeight() - height) / 2), getWidth() - x, height);
  }
}
