package orgami.app.write;

import java.util.List;
import javafx.scene.Node;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * Lets the user change a date of entries, on the JavaFX Application Thread, and submits the change
 * to the {@link Writer}.
 */
@FunctionalInterface
public interface DateEditor {
  /** Which date is to be changed. */
  sealed interface Target {}

  /**
   * One of the planning line; an entry may not have it yet.
   *
   * @param which {@code SCHEDULED} or {@code DEADLINE}
   */
  record Planned(PlanningKeyword which) implements Target {}

  /**
   * A timestamp of the title or the body, of one entry only.
   *
   * @param at where it starts, from the start of the entry
   * @param written as it is in the file, brackets included
   */
  record Timestamp(int at, String written) implements Target {
    /** Does not print the text of the file. */
    @Override
    public String toString() {
      return "Timestamp[at=" + at + "]";
    }
  }

  /**
   * Opens the editor, and returns at once.
   *
   * @param entries at least one; they all get the same date
   * @param place what the user has clicked, to open the editor there
   */
  void edit(List<SelectedEntry> entries, Target target, Node place);
}
