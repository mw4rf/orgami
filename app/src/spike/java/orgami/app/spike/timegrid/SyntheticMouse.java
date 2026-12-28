package orgami.app.spike.timegrid;

import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;

/**
 * Mouse gestures without a mouse: the events a real one would send, fired at the node JavaFX would
 * choose. The search for that node by JavaFX is the only part left out. {@code Robot} is not used:
 * macOS asks the user for a permission, and it cannot drag on the headless platform.
 *
 * <p>Positions are those of the whole grid.
 */
final class SyntheticMouse {
  private final WeekGrid grid;
  private Node target;

  SyntheticMouse(WeekGrid grid) {
    this.grid = grid;
  }

  void press(double x, double y) {
    target = grid.renderer().targetAt(x, y);
    fire(MouseEvent.MOUSE_PRESSED, x, y, true);
  }

  void drag(double x, double y) {
    fire(MouseEvent.MOUSE_DRAGGED, x, y, true);
  }

  void release(double x, double y) {
    fire(MouseEvent.MOUSE_RELEASED, x, y, false);
  }

  private void fire(EventType<MouseEvent> type, double x, double y, boolean down) {
    Point2D scene = grid.content().localToScene(x, y);
    boolean still = type == MouseEvent.MOUSE_PRESSED;
    PickResult pick = new PickResult(target, scene.getX(), scene.getY());
    Event.fireEvent(
        target,
        new MouseEvent(
            type,
            scene.getX(),
            scene.getY(),
            scene.getX(),
            scene.getY(),
            MouseButton.PRIMARY,
            1,
            false,
            false,
            false,
            false,
            down,
            false,
            false,
            true,
            false,
            still,
            pick));
  }
}
