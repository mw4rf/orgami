package orgami.app.controls;

import java.time.LocalDate;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Polygon;
import orgami.app.model.DayMarks;

/**
 * The signs of one small day: the dot of its entries and the turned corner of its note. The month
 * in little and the row of the Journal draw them with this class. They are placed by who has them,
 * and their colours are those of {@code .day-dot} and {@code .day-corner}.
 */
public final class DaySigns {
  private static final double CORNER = 5;

  private final Circle dot = new Circle(1.75);

  /** Neither the shape nor the place of the dot: a day may have both. */
  private final Polygon corner = new Polygon(0, 0, CORNER, 0, CORNER, CORNER);

  public DaySigns() {
    dot.getStyleClass().add("day-dot");
    corner.getStyleClass().add("day-corner");
    for (Node sign : nodes()) {
      sign.setManaged(false);
      sign.setVisible(false);
      sign.setMouseTransparent(true);
    }
  }

  /** What to put in the day, above its number. */
  public List<Node> nodes() {
    return List.of(dot, corner);
  }

  public void show(DayMarks marks, LocalDate day) {
    dot.setVisible(marks.entries().contains(day));
    corner.setVisible(marks.notes().contains(day));
  }

  /**
   * Places them in a day.
   *
   * @param inset the space at the left and at the right that the ground of the day leaves free
   */
  public void place(double width, double height, double inset) {
    dot.relocate(Math.round(width / 2) - dot.getRadius(), height - 5);
    corner.relocate(width - inset - CORNER - 3, 3);
  }
}
