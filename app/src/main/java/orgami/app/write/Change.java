package orgami.app.write;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import orgami.engine.operations.DeleteProperty;
import orgami.engine.operations.EnsureId;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetState;

/**
 * What the user asks for an entry.
 *
 * @param operation makes the operation with what the user has said about its note; it is first
 *     asked with {@link NoteInput.Unasked}, and again if the operation wants a note
 */
public record Change(SelectedEntry entry, Function<NoteInput, Operation> operation) {
  public Change {
    Objects.requireNonNull(entry);
    Objects.requireNonNull(operation);
  }

  /** Makes a change with an operation that never wants a note. */
  public static Change of(SelectedEntry entry, Operation operation) {
    return new Change(entry, _ -> operation);
  }

  /** Makes a change of state. */
  public static Change state(SelectedEntry entry, Optional<String> state) {
    return new Change(entry, note -> new SetState(state, note));
  }

  /**
   * Whether an operation gives, replaces or removes the identifier of its entry. It must then find
   * the entry by its content, or the gate refuses it.
   */
  static boolean changesIdentifier(Operation operation) {
    return switch (operation) {
      case EnsureId _ -> true;
      case SetProperty set -> isIdentifier(set.key());
      case DeleteProperty delete -> isIdentifier(delete.key());
      default -> false;
    };
  }

  /** Org adds the value of {@code ID+} to that of {@code ID}. */
  private static boolean isIdentifier(String key) {
    String name = key.endsWith("+") ? key.substring(0, key.length() - 1) : key;
    return name.equalsIgnoreCase("ID");
  }
}
