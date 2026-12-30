package orgami.engine.editing.structure;

import java.time.LocalDate;
import java.util.Optional;
import orgami.orgcore.tree.Document;

/** Says on which day an entry of the file that is edited goes when it becomes a task. */
@FunctionalInterface
public interface EntryDays {
  /** Org gives no date to a new task. */
  EntryDays NONE = (_, _) -> Optional.empty();

  /**
   * @param file the whole file, with the text as it is in the editor
   * @param entry its place in {@code Document.allEntries}
   */
  Optional<LocalDate> of(Document file, int entry);
}
