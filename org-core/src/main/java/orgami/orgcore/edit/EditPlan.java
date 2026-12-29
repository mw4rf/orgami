package orgami.orgcore.edit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.orgcore.edit.Region.Extent;
import orgami.orgcore.edit.Scope.EntryText;
import orgami.orgcore.edit.Scope.Place;
import orgami.orgcore.edit.StructuralDelta.Slot;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;

/**
 * A change to a text: ordered replacements that do not overlap (SAFETY S3), the regions they are
 * confined to (S4) and what they do to the structure (S5).
 *
 * <p>A plan is a claim. That the edits stay in the regions and have the stated effect is not
 * checked here but by the gate of the store. Two edits may touch; two insertions at one place give
 * their texts in the order of the list.
 *
 * <p>An edit never separates {@code \r} from the {@code \n} after it, nor makes such a pair out of
 * a {@code \r} that was alone, whatever the line endings of the text. In a text with mixed line
 * endings the {@code \r} is a character of its line, and an edit there must stop before it:
 * otherwise a change of the line would change its ending. The same holds for the two halves of a
 * character. The rule is the same for the text before and after, so that a plan that fits has an
 * inverse that fits.
 */
public record EditPlan(List<TextEdit> edits, List<Region> regions, StructuralDelta expectedDelta) {
  /**
   * @throws IllegalArgumentException if the edits are out of order or overlap
   */
  public EditPlan {
    edits = List.copyOf(edits);
    regions = List.copyOf(regions);
    Objects.requireNonNull(expectedDelta);
    int covered = 0;
    for (TextEdit edit : edits) {
      if (edit.start() < covered) {
        throw new IllegalArgumentException("out of order or overlapping: " + edit);
      }
      covered = edit.end();
    }
  }

  /** Returns the first reason why the edits do not fit a text, or nothing if they do. */
  public Optional<EditDefect> defectIn(SourceText source) {
    String text = source.text();
    for (int i = 0; i < edits.size(); i++) {
      TextEdit edit = edits.get(i);
      if (edit.end() > text.length()) {
        return Optional.of(new EditDefect(EditDefect.Kind.OUT_OF_BOUNDS, i, edit.end()));
      }
      Optional<EditDefect> defect =
          split(
              text,
              i,
              edit.span(),
              EditDefect.Kind.SPLITS_CHARACTER,
              EditDefect.Kind.SPLITS_LINE_ENDING);
      if (defect.isPresent()) {
        return defect;
      }
    }
    String result = splice(text);
    List<Span> replacements = new PositionMap(edits).replacements();
    for (int i = 0; i < edits.size(); i++) {
      Optional<EditDefect> defect =
          split(
              result,
              i,
              replacements.get(i),
              EditDefect.Kind.JOINS_CHARACTER,
              EditDefect.Kind.JOINS_LINE_ENDING);
      if (defect.isPresent()) {
        return defect;
      }
    }
    return Optional.empty();
  }

  private static Optional<EditDefect> split(
      String text, int edit, Span span, EditDefect.Kind character, EditDefect.Kind lineEnding) {
    for (int at : new int[] {span.start(), span.end()}) {
      if (at > 0 && at < text.length()) {
        char left = text.charAt(at - 1);
        char right = text.charAt(at);
        if (Character.isSurrogatePair(left, right)) {
          return Optional.of(new EditDefect(character, edit, at));
        }
        if (left == '\r' && right == '\n') {
          return Optional.of(new EditDefect(lineEnding, edit, at));
        }
      }
    }
    return Optional.empty();
  }

  private String splice(String text) {
    StringBuilder result = new StringBuilder(text.length());
    int covered = 0;
    for (TextEdit edit : edits) {
      result.append(text, covered, edit.start()).append(edit.replacement());
      covered = edit.end();
    }
    return result.append(text, covered, text.length()).toString();
  }

  /**
   * Applies the edits.
   *
   * @throws IllegalArgumentException if they do not fit, see {@link #defectIn}
   */
  public Applied apply(SourceText source) {
    Optional<EditDefect> defect = defectIn(source);
    if (defect.isPresent()) {
      throw new IllegalArgumentException("the edits do not fit: " + defect.get());
    }
    return new Applied(SourceText.of(splice(source.text())), new PositionMap(edits));
  }

  /**
   * Returns the plan that leads back. Its regions are what became of the regions of this plan.
   *
   * @param before the document this plan is for
   * @param after the document parsed from the result of this plan
   * @throws IllegalArgumentException if a document is not the right one
   */
  public EditPlan inverse(Document before, Document after) {
    Applied applied = apply(before.source());
    if (!applied.text().equals(after.source())) {
      throw new IllegalArgumentException("not the result of this plan");
    }
    StructuralDelta delta = expectedDelta.inverse(DocumentOutline.of(before));
    OwnSpans owners = OwnSpans.of(after);
    List<Region> back = new ArrayList<>();
    for (Region region : regions) {
      if (region.scope() != Place.END_OF_FILE) {
        Span span = applied.positions().hull(region.span());
        for (Region part : Region.covering(owners, span)) {
          back.add(new Region(part.span(), part.scope(), extent(region, after.source(), span)));
        }
      }
    }
    if (hasEndOfFile(regions)) {
      endOfFile(after.source(), delta.finalNewline()).ifPresent(back::add);
    }
    return new EditPlan(inverseEdits(before.source()), distinct(back), delta);
  }

  private List<TextEdit> inverseEdits(SourceText before) {
    List<Span> replacements = new PositionMap(edits).replacements();
    List<TextEdit> inverse = new ArrayList<>(edits.size());
    for (int i = 0; i < edits.size(); i++) {
      inverse.add(TextEdit.replace(replacements.get(i), before.text(edits.get(i).span())));
    }
    return inverse;
  }

