package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryChange.Modified;
import orgami.orgcore.edit.OwnSpans;
import orgami.orgcore.edit.Region;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Document;
import orgami.store.EntryRef.Resolution;
import orgami.store.EntryRef.Resolution.Failure;
import orgami.store.EntryRef.Resolution.Found;
import orgami.store.GateTarget.Extent;
import orgami.store.GateTarget.Located;
import orgami.store.GateTarget.Reference.ByContent;
import orgami.store.GateTarget.Reference.ById;

class EntryRefTest {
  private static final String ID = ":PROPERTIES:\n:ID: %s\n:END:\n";

  private static String withId(String headline, String id) {
    return headline + "\n" + ID.formatted(id);
  }

  private static Resolution move(String captured, int entry, String resolved) {
    return EntryRef.capture(Change.parse(captured), entry).resolve(Change.parse(resolved));
  }

  // By identifier.

  @Test
  void identifierFindsTheEntryWhateverElseHasChanged() {
    String before = withId("* a", "x1") + "* b\n";
    assertInstanceOf(ById.class, EntryRef.capture(Change.parse(before), 0).reference());

    String after = "* b\n** other\n" + withId("*** DONE new title", "x1").replace(":ID", ":id");
    assertEquals(new Found(2), move(before, 0, after));
  }

  @Test
  void identifierThatIsGoneIsNotFound() {
    assertEquals(Failure.NOT_FOUND, move(withId("* a", "x1"), 0, "* a\n" + withId("* a", "x2")));
  }

  @Test
  void identifierThatWasDuplicatedSinceIsRefused() {
    String one = withId("* a", "x1");
    assertEquals(Failure.DUPLICATE_ID, move(one, 0, one + withId("* b", "x1")));
  }

  @Test
  void identifierSharedAtCaptureOrEmptyIsNotUsed() {
    String two = withId("* a", "x1") + withId("* b", "x1");
    assertInstanceOf(ByContent.class, EntryRef.capture(Change.parse(two), 1).reference());
    assertEquals(new Found(1), move(two, 1, two));

    String empty = "* a\n:PROPERTIES:\n:ID:\n:END:\n";
    assertInstanceOf(ByContent.class, EntryRef.capture(Change.parse(empty), 0).reference());
  }

  // By path and content.

  @Test
  void pathFindsTheEntryAfterChangesElsewhere() {
    String before = "* a\n** x\nbody\n* b\n** x\nother\n";
    String after =
        "intro\n* new\n* a\nmore text\n** w\n** x\nbody\n*** child\n* b\n** x\nchanged\n";
    assertEquals(new Found(3), move(before, 1, after));
  }

  @Test
  void ordinalTellsSiblingsOfTheSameTitleApart() {
    String before = "* p\n** x\none\n** y\n** TODO x\ntwo\n** x\nthree\n";
    for (int entry : new int[] {1, 3, 4}) {
      assertEquals(new Found(entry), move(before, entry, before));
    }
    assertEquals(
        Failure.CONTENT_CHANGED, move(before, 3, "* p\n** x\n** x\none\n** x\ntwo\n** x\nthree\n"));
  }

  @Test
  void changedContentIsRefused() {
    for (String after : List.of("* a\nBody\n", "* TODO a\nbody\n", "* a :t:\nbody\n")) {
      assertEquals(Failure.CONTENT_CHANGED, move("* a\nbody\n", 0, after));
    }
  }

  @Test
  void changedPathIsNotFound() {
    assertEquals(Failure.NOT_FOUND, move("* a\n** b\n", 1, "* A\n** b\n"));
    assertEquals(Failure.NOT_FOUND, move("* a\n** b\n", 1, "* a\n* b\n"));
    assertEquals(Failure.NOT_FOUND, move("* a\n* a\n", 1, "* a\n"));
  }

  @Test
  void pathOfSeveralEntriesIsRefusedEvenIfTheContentTellsThemApart() {
    assertEquals(
        Failure.AMBIGUOUS_PATH, move("* a\n** b\none\n", 1, "* a\n** b\none\n* a\n** b\ntwo\n"));
  }

  @Test
  void entryThatDoesNotExistCannotBeCaptured() {
    Document document = Change.parse("* a\n");
    assertThrows(IndexOutOfBoundsException.class, () -> EntryRef.capture(document, 1));
  }

  // The form in text.

  @Test
  void textFormIsReadBack() {
    String text = "* 100% a/b\u00a0é 😀\n** \n*** c\td\n" + withId("* i", "id with/slash%0020");
    Document document = Change.parse(text);
    for (int entry = 0; entry < document.allEntries().size(); entry++) {
      EntryRef ref = EntryRef.capture(document, entry);
      String encoded = ref.encode();
      assertTrue(encoded.chars().noneMatch(Character::isWhitespace), encoded);
      assertEquals(Optional.of(ref), EntryRef.parse(encoded));
    }
  }

  @Test
  void anotherTextIsNoReference() {
    String path = EntryRef.capture(Change.parse("* a\n"), 0).encode();
    for (String wrong :
        List.of("", "id:", "a", "id:a b", "id:%zz", path + "/%", path + "\n", "path:x:y:z")) {
      assertEquals(Optional.empty(), EntryRef.parse(wrong), wrong);
    }
  }

