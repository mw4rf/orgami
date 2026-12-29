package orgami.store;

import static orgami.store.GateFailure.Reason.CHANGE_OUTSIDE_REGIONS;
import static orgami.store.GateFailure.Reason.EDIT_OUTSIDE_REGIONS;
import static orgami.store.GateFailure.Reason.REGION_NOT_IN_SCOPE;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.Scope.EntryText;
import orgami.orgcore.edit.Scope.Place;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.Span;

/**
 * Check G1: nothing changes outside the declared regions (SAFETY S4).
 *
 * <p>What changed is found from the two texts and the regions, without the edits. A difference
 * computed in the usual way has several equally short forms, some of which lie beside the region
 * when the inserted text resembles its surroundings, so a right plan would be refused. Here the
 * question is put the other way: the pieces of the old text between the regions must all be in the
 * new text, whole, in order, the first at its start and the last at its end. That is so exactly
 * when there is a way to go from one text to the other by changing the regions only.
 */
final class GateContainment {
  private GateContainment() {}

  static List<GateFailure> check(String before, String after, OwnSpans owners, EditPlan plan) {
    List<GateFailure> failures = new ArrayList<>();
    for (Region region : plan.regions()) {
      if (!isInScope(region, before, owners, plan.expectedDelta().finalNewline())) {
        failures.add(new GateFailure(REGION_NOT_IN_SCOPE, region.span().start()));
      }
    }
    SpanUnion allowed = SpanUnion.of(plan.regions().stream().map(Region::span).toList());
    for (TextEdit edit : plan.edits()) {
      if (!allowed.covers(edit.span())) {
        failures.add(new GateFailure(EDIT_OUTSIDE_REGIONS, edit.start()));
      }
    }
    // A region beyond the text is refused above, and has no text to compare.
    if (allowed.spans().isEmpty() || allowed.spans().getLast().end() <= before.length()) {
      changeOutside(before, after, allowed.spans())
          .ifPresent(at -> failures.add(new GateFailure(CHANGE_OUTSIDE_REGIONS, at)));
    }
    return failures;
  }

  /** Returns whether a region is a part of what it says it is a part of. */
  private static boolean isInScope(
      Region region, String before, OwnSpans owners, FinalNewline finalNewline) {
    return switch (region.scope()) {
      case EntryText(int index) ->
          index < owners.entryCount() && owners.entry(index).contains(region.span());
      case Place.ZEROTH_SECTION -> owners.zerothSection().contains(region.span());
      case Place.END_OF_FILE ->
          switch (finalNewline) {
            case ADDED -> region.span().equals(new Span(before.length(), before.length()));
            case REMOVED -> region.span().equals(finalTerminator(before));
            case KEPT, ABSENT -> false;
          };
    };
  }

  /** Returns the span of the last line ending of a text, empty if the last line has none. */
  static Span finalTerminator(String text) {
    int length = text.endsWith("\r\n") ? 2 : text.endsWith("\n") ? 1 : 0;
    return new Span(text.length() - length, text.length());
  }

  /** Returns the offset in the old text where a piece outside the regions is first missing. */
  private static OptionalInt changeOutside(String before, String after, List<Span> regions) {
    if (regions.isEmpty()) {
      return before.equals(after)
          ? OptionalInt.empty()
          : OptionalInt.of(commonPrefix(before, after));
    }
    int start = regions.getFirst().start();
    if (!after.startsWith(before.substring(0, start))) {
      return OptionalInt.of(commonPrefix(before, after));
    }
    int end = regions.getLast().end();
    int limit = after.length() - (before.length() - end);
    if (limit < start || !after.endsWith(before.substring(end))) {
      return OptionalInt.of(end);
    }
    int at = start;
    for (int i = 1; i < regions.size(); i++) {
      int pieceStart = regions.get(i - 1).end();
      String piece = before.substring(pieceStart, regions.get(i).start());
      int found = after.indexOf(piece, at);
      if (found < 0 || found + piece.length() > limit) {
        return OptionalInt.of(pieceStart);
      }
      at = found + piece.length();
    }
    return OptionalInt.empty();
  }

  static int commonPrefix(String one, String other) {
    int at = 0;
    while (at < one.length() && at < other.length() && one.charAt(at) == other.charAt(at)) {
      at++;
    }
    return at;
  }
}
