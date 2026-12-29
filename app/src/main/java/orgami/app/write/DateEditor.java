package orgami.app.write;

import javafx.scene.Node;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Lets the user change a date of an entry, on the JavaFX Application Thread. The place of the date
 * and time popover (M5-T08), which submits its change to the {@link Writer}.
 */
@FunctionalInterface
public interface DateEditor {
  /** Dates are shown and cannot be changed. */
  DateEditor NONE = (_, _, _) -> {};

  /**
   * Opens the editor, and returns at once.
   *
   * @param which {@code SCHEDULED} or {@code DEADLINE}; the entry may not have it yet
   * @param place what the user has clicked, to open the editor there
   */
  void edit(SelectedEntry entry, PlanningKeyword which, Node place);
}
