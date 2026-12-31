package orgami.app.calendar;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

/** A day of a year: its number, on a colour that is stronger the more entries it has. */
final class YearDay extends Region {
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");
  private static final PseudoClass CURSOR = PseudoClass.getPseudoClass("cursor");

  /** Those of the steps above 0. */
  private static final List<PseudoClass> DENSITIES =
      IntStream.rangeClosed(1, YearModel.DENSEST)
          .mapToObj(step -> PseudoClass.getPseudoClass("density-" + step))
          .toList();

  /** A node of its own, so that the stylesheet can make the colour pale with an opacity. */
  private final Region background = new Region();

  private final Region shade = new Region();
  private final Label number = new Label();
  private LocalDate date;
  private boolean cursor;

  YearDay(int day, String role) {
    getStyleClass().add("year-day");
    background.getStyleClass().add("year-day-background");
    number.getStyleClass().add("year-day-number");
    number.setText(Integer.toString(day));
    shade.getStyleClass().add("weekend-shade");
    shade.setVisible(false);
    for (Region part : List.of(shade, background, number)) {
      part.setManaged(false);
      part.setMouseTransparent(true);
    }
    setManaged(false);
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    setAccessibleRoleDescription(role);
    getChildren().addAll(shade, background, number);
  }

  LocalDate date() {
    return date;
  }

  /**
   * @param density a step of {@link YearModel#density}
   */
  void show(LocalDate value, int density, String name, LocalDate today) {
    date = value;
    background.setVisible(density > 0);
    for (int i = 0; i < DENSITIES.size(); i++) {
      pseudoClassStateChanged(DENSITIES.get(i), density == i + 1);
    }
    pseudoClassStateChanged(TODAY, value.equals(today));
    setAccessibleText(name);
  }

  /** Whether the day is of a weekend that has a shade. */
  void setShaded(boolean value) {
    shade.setVisible(value);
  }

  void mark(boolean value) {
    if (cursor != value) {
      cursor = value;
      pseudoClassStateChanged(CURSOR, value);
      notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
    }
  }

  @Override
  protected void layoutChildren() {
    // Inside the frame of today and of the cursor.
    background.resizeRelocate(2, 2, Math.max(0, getWidth() - 4), Math.max(0, getHeight() - 4));
    shade.resizeRelocate(0, 0, getWidth(), getHeight());
    number.resizeRelocate(0, 0, getWidth(), getHeight());
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case INDEX -> date == null ? 0 : date.getDayOfYear() - 1;
      case SELECTED -> cursor;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }
}
