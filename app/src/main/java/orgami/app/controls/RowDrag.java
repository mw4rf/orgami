package orgami.app.controls;

import java.util.List;
import java.util.Optional;
import orgami.app.model.ListItem.EntryRow;

/**
 * Where the rows of an {@link AgendaListView} can be dragged to, outside of it. The places are
 * those of the pointer in the scene. Used on the JavaFX Application Thread.
 */
public interface RowDrag {
  /**
   * Returns why a row stays where it is, or cannot go to one of the places, in words for the user;
   * nothing if it can be dragged. Asked for every row in sight, it must answer at once.
   */
  Optional<String> obstacle(EntryRow row);

  /** The user has pressed the row of an entry that stays where it is, and tries to drag it. */
  void refused(EntryRow row, String obstacle);

  /**
   * The user starts to drag a row, perhaps with others.
   *
   * @return whether it can go somewhere; if not, the user is told why
   */
  default boolean grab(EntryRow row) {
    Optional<String> obstacle = obstacle(row);
    obstacle.ifPresent(why -> refused(row, why));
    return obstacle.isEmpty();
  }

  /**
   * The rows are over a place now.
   *
   * @param rows those that the user drags together, from the top
   * @param fine whether to take the finer steps
   */
  void move(List<EntryRow> rows, double sceneX, double sceneY, boolean fine);

  /** The user lets go of the rows where they are, after the last {@link #move}. */
  void drop(List<EntryRow> rows);

  /** Nothing is dragged any more, nor told. */
  void cancel();
}
