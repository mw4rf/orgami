package orgami.engine.operations;

import java.util.Objects;

/**
 * The second half of a move to another file: removes the entry and those it contains, if they still
 * are the text that {@link RefileAdd} has added. The reference of an entry covers its own text
 * only: without this, what was written below it since would be lost (plan/SAFETY.md §5).
 *
 * @param moved the same as in the first half
 */
public record RefileRemove(MovedSubtree moved) implements Operation {
  public RefileRemove {
    Objects.requireNonNull(moved);
  }

  @Override
  public String name() {
    return "refile-remove";
  }

  @Override
  public Reach reach() {
    return Reach.SUBTREE;
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    if (!MovedSubtree.of(situation.file(), target).equals(moved)) {
      return new Outcome.Refused(
          Refusal.ENTRY_CHANGED_SINCE_COPY,
          situation.file().document().allEntries().get(target).span().start());
    }
    return new SubtreePlan(situation.file().document(), target).remove();
  }
}
