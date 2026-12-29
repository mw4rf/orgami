package orgami.engine.operations;

import java.util.Objects;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Removes from its file an entry that another file has received, the second half of archiving
 * (plan/FIDELITY.md, F14). {@link Archiving} makes it.
 *
 * <p>The statistics cookies of the parent are brought up to date. Emacs does so for the parent of
 * the headline that follows, which is another one after a last child (oracle {@code
 * archive-parent-cookie*}).
 *
 * @param text what the archive has received, as it was in the file: if the entry holds anything
 *     else by now, it stays
 */
public record RemoveArchived(String text) implements Operation {
  public RemoveArchived {
    Objects.requireNonNull(text);
  }

  @Override
  public String name() {
    return "archive-remove";
  }

  @Override
  public Reach reach() {
    return Reach.SUBTREE;
  }

  @Override
  public Outcome plan(Situation situation) {
    Document document = situation.file().document();
    int target = situation.target();
    if (!document.source().text(SubtreeRemoval.span(document, target)).equals(text)) {
      return new Outcome.Refused(
          Refusal.ARCHIVED_ENTRY_CHANGED, document.allEntries().get(target).span().start());
    }
    PlanSequence steps = new PlanSequence(situation);
    remove(steps, target);
    return steps.build();
  }

  /** Removes an entry, then counts what its parent still has. */
  static void remove(PlanSequence steps, int target) {
    Document document = steps.document();
    int offset = document.allEntries().get(target).span().start();
    int parent = parent(document, target);
    steps.add(
        SubtreeRemoval.plan(
            document, target, OutlinePaths.subtreeEnd(document.allEntries(), target)),
        offset);
    if (parent < 0 || steps.isRefused()) {
      return;
    }
    Situation after = steps.at(parent);
    SourceText source = steps.document().source();
    Entry entry = steps.document().allEntries().get(parent);
    if (Headline.of(source, entry, after.file().settings().syntax()).hasCookies()) {
      steps.add(new UpdateCookies(false).plan(after), entry.span().start());
    }
  }

  private static int parent(Document document, int entry) {
    int level = document.allEntries().get(entry).level();
    int above = entry - 1;
    while (above >= 0 && document.allEntries().get(above).level() >= level) {
      above--;
    }
    return above;
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "RemoveArchived[length=" + text.length() + "]";
  }
}
