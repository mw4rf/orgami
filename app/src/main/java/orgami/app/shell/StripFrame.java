package orgami.app.shell;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import javafx.geometry.Rectangle2D;
import orgami.engine.preferences.StripPreferences.Side;

/**
 * The size and place of the window as a strip, on the whole of the screens. A value, remembered
 * apart from the frame of the wide window.
 */
public record StripFrame(double x, double y, double width, double height) {
  public static final double MIN_WIDTH = 300;
  public static final double MAX_WIDTH = 520;

  /** The width that a strip has the first time. */
  static final double WIDTH = 360;

  public StripFrame {
    width = Math.clamp(width, MIN_WIDTH, MAX_WIDTH);
    height = Math.max(height, WindowState.MIN_HEIGHT);
  }

  /**
   * Returns where the strip goes: inside the screen that has most of it, as it was left; or against
   * an edge, if it never was anywhere or if its screen is gone.
   *
   * @param screens what a window may cover on each screen, the main screen first
   * @param side the edge for a strip without a place of its own
   * @param before as it was left
   * @param window where the wide window is, whose screen a first strip takes; else the main one
   */
  static StripFrame on(
      List<Rectangle2D> screens,
      Side side,
      Optional<StripFrame> before,
      Optional<Rectangle2D> window) {
    if (before.isPresent()) {
      StripFrame left = before.get();
      return mostOf(new Rectangle2D(left.x, left.y, left.width, left.height), screens)
          .map(screen -> in(screen, left.x, left.y, left.width, left.height))
          .orElseGet(() -> at(side, screens.getFirst(), left.width, left.height));
    }
    Rectangle2D screen =
        window.flatMap(place -> mostOf(place, screens)).orElseGet(screens::getFirst);
    return at(side, screen, WIDTH, screen.getHeight());
  }

  private static StripFrame at(Side side, Rectangle2D screen, double width, double height) {
    double x =
        switch (side) {
          case LEFT -> screen.getMinX();
          case RIGHT -> screen.getMaxX() - width;
        };
    return in(screen, x, screen.getMinY(), width, height);
  }

  private static StripFrame in(
      Rectangle2D screen, double x, double y, double width, double height) {
    double high = Math.min(height, screen.getHeight());
    return new StripFrame(
        Math.max(screen.getMinX(), Math.min(x, screen.getMaxX() - width)),
        Math.max(screen.getMinY(), Math.min(y, screen.getMaxY() - high)),
        width,
        high);
  }

  /** Returns the screen that has the largest part of an area, if one has some of it. */
  private static Optional<Rectangle2D> mostOf(Rectangle2D area, List<Rectangle2D> screens) {
    return screens.stream()
        .filter(screen -> common(area, screen) > 0)
        .max(Comparator.comparingDouble(screen -> common(area, screen)));
  }

  private static double common(Rectangle2D one, Rectangle2D other) {
    double width =
        Math.min(one.getMaxX(), other.getMaxX()) - Math.max(one.getMinX(), other.getMinX());
    double height =
        Math.min(one.getMaxY(), other.getMaxY()) - Math.max(one.getMinY(), other.getMinY());
    return Math.max(0, width) * Math.max(0, height);
  }
}
