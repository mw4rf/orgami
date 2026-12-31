package orgami.app.write;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome.Question;
import orgami.store.Refusal;
import orgami.store.WriteResult;

/**
 * A command that changes several entries where they are, each for itself: one that cannot be
 * changed is left out, and the others are written, for each file at once ({@link
 * Writer#submitEach}). These are its parts.
 */
public final class EachEntry {
  private EachEntry() {}

  /**
   * What the user wants of several entries.
   *
   * @param operation the name of what is asked for
   * @param maker says what that is for an entry; not on the JavaFX Application Thread
   */
  public record Command(String operation, Function<SelectedEntry, Wish> maker) {}

  /** What a command wants of an entry, before anything is tried. */
  public sealed interface Wish {}

  /** The entry is so already, or the command does not concern it: nobody is told. */
  public record Same() implements Wish {}

  /** One change does it. */
  public record Do(Change change) implements Wish {}

  /**
   * It is known already that nothing can.
   *
   * @param key of the text that says why
   */
  public record Impossible(String key) implements Wish {}

  /** Returns the wish for a date. */
  public static Wish wish(DateChanges.Plan plan) {
    return switch (plan) {
      case DateChanges.Same _ -> new Same();
      case DateChanges.Do(Change change, _) -> new Do(change);
      case DateChanges.Impossible(DateChanges.Remark reason) -> new Impossible(reason.key());
    };
  }

  /**
   * A change that nothing stands against so far.
   *
   * @param questions what the user must answer before it is made
   */
  public record Possible(Change change, Set<Question> questions) {
    public Possible {
      Objects.requireNonNull(change);
      questions = Set.copyOf(questions);
    }
  }

  /**
   * The change of an entry, with every answer in it.
   *
   * @param basis that of the change, if its lines were shown
   */
  public record Answered(SelectedEntry entry, Operation operation, Optional<Change.Basis> basis) {
    public Answered {
      Objects.requireNonNull(entry);
      Objects.requireNonNull(operation);
      Objects.requireNonNull(basis);
    }

    public Answered(SelectedEntry entry, Operation operation) {
      this(entry, operation, Optional.empty());
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Answered[" + operation.name() + "]";
    }
  }

  /** An entry that was not changed, or not for certain, and what became of its change. */
  public record Left(SelectedEntry entry, Outcome why) {
    /** Returns one whose change is known to be impossible. */
    public static Left of(SelectedEntry entry, String key) {
      WriteResult refused = new WriteResult.Refused(List.of(new Refusal.ByOperation(key)));
      return new Left(entry, new Outcome.Finished("", entry.path(), refused, Optional.empty()));
    }

    /** Whether the entry may have been changed after all. */
    public boolean isOpen() {
      return why instanceof Outcome.Finished finished
          && finished.result() instanceof WriteResult.ReplacedNotConfirmed;
    }

    /** Whether the user may decide against what is in the way. */
    public boolean isOverridable() {
      return why instanceof Outcome.Finished finished && finished.overriding().isPresent();
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Left[overridable=" + isOverridable() + "]";
    }
  }

  /**
   * What can be made of some changes, as far as that is known without writing.
   *
   * @param ready in the order of the files, and of their text
   */
  public record Sifted(List<Possible> ready, List<Left> left) {}

  /**
   * What became of a command.
   *
   * @param writes one for each file that was changed; together they are one step to undo
   * @param previews what each write would be, in their place, if the preferences want none
   * @param undoable whether what was written can be undone
   */
  public record Done(
      List<Outcome.Finished> writes,
      List<Outcome.Rehearsed> previews,
      List<Left> left,
      boolean undoable) {}
}