  @Test
  void descriptionHoldsNoContent() {
    Document document = Change.parse("* secret\n" + withId("* other", "secret"));
    for (int entry : new int[] {0, 1}) {
      assertFalse(EntryRef.capture(document, entry).toString().contains("secret"));
    }
  }

  // Properties.

  private static String document(Random random) {
    StringBuilder text = new StringBuilder();
    int level = 0;
    for (int i = 1 + random.nextInt(10); i > 0; i--) {
      level = 1 + random.nextInt(level + 1);
      text.append("*".repeat(level));
      text.append(' ').append("abc".charAt(random.nextInt(3))).append('\n');
      if (random.nextInt(4) == 0) {
        text.append(ID.formatted(random.nextInt(6)));
      }
      text.append("body\n".repeat(random.nextInt(3)));
    }
    return text.toString();
  }

  /** Whatever is found, the gate agrees that it is the entry of the reference. */
  @Test
  void gateAcceptsEveryResolution() {
    int found = 0;
    for (int seed = 0; seed < 2_000; seed++) {
      Random random = new Random(seed);
      String text = document(random);
      Document before = Change.parse(text);
      int entry = random.nextInt(before.allEntries().size());
      EntryRef ref = EntryRef.capture(before, entry);
      switch (ref.resolve(before)) {
        case Found(int index) -> {
          assertEquals(entry, index, "seed " + seed);
          int end = OwnSpans.of(before).entry(entry).end();
          new Change(text)
              .edit(TextEdit.insert(end, "added\n"))
              .region(Region.lines(entry, new Span(end, end)))
              .delta(new Modified(entry, DocumentOutline.of(before).entries().get(entry)))
              .target(new Located(entry, ref.reference(), Extent.ENTRY))
              .assertPasses();
          found++;
        }
        case Failure failure -> assertEquals(Failure.AMBIGUOUS_PATH, failure, "seed " + seed);
      }
    }
    assertTrue(found > 1_000, "found: " + found);
  }

  /** The text of other entries, new entries around and new text before them do not matter. */
  @Test
  void changesOutsideTheEntryLoseNothingAndChangesInsideAreSeen() {
    int tried = 0;
    for (int seed = 0; seed < 2_000; seed++) {
      Random random = new Random(seed);
      Document before = Change.parse(document(random));
      OwnSpans parts = OwnSpans.of(before);
      int entry = random.nextInt(parts.entryCount());
      EntryRef ref = EntryRef.capture(before, entry);
      if (!(ref.resolve(before) instanceof Found)) {
        continue;
      }
      tried++;
      List<String> own = new ArrayList<>();
      for (int i = 0; i < parts.entryCount(); i++) {
        own.add(before.source().text(parts.entry(i)));
      }
      int place = 0;
      StringBuilder outside = new StringBuilder("intro\n".repeat(random.nextInt(2)));
      for (int i = 0; i < own.size(); i++) {
        if (random.nextInt(3) == 0) {
          int level = before.allEntries().get(i).level();
          outside.append("*".repeat(level)).append(" new\n");
          // The new entry must not come between the target and what is above it.
          if (i <= entry && level < before.allEntries().get(entry).level()) {
            outside.setLength(outside.length() - level - 5);
          } else if (i <= entry) {
            place++;
          }
        }
        outside.append(own.get(i));
        if (i != entry && random.nextBoolean()) {
          outside.append("more text\n");
        }
      }
      assertEquals(
          new Found(entry + place),
          ref.resolve(Change.parse(outside.toString())),
          "outside, seed " + seed);

      own.set(entry, own.get(entry) + "more text\n");
      Resolution inside = ref.resolve(Change.parse(String.join("", own)));
      assertEquals(
          ref.reference() instanceof ById ? new Found(entry) : Failure.CONTENT_CHANGED,
          inside,
          "inside, seed " + seed);
    }
    assertTrue(tried > 1_000, "tried: " + tried);
  }

  // All at once.

  @Test
  void capturingEveryEntryAtOnceGivesTheSameReferences() {
    String text =
        "intro\n"
            + withId("* a", "x1")
            + "** x\none\n** x\ntwo\n*** deep\n* b\n** x\n"
            + withId("* a", "x2")
            + withId("** x", "x2")
            + "*** x\n* a\n:PROPERTIES:\n:ID:\n:END:\n"
            + "* twice\n:PROPERTIES:\n:ID: x3\n:id: x3\n:END:\n";
    Document document = Change.parse(text);
    List<EntryRef> one = new ArrayList<>();
    for (int i = 0; i < document.allEntries().size(); i++) {
      one.add(EntryRef.capture(document, i));
    }
    assertEquals(11, one.size());
    assertEquals(one, EntryRef.captureAll(document));
  }

  @Test
  void keyOfTheIdentifierMayBeInAnyCase() {
    Document document = Change.parse("* a\n:properties:\n:id: one\n:end:\n");
    EntryRef ref = EntryRef.capture(document, 0);
    assertEquals(new EntryRef(new GateTarget.Reference.ById("one")), ref);
    assertEquals(new EntryRef.Resolution.Found(0), ref.resolve(document));
  }
}
