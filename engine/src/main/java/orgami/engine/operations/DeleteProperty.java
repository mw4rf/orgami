package orgami.engine.operations;

import java.util.Objects;

/**
 * Removes a property (plan/FIDELITY.md, F09), as {@code org-delete-property} does: every line that
 * has the key or adds to its value, and the drawer if nothing remains in it.
 *
 * <p>An entry must not be designated by the identifier that the change takes away: for the key
 * {@code ID}, use {@code EntryRef.captureByContent}.
 *
 * @param key letter case does not matter; {@code KEY+} removes only the lines that add to the value
 */
public record DeleteProperty(PropertyHolder holder, String key) implements Operation {
  public DeleteProperty {
    Objects.requireNonNull(holder);
    Objects.requireNonNull(key);
  }

  @Override
  public String name() {
    return "delete-property";
  }

  @Override
  public Reach reach() {
    return holder.reach();
  }

  @Override
  public Outcome plan(Situation situation) {
    PlanBuilder plan = new PlanBuilder(situation.file().document());
    PropertyRules.refusal(key).ifPresent(reason -> plan.refuse(reason, holder.offset(situation)));
    PropertyDrawer drawer = holder.drawer(plan, situation);
    drawer.delete(key);
    drawer.write();
    return plan.build();
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "DeleteProperty[holder=" + holder + "]";
  }
}
