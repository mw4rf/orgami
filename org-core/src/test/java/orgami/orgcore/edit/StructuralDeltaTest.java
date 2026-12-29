package orgami.orgcore.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.EntryChange.Added;
import orgami.orgcore.edit.EntryChange.Modified;
import orgami.orgcore.edit.EntryChange.Removed;
import orgami.orgcore.edit.StructuralDelta.Slot;

class StructuralDeltaTest {
  @Test
  void listsTheEntriesOfTheNewText() {
    StructuralDelta delta =
        delta(new Added(0, entry("n")), new Modified(1, entry("m")), new Removed(2));

    assertEquals(
        List.of(
            new Slot(OptionalInt.empty(), Optional.of(entry("n"))),
            new Slot(OptionalInt.of(0), Optional.empty()),
            new Slot(OptionalInt.of(1), Optional.of(entry("m"))),
            new Slot(OptionalInt.of(3), Optional.empty())),
        delta.slots(4));
  }

  @Test
  void knowsHowManyEntriesItNeeds() {
    assertTrue(delta().fits(0));
    assertTrue(delta(new Added(2, entry("n"))).fits(2));
    assertFalse(delta(new Added(3, entry("n"))).fits(2));
    assertTrue(delta(new Removed(1)).fits(2));
    assertFalse(delta(new Removed(2)).fits(2));
    assertThrows(IllegalArgumentException.class, () -> delta(new Removed(2)).slots(2));
  }

  @Test
  void refusesChangesOutOfOrder() {
    assertThrows(IllegalArgumentException.class, () -> delta(new Removed(1), new Removed(1)));
    assertThrows(
        IllegalArgumentException.class, () -> delta(new Removed(1), new Added(1, entry("n"))));
    assertThrows(IllegalArgumentException.class, () -> new Removed(-1));
  }

  /** The model is a list of titles: what the deltas say must be what happens to the list. */
  @Test
  void inverseAndCompositionFollowTheModel() {
    for (int seed = 0; seed < 5_000; seed++) {
      Random random = new Random(seed);
      List<EntryOutline> before = new ArrayList<>();
      for (int i = random.nextInt(6); i > 0; i--) {
        before.add(entry("e" + i));
      }
      StructuralDelta first = random(random, before.size(), "f");
      List<EntryOutline> middle = apply(first, before);
      StructuralDelta second = random(random, middle.size(), "s");
      List<EntryOutline> last = apply(second, middle);

      StructuralDelta both = first.then(second, before.size());
      assertEquals(last, apply(both, before), "seed " + seed);
      StructuralDelta back = first.inverse(new DocumentOutline(entry("").body(), before));
      assertEquals(before, apply(back, middle), "seed " + seed);
    }
  }

  @Test
  void finalNewlineFollowsTheTexts() {
    assertEquals(FinalNewline.KEPT, FinalNewline.between("", "a\n"));
    assertEquals(FinalNewline.KEPT, FinalNewline.between("\uFEFFa\n", "\uFEFF"));
    assertEquals(FinalNewline.ADDED, FinalNewline.between("a", "a\n"));
    assertEquals(FinalNewline.REMOVED, FinalNewline.between("a\n", "a"));
    assertEquals(FinalNewline.ABSENT, FinalNewline.between("a", "b"));
    assertEquals(FinalNewline.KEPT, FinalNewline.REMOVED.then(FinalNewline.ADDED));
    assertEquals(FinalNewline.REMOVED, FinalNewline.ADDED.inverse());
  }

  private static List<EntryOutline> apply(StructuralDelta delta, List<EntryOutline> before) {
    return delta.slots(before.size()).stream()
        .map(slot -> slot.outline().orElseGet(() -> before.get(slot.origin().getAsInt())))
        .toList();
  }

  private static StructuralDelta random(Random random, int count, String name) {
    List<EntryChange> changes = new ArrayList<>();
    for (int i = 0; i <= count; i++) {
      if (random.nextInt(4) == 0) {
        changes.add(new Added(i, entry(name + "+" + i)));
      }
      if (i < count && random.nextInt(3) == 0) {
        changes.add(random.nextBoolean() ? new Removed(i) : new Modified(i, entry(name + i)));
      }
    }
    return delta(changes.toArray(EntryChange[]::new));
  }

  private static StructuralDelta delta(EntryChange... changes) {
    return new StructuralDelta(Optional.empty(), Arrays.asList(changes), FinalNewline.KEPT);
  }

  private static EntryOutline entry(String title) {
    return new EntryOutline(
        1,
        Optional.empty(),
        Optional.empty(),
        false,
        title,
        List.of(),
        List.of(),
        new BodyOutline(List.of(), List.of(), List.of(), List.of(), List.of()));
  }
}
