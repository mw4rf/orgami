package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * Entries that go away with those they contain, as {@code org-cut-subtree} removes them: the blank
 * lines before them stay, those after them go (oracle {@code cut-blank-lines}). The byte order mark
 * of the file stays (oracle {@code cut-byte-order-mark}).
 */
final class SubtreeRemoval {
  private static final char BYTE_ORDER_MARK = '\uFEFF';

  private SubtreeRemoval() {}

  /** Returns the text of a subtree, without the byte order mark of the file. */
  static Span span(Document document, int entry) {
    Span span = document.allEntries().get(entry).span();
    boolean marked =
        span.start() == 0 && !span.isEmpty() && document.source().charAt(0) == BYTE_ORDER_MARK;
    return marked ? new Span(1, span.end()) : span;
  }

  /** Returns the place in {@code allEntries} after the last entry of a subtree. */
  static int end(Document document, int entry) {
    List<Entry> all = document.allEntries();
    int level = all.get(entry).level();
    int next = entry + 1;
    while (next < all.size() && all.get(next).level() > level) {
      next++;
    }
    return next;
  }

  /** States in a plan that entries go away. */
  static void remove(PlanBuilder plan, int first, int end) {
    Document document = plan.document();
    for (int entry = first; entry < end; entry++) {
      Span own = document.allEntries().get(entry).ownSpan();
      int start = entry == first ? span(document, first).start() : own.start();
      plan.entries(new EntryChange.Removed(entry));
      plan.deleteLines(entry, new Span(start, own.end()));
    }
  }

  /**
   * Returns the outcome of removing entries and nothing else.
   *
   * @param end the place after the last of them
   */
  static Outcome plan(Document document, int first, int end) {
    Optional<EditPlan> everything = everything(document, first, end);
    if (everything.isPresent()) {
      return new Outcome.Planned(everything.get());
    }
    PlanBuilder plan = new PlanBuilder(document);
    remove(plan, first, end);
    return plan.build();
  }

  /**
   * Returns the plan that leaves a file without any text that had no final newline (oracle {@code
   * cut-only-no-final-newline}). {@link PlanBuilder} takes the newline of the line before what goes
   * away for the end of the new text, and there is no such line.
   */
  private static Optional<EditPlan> everything(Document document, int first, int end) {
    SourceText source = document.source();
    int start = span(document, first).start();
    boolean all = first == 0 && end == document.allEntries().size();
    boolean fromTheStart = start == 0 || source.charAt(start - 1) == BYTE_ORDER_MARK;
    String text = source.text();
    if (!all || !fromTheStart || text.endsWith("\n")) {
      return Optional.empty();
    }
    List<Region> regions = new ArrayList<>();
    List<EntryChange> changes = new ArrayList<>();
    for (int entry = first; entry < end; entry++) {
      Span own = document.allEntries().get(entry).ownSpan();
      regions.add(Region.lines(entry, new Span(Math.max(own.start(), start), own.end())));
      changes.add(new EntryChange.Removed(entry));
    }
    return Optional.of(
        new EditPlan(
            List.of(new TextEdit(start, source.length(), "")),
            regions,
            new StructuralDelta(Optional.empty(), changes, FinalNewline.ADDED)));
  }
}
