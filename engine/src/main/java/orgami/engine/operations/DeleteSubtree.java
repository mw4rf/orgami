package orgami.engine.operations;

import java.util.List;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Removes an entry with those it contains (plan/FIDELITY.md, F20), as {@code org-cut-subtree} does.
 * The statistics cookie of the parent stays as it is (oracle {@code cut-parent-cookie}).
 *
 * @param count how many siblings are removed, the entry and those after it: the prefix argument of
 *     Emacs
 */
public record DeleteSubtree(int count) implements Operation {
  /**
   * @throws IllegalArgumentException if there is nothing to remove
   */
  public DeleteSubtree {
    if (count < 1) {
      throw new IllegalArgumentException("not a number of entries: " + count);
    }
  }

  /** Removes the entry and none of its siblings. */
  public DeleteSubtree() {
    this(1);
  }

  @Override
  public String name() {
    return "delete-subtree";
  }

  /** The siblings after an entry are no part of it. */
  @Override
  public Reach reach() {
    return count == 1 ? Reach.SUBTREE : Reach.WHOLE_FILE;
  }

  @Override
  public Outcome plan(Situation situation) {
    int first = situation.target();
    Document document = situation.file().document();
    List<Entry> all = document.allEntries();
    int end = OutlinePaths.subtreeEnd(document.allEntries(), first);
    for (int i = 1; i < count; i++) {
      if (end == all.size() || all.get(end).level() != all.get(first).level()) {
        return new Outcome.Refused(Refusal.TOO_FEW_SIBLINGS, all.get(first).span().start());
      }
      end = OutlinePaths.subtreeEnd(document.allEntries(), end);
    }
    return SubtreeRemoval.plan(document, first, end);
  }
}
