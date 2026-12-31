package orgami.app.journal;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javafx.scene.Node;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import orgami.app.controls.RowDrag;
import orgami.app.journal.JournalDay.EntryLine;
import orgami.app.model.ListItem.EntryRow;

/**
 * Drags a line of the day to one of the places that a {@link RowDrag} has, as the rows of a list
 * are dragged. It ends when the lines are made again.
 */
final class LineDrag {
  /** How far the pointer goes before a press is a drag, as in a list. */
  private static final double START = 4;

  /** A press on a line that may become a drag. */
  private record Press(EntryLine line, double x, double y) {
    @Override
    public String toString() {
      return "Press[]";
    }
  }

  private Optional<RowDrag> places = Optional.empty();
  private Function<EntryLine, Optional<String>> stays = _ -> Optional.empty();
  private Press press;

  /** What is dragged; empty for nothing. */
  private List<EntryRow> held = List.of();

  /**
   * @param why why a line is not dragged anywhere, in words for the user
   */
  void set(RowDrag value, Function<EntryLine, Optional<String>> why) {
    cancel();
    places = Optional.of(value);
    stays = why;
  }

  /** Has a line follow the pointer, but not by its mark, nor by what is under it. */
  void follow(DayLineNode node) {
    node.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> pressed(node, event));
    node.addEventHandler(MouseEvent.MOUSE_DRAGGED, this::dragged);
    node.addEventHandler(MouseEvent.MOUSE_RELEASED, this::released);
  }

  private void pressed(DayLineNode node, MouseEvent event) {
    if (!held.isEmpty()) {
      // Another button, while a line is dragged.
      return;
    }
    cancel();
    if (event.getButton() == MouseButton.PRIMARY
        && event.getTarget() instanceof Node target
        && !node.isApart(target)) {
      press = new Press(node.line(), event.getSceneX(), event.getSceneY());
    }
  }

  private void dragged(MouseEvent event) {
    if (places.isEmpty()) {
      return;
    }
    RowDrag drag = places.get();
    if (press != null
        && Math.hypot(event.getSceneX() - press.x(), event.getSceneY() - press.y()) >= START) {
      EntryRow row = press.line().row();
      Optional<String> why = stays.apply(press.line());
      press = null;
      if (why.isPresent()) {
        drag.refused(row, why.get());
      } else if (drag.grab(row)) {
        held = List.of(row);
      }
    }
    if (!held.isEmpty()) {
      drag.move(held, event.getSceneX(), event.getSceneY(), event.isAltDown());
    }
  }

  private void released(MouseEvent event) {
    if (event.getButton() != MouseButton.PRIMARY) {
      return;
    }
    press = null;
    if (!held.isEmpty()) {
      List<EntryRow> rows = held;
      held = List.of();
      RowDrag drag = places.orElseThrow();
      drag.move(rows, event.getSceneX(), event.getSceneY(), event.isAltDown());
      drag.drop(rows);
    }
  }

  /**
   * Forgets what is pressed or dragged.
   *
   * @return whether something was dragged
   */
  boolean cancel() {
    boolean was = !held.isEmpty();
    press = null;
    held = List.of();
    places.ifPresent(RowDrag::cancel);
    return was;
  }
}
