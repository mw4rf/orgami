package orgami.store;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.EntryChange;
import orgami.orgcore.edit.EntryChange.Added;
import orgami.orgcore.edit.EntryChange.Removed;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;

/**
 * Makes a plan out of edits whose result is known: those of the journal, or the whole text of a new
 * file. The edits say where the change is; the delta comes from the two documents and not from the
 * edits, so that the gate has something to compare.
 *
 * <p>The entries before the first one that differs and after the last one are kept. Those in
 * between are declared as removed and added again, whether they differ or not: the claim is then
 * less precise than that of the operation that is undone, but it is complete.
 */
final class Restoration {
  /** A document in its parts. */
  private record Side(Document document, OwnSpans parts, DocumentOutline outline) {
    static Side of(Document document) {
      return new Side(document, OwnSpans.of(document), DocumentOutline.of(document));
    }

    int count() {
      return parts.entryCount();
    }

    String text(Span part) {
      return document.source().text(part);
    }

    boolean isLast(Span part) {
      return part.end() == document.source().length();
    }
  }

  private final Side now;
  private final Side then;
  private final FinalNewline finalNewline;

  private Restoration(Document now, Document then) {
    this.now = Side.of(now);
    this.then = Side.of(then);
    this.finalNewline = FinalNewline.between(now.text(), then.text());
  }

  /**
   * @param now the document to change
   * @param then what it must become
   * @param edits lead from one to the other
   */
  static EditPlan plan(Document now, Document then, List<TextEdit> edits) {
    return new Restoration(now, then).plan(edits);
  }

  private EditPlan plan(List<TextEdit> edits) {
    List<Region> regions =
        edits.stream()
            .flatMap(edit -> Region.covering(now.parts(), edit.span()).stream())
            .distinct()
            .toList();
    Optional<BodyOutline> zeroth =
        isSameText(now.parts().zerothSection(), then.parts().zerothSection())
            ? Optional.empty()
            : Optional.of(then.outline().zerothSection());
    return new EditPlan(edits, regions, new StructuralDelta(zeroth, changes(), finalNewline));
  }

  private List<EntryChange> changes() {
    int shortest = Math.min(now.count(), then.count());
    int first = 0;
    while (first < shortest && isSame(first, first)) {
      first++;
    }
    int last = 0;
    while (last < shortest - first && isSame(now.count() - 1 - last, then.count() - 1 - last)) {
      last++;
    }
    List<EntryChange> changes = new ArrayList<>();
    for (EntryOutline outline : then.outline().entries().subList(first, then.count() - last)) {
      changes.add(new Added(first, outline));
    }
    for (int entry = first; entry < now.count() - last; entry++) {
      changes.add(new Removed(entry));
    }
    return changes;
  }

  private boolean isSame(int nowEntry, int thenEntry) {
    return now.outline().entries().get(nowEntry).equals(then.outline().entries().get(thenEntry))
        && isSameText(now.parts().entry(nowEntry), then.parts().entry(thenEntry));
  }

  /** The change of the final newline of the file is declared apart: it is no change of the part. */
  private boolean isSameText(Span nowPart, Span thenPart) {
    String one = now.text(nowPart);
    String other = then.text(thenPart);
    return one.equals(other)
        || finalNewline != FinalNewline.KEPT
            && now.isLast(nowPart)
            && then.isLast(thenPart)
            && withoutEnd(one).equals(withoutEnd(other));
  }

  private static String withoutEnd(String text) {
    return text.substring(0, GateContainment.finalTerminator(text).start());
  }

  /** The edits of the journal as edits of the text that these bytes hold. */
  static List<TextEdit> edits(List<ByteEdit> edits, byte[] content) {
    List<TextEdit> result = new ArrayList<>();
    int bytes = 0;
    int units = 0;
    for (ByteEdit edit : edits) {
      int start = units + units(content, bytes, edit.start());
      int end = start + units(content, edit.start(), edit.end());
      result.add(new TextEdit(start, end, new String(edit.replacement(), StandardCharsets.UTF_8)));
      bytes = edit.end();
      units = end;
    }
    return result;
  }

  private static int units(byte[] content, int start, int end) {
    return new String(content, start, end - start, StandardCharsets.UTF_8).length();
  }
}
