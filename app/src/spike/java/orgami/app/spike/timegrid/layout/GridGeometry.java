package orgami.app.spike.timegrid.layout;

/**
 * Conversion between times and pixels. The origin is the top left corner of the whole grid, all 24
 * hours included; the days follow the gutter of the hour labels.
 */
public record GridGeometry(int days, double gutter, double dayWidth, double hourHeight) {
  /** Space between two entries side by side, and below an entry. */
  private static final double GAP = 1;

  /** Free strip at the right of each day, as a place to click on the grid itself. */
  private static final double MARGIN = 6;

  /** Checks the dimensions. */
  public GridGeometry {
    if (days < 1 || gutter < 0 || !(dayWidth > 0) || !(hourHeight > 0)) {
      throw new IllegalArgumentException(
          days + " days, " + gutter + ", " + dayWidth + ", " + hourHeight);
    }
  }

  /** Geometry of a grid of a given width. Days have a whole number of pixels, for sharp lines. */
  public static GridGeometry fitting(double width, int days, double gutter, double hourHeight) {
    double dayWidth = Math.max(1, Math.floor((width - gutter) / days));
    return new GridGeometry(days, gutter, dayWidth, hourHeight);
  }

  /** Height of the 24 hours. */
  public double height() {
    return 24 * hourHeight;
  }

  /** Right edge of the last day. */
  public double width() {
    return xOf(days);
  }

  /** Left edge of a day. */
  public double xOf(int day) {
    return gutter + day * dayWidth;
  }

  /** Vertical position of a time, or height of a duration, in minutes. */
  public double yOf(double minutes) {
    return minutes * hourHeight / 60;
  }

  /** Time at a vertical position, or duration of a height, in minutes. Not limited to the day. */
  public double minutesOf(double y) {
    return y * 60 / hourHeight;
  }

  /** Day at a horizontal position. Outside the grid, the closest day. */
  public int dayAt(double x) {
    return (int) Math.clamp(Math.floor((x - gutter) / dayWidth), 0, days - 1);
  }

  /** Rectangle of an entry. */
  public Box boxOf(Slot slot) {
    double columnWidth = Math.max(1, dayWidth - MARGIN) / slot.columns();
    double y = yOf(slot.from());
    return new Box(
        xOf(slot.entry().day()) + slot.column() * columnWidth,
        y,
        Math.max(1, columnWidth - GAP),
        Math.max(1, yOf(slot.to()) - y - GAP));
  }
}
