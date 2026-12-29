package orgami.store;

import static orgami.store.GateFailure.Reason.DELTA_DOES_NOT_FIT;
import static orgami.store.GateFailure.Reason.DRAWERS_DIFFER;
import static orgami.store.GateFailure.Reason.ENTRY_COUNT;
import static orgami.store.GateFailure.Reason.HEADLINE_DIFFERS;
import static orgami.store.GateFailure.Reason.NO_EFFECT;
import static orgami.store.GateFailure.Reason.PLANNING_DIFFERS;
import static orgami.store.GateFailure.Reason.PROPERTIES_DIFFER;
import static orgami.store.GateFailure.Reason.TITLE_OF_SEVERAL_LINES;
import static orgami.store.GateFailure.Reason.TITLE_READ_AS_STRUCTURE;
import static orgami.store.GateFailure.Reason.UNBALANCED_DELIMITER;
import static orgami.store.GateFailure.Reason.UNDECLARED_BLOCK;
import static orgami.store.GateFailure.Reason.UNDECLARED_CHANGE;
import static orgami.store.GateFailure.Reason.UNDECLARED_HEADLINE;
import static orgami.store.GateFailure.Reason.UNDECLARED_KEYWORD_LINE;
import static orgami.store.GateFailure.Reason.UNDECLARED_LOSS;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.StructuralDelta.Slot;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;

/**
 * Checks G3, G4 and G8: the parts of the new document are those that the delta announces (SAFETY
 * S5).
 *
 * <p>The delta gives the whole list of entries of the new text, so each is compared with the one at
 * the same place. The texts themselves are compared, not their hashes. An entry whose text is the
 * same must also be read the same way: in a file with {@code \r\n} endings, one {@code \n} alone
 * changes how every headline is read.
 */
final class GateStructure {
  private final SourceText before;
  private final SourceText after;
  private final OwnSpans oldParts;
  private final OwnSpans newParts;
  private final DocumentOutline oldOutline;
  private final DocumentOutline newOutline;
  private final StructuralDelta delta;

  /** The entries that the new text must have; nothing if the delta does not fit. */
  private final Optional<List<Slot>> slots;

  GateStructure(Document before, Document after, StructuralDelta delta) {
    this.before = before.source();
    this.after = after.source();
    this.oldParts = OwnSpans.of(before);
    this.newParts = OwnSpans.of(after);
    this.oldOutline = DocumentOutline.of(before);
    this.newOutline = DocumentOutline.of(after);
    this.delta = delta;
    int count = oldParts.entryCount();
    this.slots = delta.fits(count) ? Optional.of(delta.slots(count)) : Optional.empty();
  }

  /** The entries of the new text at the places where the delta has them, if the numbers agree. */
  Optional<List<Slot>> aligned() {
    return slots.filter(expected -> expected.size() == newParts.entryCount());
  }

  OwnSpans newParts() {
    return newParts;
  }

  DocumentOutline oldOutline() {
    return oldOutline;
  }

  DocumentOutline newOutline() {
    return newOutline;
  }

  /** Check G3: what is not declared as changed has the same text, in the same order. */
  List<GateFailure> outsideIdentity() {
    List<GateFailure> failures = new ArrayList<>();
    if (delta.zerothSection().isEmpty()) {
      String expected = expectedText(oldParts.zerothSection(), newParts.zerothSection());
      if (!expected.equals(after.text(newParts.zerothSection()))) {
        failures.add(new GateFailure(UNDECLARED_CHANGE, 0));
      }
    }
    if (aligned().isPresent()) {
      for (int i = 0; i < newParts.entryCount(); i++) {
        Slot slot = aligned().get().get(i);
        if (slot.outline().isEmpty()) {
          Span old = oldParts.entry(slot.origin().orElseThrow());
          if (!expectedText(old, newParts.entry(i)).equals(after.text(newParts.entry(i)))) {
            failures.add(new GateFailure(UNDECLARED_CHANGE, old.start()));
          }
        }
      }
    } else {
      slots
          .flatMap(this::firstLoss)
          .ifPresent(old -> failures.add(new GateFailure(UNDECLARED_LOSS, old.start())));
    }
    return failures;
  }

  /** Returns the first entry to be kept that does not follow the ones before it. */
  private Optional<Span> firstLoss(List<Slot> expected) {
    int next = 0;
    for (Slot slot : expected) {
      if (slot.outline().isEmpty()) {
        Span old = oldParts.entry(slot.origin().orElseThrow());
        while (next < newParts.entryCount()
            && !expectedText(old, newParts.entry(next)).equals(after.text(newParts.entry(next)))) {
          next++;
        }
        if (next == newParts.entryCount()) {
          return Optional.of(old);
        }
        next++;
      }
    }
    return Optional.empty();
  }

  /**
   * Returns the text that a part must have if it is not declared as changed: the one it has, except
   * for the final newline of the file. An added one completes the last line of the old text. A
   * removed one is missing from the last line of the new text.
   */
  private String expectedText(Span old, Span now) {
    String text = before.text(old);
    if (delta.finalNewline() == FinalNewline.ADDED && old.end() == before.length()) {
      boolean carriageReturn = before.lineEndings().style() == LineEndings.Style.CRLF;
      return text + (carriageReturn ? "\r\n" : "\n");
    }
    if (delta.finalNewline() == FinalNewline.REMOVED && now.end() == after.length()) {
      return text.substring(0, GateContainment.finalTerminator(text).start());
    }
    return text;
  }

