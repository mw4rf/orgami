package orgami.app.spike.timegrid.layout;

/** A rectangle in the coordinates of the whole grid, in pixels. */
public record Box(double x, double y, double width, double height) {
  /** The bottom edge. */
  public double bottom() {
    return y + height;
  }

  /** Whether a point is inside; the right and bottom edges are outside. */
  public boolean contains(double px, double py) {
    return px >= x && px < x + width && py >= y && py < y + height;
  }
}
