package orgami.engine.operations;

import java.util.Objects;

/**
 * An operation that is only made if the entry and those it contains still are what the user saw.
 * The reference of an entry covers its own text only (plan/SAFETY.md §5): without this, what was
 * written below it since would go away with it.
 *
 * @param seen the subtree as it was shown
 */
public record Unchanged(MovedSubtree seen, Operation operation) implements Operation {
  public Unchanged {
    Objects.requireNonNull(seen);
    Objects.requireNonNull(operation);
  }

  @Override
  public String name() {
    return operation.name();
  }

  @Override
  public Reach reach() {
    return operation.reach();
  }

  @Override
  public boolean writesArchives() {
    return operation.writesArchives();
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    if (!MovedSubtree.of(situation.file(), target).equals(seen)) {
      return new Outcome.Refused(
          Refusal.ENTRY_CONTENT_CHANGED,
          situation.file().document().allEntries().get(target).span().start());
    }
    return operation.plan(situation);
  }
}