  /** A region stays within a line only if what became of it does. */
  private static Extent extent(Region region, SourceText source, Span span) {
    return source.text(span).indexOf('\n') < 0 ? region.extent() : Extent.LINES;
  }

  /** Returns the region that a change of the final newline needs. */
  private static Optional<Region> endOfFile(SourceText source, FinalNewline change) {
    int length = source.length();
    return switch (change) {
      case ADDED -> Optional.of(Region.endOfFile(length));
      case REMOVED -> {
        int start = source.text().endsWith("\r\n") ? length - 2 : length - 1;
        yield Optional.of(new Region(new Span(start, length), Place.END_OF_FILE, Extent.LINES));
      }
      case KEPT, ABSENT -> Optional.empty();
    };
  }

  private static boolean hasEndOfFile(List<Region> regions) {
    return regions.stream().anyMatch(region -> region.scope() == Place.END_OF_FILE);
  }

  private static List<Region> distinct(List<Region> regions) {
    return regions.stream().distinct().toList();
  }

  /**
   * Returns one plan for this change followed by another one.
   *
   * @param before the document this plan is for
   * @param second a plan for the result of this one
   * @throws IllegalArgumentException if a plan does not fit
   */
  public EditPlan then(Document before, EditPlan second) {
    Applied middle = apply(before.source());
    Applied last = second.apply(middle.text());
    OwnSpans owners = OwnSpans.of(before);
    StructuralDelta delta = expectedDelta.then(second.expectedDelta, owners.entryCount());
    PositionMap back = new PositionMap(inverseEdits(before.source()));
    List<TextEdit> composed = compose(before.source(), last, second, back);

    List<Region> all = new ArrayList<>(regions);
    List<Slot> entries = expectedDelta.slots(owners.entryCount());
    for (Region region : second.regions) {
      origin(region.scope(), entries)
          .ifPresent(scope -> {
            Span own =
                scope instanceof EntryText(int index)
                    ? owners.entry(index)
                    : owners.zerothSection();
            Span span = back.hull(region.span());
            all.add(new Region(clamp(span, own), scope, region.extent()));
          });
    }
    List<Region> result = new ArrayList<>();
    for (Region region : all) {
      if (region.scope() != Place.END_OF_FILE) {
        result.add(widened(region, composed, before.source()));
      }
    }
    if (hasEndOfFile(regions) || hasEndOfFile(second.regions)) {
      endOfFile(before.source(), delta.finalNewline()).ifPresent(result::add);
    }
    return new EditPlan(composed, distinct(result), delta);
  }

  /** Returns what a part of the text in the middle was in the first text; nothing if it is new. */
  private static Optional<Scope> origin(Scope scope, List<Slot> entries) {
    if (scope instanceof EntryText(int index)) {
      OptionalInt origin = entries.get(index).origin();
      return origin.isPresent() ? Optional.of(new EntryText(origin.getAsInt())) : Optional.empty();
    }
    return scope == Place.END_OF_FILE ? Optional.empty() : Optional.of(scope);
  }

  /** What was removed next to a region is not in it. */
  private static Span clamp(Span span, Span own) {
    int start = Math.clamp(span.start(), own.start(), own.end());
    return new Span(start, Math.clamp(span.end(), start, own.end()));
  }

  /** Edits that touch are one edit once composed, so it may bring lines to a region of a line. */
  private static Region widened(Region region, List<TextEdit> edits, SourceText source) {
    boolean lines =
        source.text(region.span()).indexOf('\n') >= 0
            || edits.stream()
                .anyMatch(edit ->
                    edit.start() <= region.span().end()
                        && edit.end() >= region.span().start()
                        && edit.replacement().indexOf('\n') >= 0);
    return lines ? new Region(region.span(), region.scope(), Extent.LINES) : region;
  }

  /**
   * Composes the edits. In the text in the middle, each edit of this plan has made a range and each
   * edit of the second one replaces a range. Ranges that touch, directly or through others, become
   * one edit; the others are taken as they are.
   */
  private List<TextEdit> compose(
      SourceText before, Applied last, EditPlan second, PositionMap back) {
    List<Span> made = new PositionMap(edits).replacements();
    List<TextEdit> composed = new ArrayList<>();
    int first = 0;
    int next = 0;
    while (first < edits.size() || next < second.edits.size()) {
      int firstStart = first;
      int nextStart = next;
      int start =
          Math.min(
              first < made.size() ? made.get(first).start() : Integer.MAX_VALUE,
              next < second.edits.size() ? second.edits.get(next).start() : Integer.MAX_VALUE);
      int end = start;
      while (true) {
        if (first < made.size() && made.get(first).start() <= end) {
          end = Math.max(end, made.get(first++).end());
        } else if (next < second.edits.size() && second.edits.get(next).start() <= end) {
          end = Math.max(end, second.edits.get(next++).end());
        } else {
          break;
        }
      }
      if (next == nextStart) {
        composed.addAll(edits.subList(firstStart, first));
        continue;
      }
      Span old = back.hull(new Span(start, end));
      if (first == firstStart) {
        for (TextEdit edit : second.edits.subList(nextStart, next)) {
          int shift = old.start() - start;
          composed.add(new TextEdit(edit.start() + shift, edit.end() + shift, edit.replacement()));
        }
        continue;
      }
      String replacement = last.text().text(last.positions().hull(new Span(start, end)));
      if (!before.text(old).equals(replacement)) {
        composed.add(TextEdit.replace(old, replacement));
      }
    }
    return composed;
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "EditPlan[edits=" + edits + ", regions=" + regions.size() + "]";
  }
}
