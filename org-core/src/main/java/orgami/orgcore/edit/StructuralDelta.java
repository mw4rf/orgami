package orgami.orgcore.edit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.orgcore.edit.EntryChange.Added;
import orgami.orgcore.edit.EntryChange.Modified;
import orgami.orgcore.edit.EntryChange.Removed;

/**
 * What a change does to the structure of a document (SAFETY S5). It is complete: a part that is not
 * named keeps its text, character for character, except for the final newline of the file.
 *
 * @param zerothSection the structure of the text before the first headline, if that text changes
 * @param entries in the order of the old text; entries added at a place come before what happens to
 *     the entry that is there
 * @param finalNewline what happens to the end of the file, whoever has the last line
 */
public record StructuralDelta(
    Optional<BodyOutline> zerothSection, List<EntryChange> entries, FinalNewline finalNewline) {
  /**
   * @throws IllegalArgumentException if the changes are out of order or name an entry twice
   */
  public StructuralDelta {
    entries = List.copyOf(entries);
    Objects.requireNonNull(zerothSection);
    Objects.requireNonNull(finalNewline);
    int next = 0;
    for (EntryChange change : entries) {
      int at = place(change);
      if (at < next) {
        throw new IllegalArgumentException("out of order at entry " + at);
      }
      next = change instanceof Added ? at : at + 1;
    }
  }

  /** Returns a delta that changes entries and leaves the rest. */
  public static StructuralDelta of(FinalNewline finalNewline, EntryChange... changes) {
    return new StructuralDelta(Optional.empty(), List.of(changes), finalNewline);
  }

  /**
   * An entry of the new text.
   *
   * @param origin the entry of the old text that it is; empty if it is added
   * @param outline its structure if it is added or modified; empty if its text does not change
   */
  public record Slot(OptionalInt origin, Optional<EntryOutline> outline) {}

  private static int place(EntryChange change) {
    return switch (change) {
      case Modified(int entry, EntryOutline _) -> entry;
      case Removed(int entry) -> entry;
      case Added(int position, EntryOutline _) -> position;
    };
  }

  /** Returns whether every change names an entry that a text with that many entries has. */
  public boolean fits(int entryCount) {
    if (entries.isEmpty()) {
      return true;
    }
    EntryChange last = entries.getLast();
    return place(last) < entryCount + (last instanceof Added ? 1 : 0);
  }

  /**
   * Returns every entry that the new text must have, in text order.
   *
   * @throws IllegalArgumentException if this delta does not {@link #fits fit}
   */
  public List<Slot> slots(int entryCount) {
    if (!fits(entryCount)) {
      throw new IllegalArgumentException("a change beyond the " + entryCount + " entries");
    }
    List<Slot> slots = new ArrayList<>();
    int next = 0;
    for (EntryChange change : entries) {
      next = keep(slots, next, place(change));
      switch (change) {
        case Added(int _, EntryOutline outline) ->
            slots.add(new Slot(OptionalInt.empty(), Optional.of(outline)));
        case Modified(int entry, EntryOutline outline) -> {
          slots.add(new Slot(OptionalInt.of(entry), Optional.of(outline)));
          next++;
        }
        case Removed _ -> next++;
      }
    }
    keep(slots, next, entryCount);
    return List.copyOf(slots);
  }

  private static int keep(List<Slot> slots, int from, int to) {
    for (int entry = from; entry < to; entry++) {
      slots.add(new Slot(OptionalInt.of(entry), Optional.empty()));
    }
    return to;
  }

  /** Inverse of {@link #slots}. The origins must increase. */
  private static List<EntryChange> changes(List<Slot> slots, int entryCount) {
    List<EntryChange> changes = new ArrayList<>();
    List<EntryChange> added = new ArrayList<>();
    int next = 0;
    for (Slot slot : slots) {
      if (slot.origin().isEmpty()) {
        added.add(new Added(next, slot.outline().orElseThrow()));
        continue;
      }
      int origin = slot.origin().getAsInt();
      changes.addAll(added);
      added.clear();
      for (; next < origin; next++) {
        changes.add(new Removed(next));
      }
      slot.outline().ifPresent(outline -> changes.add(new Modified(origin, outline)));
      next++;
    }
    changes.addAll(added);
    for (; next < entryCount; next++) {
      changes.add(new Removed(next));
    }
    return changes;
  }

  /** Returns the delta that leads back to a document. */
  StructuralDelta inverse(DocumentOutline before) {
    int count = before.entries().size();
    List<Slot> after = slots(count);
    List<Slot> back = new ArrayList<>();
    int[] placeAfter = new int[count];
    Arrays.fill(placeAfter, -1);
    for (int i = 0; i < after.size(); i++) {
      OptionalInt origin = after.get(i).origin();
      if (origin.isPresent()) {
        placeAfter[origin.getAsInt()] = i;
      }
    }
    for (int entry = 0; entry < count; entry++) {
      int place = placeAfter[entry];
      boolean kept = place >= 0 && after.get(place).outline().isEmpty();
      back.add(
          new Slot(
              place < 0 ? OptionalInt.empty() : OptionalInt.of(place),
              kept ? Optional.empty() : Optional.of(before.entries().get(entry))));
    }
    return new StructuralDelta(
        zerothSection.map(_ -> before.zerothSection()),
        changes(back, after.size()),
        finalNewline.inverse());
  }

  /** Returns the delta of this change followed by another one. */
  StructuralDelta then(StructuralDelta second, int entryCount) {
    List<Slot> middle = slots(entryCount);
    List<Slot> last = new ArrayList<>();
    for (Slot slot : second.slots(middle.size())) {
      if (slot.origin().isEmpty()) {
        last.add(slot);
      } else {
        Slot first = middle.get(slot.origin().getAsInt());
        last.add(new Slot(first.origin(), slot.outline().or(first::outline)));
      }
    }
    return new StructuralDelta(
        second.zerothSection.or(() -> zerothSection),
        changes(last, entryCount),
        finalNewline.then(second.finalNewline));
  }
}
