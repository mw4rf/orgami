package orgami.engine.operations;

import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Entry;

/**
 * Moves an entry one level down (plan/FIDELITY.md, F13), as {@code org-demote-subtree} and {@code
 * org-do-demote} do. No statistics cookie is brought up to date, whatever the new parents.
 *
 * @param withChildren whether the entries it contains change level too; if not, some may get
 *     another parent (oracle {@code demote-entry-only})
 */
public record Demote(boolean withChildren) implements Operation {
  @Override
  public String name() {
    return "demote-entry";
  }

  @Override
  public Reach reach() {
    return withChildren ? Reach.SUBTREE : Reach.ENTRY;
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    OrgFile file = situation.file();
    var entries = file.document().allEntries();
    PlanBuilder plan = new PlanBuilder(file.document());
    StructureOptions options = StructureOptions.of(file.document());
    LevelShift levels = new LevelShift(plan, file.settings().syntax(), situation.preferences());
    int end = withChildren ? OutlinePaths.subtreeEnd(entries, target) : target + 1;
    for (int i = target; i < end; i++) {
      Entry entry = entries.get(i);
      levels.to(i, options.below(entry.level()));
    }
    return plan.build();
  }
}
