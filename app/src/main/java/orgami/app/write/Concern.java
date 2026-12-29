package orgami.app.write;

import java.util.List;
import java.util.Objects;
import orgami.engine.operations.SetStateWithProperties;
import orgami.store.EntryRef;

/**
 * What a change is for: its operation, and the entries that the user has selected for it.
 *
 * @param entries none if it is for a file and no entry of it
 */
public record Concern(String operation, List<Designated> entries) {
  /**
   * An entry as it was when the change was asked for.
   *
   * @param reference what finds it in its file, as for a write
   */
  public record Designated(SelectedEntry entry, EntryRef reference) {
    /** Describes the place only: the reference holds text of the file. */
    @Override
    public String toString() {
      return "Designated[" + entry.path() + "]";
    }
  }

  public Concern {
    Objects.requireNonNull(operation);
    entries = List.copyOf(entries);
  }

  /** The concern of a change of a file. */
  public static Concern ofFile(String operation) {
    return new Concern(operation, List.of());
  }

  /** Summarises the files of the entries: not for the JavaFX Application Thread. */
  static Concern of(String operation, List<SelectedEntry> entries) {
    return new Concern(operation, entries.stream().map(Concern::designated).toList());
  }

  /** Returns how an entry is known. Not for the JavaFX Application Thread. */
  public static Designated designated(SelectedEntry entry) {
    return new Designated(entry, entry.reference(false));
  }

  /**
   * Returns what tells the operation from others that can be asked for the same entries: a change
   * of state is one, whether the state wants values or not.
   */
  public String kind() {
    return operation.equals(SetStateWithProperties.NAME) ? "set-state" : operation;
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "Concern[" + operation + ", entries=" + entries.size() + "]";
  }
}