  /** Check G4: the entries, headlines, planning lines, properties and drawers are as declared. */
  List<GateFailure> structuralDelta() {
    List<GateFailure> failures = new ArrayList<>();
    BodyOutline zeroth = delta.zerothSection().orElse(oldOutline.zerothSection());
    compareBodies(zeroth, newOutline.zerothSection(), 0, failures);
    if (delta.zerothSection().isPresent()
        && before.text(oldParts.zerothSection()).equals(after.text(newParts.zerothSection()))) {
      failures.add(new GateFailure(NO_EFFECT, 0));
    }
    if (slots.isEmpty()) {
      failures.add(new GateFailure(DELTA_DOES_NOT_FIT, before.length()));
    } else if (aligned().isEmpty()) {
      failures.add(new GateFailure(ENTRY_COUNT, firstUnexpected(slots.get())));
    } else {
      compareEntries(aligned().get(), failures);
    }
    return failures;
  }

  private void compareEntries(List<Slot> expected, List<GateFailure> failures) {
    for (int i = 0; i < expected.size(); i++) {
      EntryOutline declared = declared(expected.get(i));
      EntryOutline found = newOutline.entries().get(i);
      int at = newParts.entry(i).start();
      if (!sameHeadline(declared, found)) {
        failures.add(new GateFailure(HEADLINE_DIFFERS, at));
      }
      if (!declared.planning().equals(found.planning())) {
        failures.add(new GateFailure(PLANNING_DIFFERS, at));
      }
      compareBodies(declared.body(), found.body(), at, failures);
      if (saysChanged(expected.get(i)) && hasOldText(expected.get(i), i)) {
        failures.add(new GateFailure(NO_EFFECT, at));
      }
    }
  }

  private static void compareBodies(
      BodyOutline declared, BodyOutline found, int at, List<GateFailure> failures) {
    if (!declared.properties().equals(found.properties())) {
      failures.add(new GateFailure(PROPERTIES_DIFFER, at));
    }
    if (!declared.drawers().equals(found.drawers())) {
      failures.add(new GateFailure(DRAWERS_DIFFER, at));
    }
  }

  private static boolean saysChanged(Slot slot) {
    return slot.origin().isPresent() && slot.outline().isPresent();
  }

  private boolean hasOldText(Slot slot, int entry) {
    return before
        .text(oldParts.entry(slot.origin().orElseThrow()))
        .equals(after.text(newParts.entry(entry)));
  }

  private EntryOutline declared(Slot slot) {
    return slot.outline().orElseGet(() -> oldOutline.entries().get(slot.origin().orElseThrow()));
  }

  private static boolean sameHeadline(EntryOutline declared, EntryOutline found) {
    return declared.title().equals(found.title()) && sameAroundTitle(declared, found);
  }

  private static boolean sameAroundTitle(EntryOutline declared, EntryOutline found) {
    return declared.level() == found.level()
        && declared.keyword().equals(found.keyword())
        && declared.priority().equals(found.priority())
        && declared.commented() == found.commented()
        && declared.tags().equals(found.tags());
  }

  /** Returns where the first entry that is not the declared one starts, or the end of the text. */
  private int firstUnexpected(List<Slot> expected) {
    for (int i = 0; i < newParts.entryCount(); i++) {
      if (i == expected.size()
          || !sameHeadline(declared(expected.get(i)), newOutline.entries().get(i))) {
        return newParts.entry(i).start();
      }
    }
    return after.length();
  }

  /**
   * Check G8: no text became structure by accident. The parser does not say what an operation meant
   * to insert; what is here and was not declared was not meant.
   */
  List<GateFailure> syntaxSafety() {
    List<GateFailure> failures = new ArrayList<>();
    slots
        .filter(expected -> expected.size() < newParts.entryCount())
        .map(this::firstUnexpected)
        .ifPresent(at -> failures.add(new GateFailure(UNDECLARED_HEADLINE, at)));
    BodyOutline zeroth = delta.zerothSection().orElse(oldOutline.zerothSection());
    compareLines(zeroth, newOutline.zerothSection(), 0, failures);
    if (aligned().isPresent()) {
      List<Slot> expected = aligned().get();
      for (int i = 0; i < expected.size(); i++) {
        EntryOutline declared = declared(expected.get(i));
        EntryOutline found = newOutline.entries().get(i);
        int at = newParts.entry(i).start();
        if (declared.title().indexOf('\n') >= 0) {
          failures.add(new GateFailure(TITLE_OF_SEVERAL_LINES, at));
        } else if (!declared.title().equals(found.title()) && !sameAroundTitle(declared, found)) {
          failures.add(new GateFailure(TITLE_READ_AS_STRUCTURE, at));
        }
        compareLines(declared.body(), found.body(), at, failures);
      }
    }
    return failures;
  }

  private static void compareLines(
      BodyOutline declared, BodyOutline found, int at, List<GateFailure> failures) {
    if (!declared.blocks().equals(found.blocks())) {
      failures.add(new GateFailure(UNDECLARED_BLOCK, at));
    }
    if (!declared.keywords().equals(found.keywords())) {
      failures.add(new GateFailure(UNDECLARED_KEYWORD_LINE, at));
    }
    if (!declared.unbalanced().equals(found.unbalanced())) {
      failures.add(new GateFailure(UNBALANCED_DELIMITER, at));
    }
  }
}
