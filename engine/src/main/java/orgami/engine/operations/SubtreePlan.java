package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * The plans that take a subtree away, or put it elsewhere in its file. An entry has the blank lines
 * after it: they go with it, and none is added (oracle {@code refile-target-blank-lines}, {@code
 * move-subtree-down-two-blanks}).
 */
final class SubtreePlan {
  private final Document document;
  private final List<Entry> entries;
  private final int first;
  private final int end;

  SubtreePlan(Document document, int entry) {
    this.document = document;
    this.entries = document.allEntries();
    this.first = entry;
    this.end = MovedSubtree.end(entries, entry);
  }

  Outcome remove() {
    return replace(first, List.of(), List.of());
  }

  /**
   * Moves the subtree, with a text that may have changed.
   *
   * @param position the entry that it comes before, or the number of entries; in the subtree or
   *     next to it, the subtree stays where it is
   * @param outlines the structure of {@code lines}, not derived from them
   */
  Outcome move(int position, MovedSubtree old, List<String> lines, List<EntryOutline> outlines) {
    boolean stays = first <= position && position <= end;
    if (stays && lines.equals(old.lines())) {
      return new Outcome.NoChange();
    }
    Outcome outcome = replace(stays ? first : position, lines, outlines);
    // Two entries with the same text have changed places.
    return outcome instanceof Outcome.Planned(EditPlan plan)
            && plan.apply(document.source()).text().equals(document.source())
        ? new Outcome.NoChange()
        : outcome;
  }

  private Outcome replace(int position, List<String> lines, List<EntryOutline> outlines) {
    if (isWholeUnfinishedText()) {
      return replaceAll(lines, outlines);
    }
    SourceText source = document.source();
    if (position == entries.size()
        && !source.text().endsWith("\n")
        && !lines.isEmpty()
        && lines.getLast().endsWith("\r")) {
      // The newline that the file lacks would be another edit than the carriage return before it.
      return new Outcome.Refused(Refusal.CARRIAGE_RETURN, source.length());
    }
    PlanBuilder plan = new PlanBuilder(document);
    if (!lines.isEmpty()) {
      plan.addEntries(position, lines, outlines);
    }
    IntStream.range(first, end)
        .forEach(entry -> {
          plan.entries(new EntryChange.Removed(entry));
          plan.deleteLines(entry, entries.get(entry).ownSpan());
        });
    return plan.build();
  }

  /**
   * Whether nothing but a byte order mark comes before the subtree, and the file ends in it without
   * a newline. {@link PlanBuilder} looks for the line before to know what happens to the end.
   */
  private boolean isWholeUnfinishedText() {
    SourceText source = document.source();
    int start = entries.get(first).span().start();
    return end == entries.size()
        && !source.text().endsWith("\n")
        && source.text().substring(0, start).indexOf('\n') < 0;
  }

  private Outcome replaceAll(List<String> lines, List<EntryOutline> outlines) {
    SourceText source = document.source();
    if (source.lineEndings().style() == LineEndings.Style.MIXED || source.text().endsWith("\r")) {
      return new Outcome.Refused(Refusal.CARRIAGE_RETURN, source.length());
    }
    String ending = source.lineEndings().style() == LineEndings.Style.CRLF ? "\r\n" : "\n";
    StringBuilder text = new StringBuilder();
    lines.forEach(line -> text.append(line).append(ending));
    List<Region> regions = new ArrayList<>();
    List<EntryChange> changes = new ArrayList<>();
    outlines.forEach(outline -> changes.add(new EntryChange.Added(first, outline)));
    for (int entry = first; entry < end; entry++) {
      regions.add(Region.lines(entry, entries.get(entry).ownSpan()));
      changes.add(new EntryChange.Removed(entry));
    }
    Span all = new Span(entries.get(first).span().start(), source.length());
    // An empty text lacks no newline, so it is there in any case.
    return new Outcome.Planned(
        new EditPlan(
            List.of(TextEdit.replace(all, text.toString())),
            regions,
            new StructuralDelta(Optional.empty(), changes, FinalNewline.ADDED)));
  }
}
