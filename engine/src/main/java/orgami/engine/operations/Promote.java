package orgami.engine.operations;

import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Entry;

/**
 * Moves an entry one level up (plan/FIDELITY.md, F13), as {@code org-promote-subtree} and {@code
 * org-do-promote} do. No statistics cookie is brought up to date, whatever the new parents.
 *
 * @param withChildren whether the entries it contains change level too; if not, some may get
 *     another parent (oracle {@code promote-entry-only})
 */
public record Promote(boolean withChildren) implements Operation {
  @Override
  public String name() {
    return "promote-entry";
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
    if (entries.get(target).level() == 1) {
      // Oracle promote-subtree-top-level, promote-entry-top-level.
      plan.refuse(Refusal.FIRST_LEVEL, entries.get(target).span().start());
      return plan.build();
    }
    StructureOptions options = StructureOptions.of(file.document());
    LevelShift levels = new LevelShift(plan, file.settings().syntax(), situation.preferences());
    int end = withChildren ? OutlinePaths.subtreeEnd(entries, target) : target + 1;
    for (int i = target; i < end; i++) {
      Entry entry = entries.get(i);
      levels.to(i, options.above(entry.level()));
    }
    return plan.build();
  }
}
