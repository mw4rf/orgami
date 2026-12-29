package orgami.app.write;

import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.Node;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Lets the user pick a date for an entry that does not exist yet, on the JavaFX Application Thread.
 * The capture dialog has the date and time popover from it, beside the dates that are typed.
 */
@FunctionalInterface
public interface DatePicker {
  /**
   * Opens the picker, and returns at once.
   *
   * @param which {@code SCHEDULED} or {@code DEADLINE}
   * @param now what the dialog has, if it has a date
   * @param place what the user has clicked, to open the picker there; it takes the focus back
   * @param picked to be called once, with the date or with nothing if there is to be none; never if
   *     the user gives up
   */
  void pick(
      PlanningKeyword which,
      Optional<PlannedDate> now,
      Node place,
      Consumer<Optional<PlannedDate>> picked);
}
