package orgami.engine.operations;

import java.util.List;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Moves an entry, with those it contains, past its siblings (plan/FIDELITY.md, F12), as {@code
 * org-move-subtree-down} and {@code org-move-subtree-up} do. Not a character of the texts that
 * change places is touched, and the entry never leaves its parent.
 *
 * @param siblings how many are passed: downwards if positive, upwards if negative
 */
public record MoveSubtree(int siblings) implements Operation {
  @Override
  public String name() {
    return "move-subtree";
  }

  @Override
  public Reach reach() {
    return Reach.SUBTREE;
  }

  @Override
  public Outcome plan(Situation situation) {
    int target = situation.target();
    Document document = situation.file().document();
    List<Entry> entries = document.allEntries();
    int at = target;
    for (int passed = 0; passed != siblings; passed += Integer.signum(siblings)) {
      at = siblings > 0 ? next(entries, at) : previous(entries, at);
      if (at < 0) {
        return new Outcome.Refused(Refusal.NO_SIBLING_TO_PASS, entries.get(target).span().start());
      }
    }
    int position = siblings > 0 ? OutlinePaths.subtreeEnd(entries, at) : at;
    MovedSubtree moved = MovedSubtree.of(situation.file(), target);
    return new SubtreePlan(document, target)
        .move(
            position,
            moved,
            moved.lines(),
            DocumentOutline.of(document)
                .entries()
                .subList(target, OutlinePaths.subtreeEnd(entries, target)));
  }

  /**
   * An entry of a higher level is no sibling, although it may have the same parent (oracle {@code
   * move-subtree-down-over-deeper}).
   */
  private static int next(List<Entry> entries, int entry) {
    int next = OutlinePaths.subtreeEnd(entries, entry);
    return next < entries.size() && entries.get(next).level() == entries.get(entry).level()
        ? next
        : -1;
  }

  private static int previous(List<Entry> entries, int entry) {
    int level = entries.get(entry).level();
    int previous = entry - 1;
    while (previous >= 0 && entries.get(previous).level() > level) {
      previous--;
    }
    return previous >= 0 && entries.get(previous).level() == level ? previous : -1;
  }
}
