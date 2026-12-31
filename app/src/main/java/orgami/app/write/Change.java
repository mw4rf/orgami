package orgami.app.write;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import orgami.engine.operations.AddNote;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.DeleteProperty;
import orgami.engine.operations.EnsureId;
import orgami.engine.operations.InsertHeading;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.SetPriority;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetState;
import orgami.engine.operations.SetStateWithProperties;
import orgami.engine.operations.SetTags;
import orgami.engine.operations.SetTitle;

/**
 * What the user asks for an entry.
 *
 * @param operation makes the operation with what the user has answered; it is first asked with
 *     {@link Answers#NONE}, and again after each question of the operation
 * @param overriding whether to write against the advice of the policy
 * @param basis what it was rehearsed with, if the user was shown its lines
 */
public record Change(
    SelectedEntry entry,
    Function<Answers, Operation> operation,
    boolean overriding,
    Optional<Basis> basis) {
  /**
   * What the lines that the user was shown were made with. A change that has one is not written
   * with other preferences or folders.
   */
  public static final class Basis {
    private final Object origin;

    Basis(Object origin) {
      this.origin = origin;
    }

    /** Returns whether it is these preferences and folders. */
    boolean isFrom(Object current) {
      return origin == current;
    }
  }

  /**
   * What became of a rehearsal.
   *
   * @param outcome {@link Outcome.Rehearsed}, or why nothing can be written
   * @param asks whether the change asks something
   * @param basis for the change, if it is made as it was rehearsed; empty if it could not even be
   *     rehearsed
   */
  public record Rehearsal(Outcome outcome, boolean asks, Optional<Basis> basis) {}

  /**
   * What the user has answered so far.
   *
   * @param far whether an entry that repeats may go on over many repetitions
   */
  public record Answers(NoteInput note, boolean far) {
    public static final Answers NONE = new Answers(new NoteInput.Unasked(), false);

    Answers with(NoteInput given) {
      return new Answers(given, far);
    }

    Answers goingFar() {
      return new Answers(note, true);
    }
  }

  public Change {
    Objects.requireNonNull(entry);
    Objects.requireNonNull(operation);
    Objects.requireNonNull(basis);
  }

  public Change(SelectedEntry entry, Function<Answers, Operation> operation, boolean overriding) {
    this(entry, operation, overriding, Optional.empty());
  }

  public Change(SelectedEntry entry, Function<Answers, Operation> operation) {
    this(entry, operation, false);
  }

  /** Returns the same change of an entry that was read again. */
  public Change of(SelectedEntry now) {
    return new Change(now, operation, overriding, basis);
  }

  /** Returns the same change, to be written only as it was rehearsed. */
  public Change on(Optional<Basis> shown) {
    return new Change(entry, operation, overriding, shown);
  }

  /** Whether other preferences or folders are in use than those it was shown with. */
  boolean isOutdated(Object current) {
    return basis.filter(shown -> !shown.isFrom(current)).isPresent();
  }

  /** Makes a change with an operation that never asks anything. */
  public static Change of(SelectedEntry entry, Operation operation) {
    return new Change(entry, _ -> operation);
  }

  /**
   * @param state the new keyword; empty for none
   */
  public static Change state(SelectedEntry entry, Optional<String> state) {
    return new Change(
        entry,
        answers ->
            new SetState(
                state,
                answers.note(),
                answers.far() ? Repetition.CONTINUE_FAR : Repetition.CONTINUE));
  }

  /** Returns the state that the entry is to have; nothing if the change gives it none. */
  public Optional<String> newState() {
    try {
      return operation.apply(Answers.NONE) instanceof SetState change
          ? change.state()
          : Optional.empty();
    } catch (RuntimeException e) {
      // The writer, which makes the operation again, says what is wrong.
      return Optional.empty();
    }
  }

  /**
   * Returns a change of state that gives the entry properties as well, in the same write.
   *
   * @param values by the key of each property, in the order in which they are written
   */
  public Change with(Map<String, String> values) {
    List<SetProperty> properties =
        values.entrySet().stream()
            .map(one -> new SetProperty(PropertyHolder.ENTRY, one.getKey(), one.getValue()))
            .toList();
    return new Change(
        entry,
        answers -> new SetStateWithProperties(properties, (SetState) operation.apply(answers)),
        overriding,
        basis);
  }

  /** Adds a note, which the user is asked for. */
  public static Change note(SelectedEntry entry) {
    return new Change(entry, answers -> new AddNote(answers.note()));
  }

  /** Gives a state to an entry, which does not repeat any more. */
  public static Change lastState(SelectedEntry entry, Optional<String> state) {
    return new Change(entry, answers -> new SetState(state, answers.note(), Repetition.END));
  }

  /**
   * @param title as Org writes it
   */
  public static Change title(SelectedEntry entry, String title) {
    return of(entry, new SetTitle(title));
  }

  /**
   * @param priority a number of Org, as in {@code PriorityRange}; empty for none
   */
  public static Change priority(SelectedEntry entry, Optional<Integer> priority) {
    return of(
        entry,
        new SetPriority(
            priority
                .<SetPriority.Choice>map(SetPriority.Choice.Value::new)
                .orElseGet(SetPriority.Choice.None::new)));
  }

  /**
   * @param tags all those of the entry itself, in order
   */
  public static Change tags(SelectedEntry entry, List<String> tags) {
    return of(entry, new SetTags(tags));
  }

  /** Gives a property a value, whether the entry has it or not. */
  public static Change property(SelectedEntry entry, String key, String value) {
    return of(entry, new SetProperty(PropertyHolder.ENTRY, key, value));
  }

  /** Removes a property. */
  public static Change withoutProperty(SelectedEntry entry, String key) {
    return of(entry, new DeleteProperty(PropertyHolder.ENTRY, key));
  }

  /**
   * Whether an operation gives, replaces or removes the identifier of its entry. It must then find
   * the entry by its content, or the gate refuses it.
   *
   * <p>An entry that is captured with an identifier gives none to the one above it, which is found
   * by its own.
   */
  static boolean changesIdentifier(Operation operation) {
    return switch (operation) {
      case EnsureId _ -> true;
      case SetProperty set -> isIdentifier(set.key());
      case DeleteProperty delete -> isIdentifier(delete.key());
      case SetStateWithProperties both ->
          both.properties().stream().anyMatch(set -> isIdentifier(set.key()));
      // The drawer of the entry may go under the new heading.
      case InsertHeading(InsertHeading.Place.Below _, _, _, _) -> true;
      case CaptureEntry _ -> false;
      default -> false;
    };
  }

  /** Org adds the value of {@code ID+} to that of {@code ID}. */
  private static boolean isIdentifier(String key) {
    String name = key.endsWith("+") ? key.substring(0, key.length() - 1) : key;
    return name.equalsIgnoreCase("ID");
  }
}
