package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.store.EntryRef;
import orgami.store.EntryRef.Resolution;
import orgami.store.GateTarget.Reference.ByContent;
import orgami.store.GateTarget.Reference.ById;

class EntryMatchesTest {
  private static final String ID = ":PROPERTIES:\n:ID: %s\n:END:\n";

  private static Document parse(String text) {
    return OrgParser.parse(SourceText.of(text), SyntaxSettings.DEFAULTS);
  }

  private static void assertPlaces(String before, String after, int... places) {
    assertArrayEquals(places, EntryMatches.places(parse(before), parse(after)));
  }

  @Test
  void entriesAreFoundAfterAChangeElsewhere() {
    assertPlaces("* a\n** x\n* b\n** x\n", "* new\n* a\n** x\n* b\n** y\n** x\n", 1, 2, 3, 5);
    assertPlaces("* a\n* b\n* c\n", "* c\n* a\n", 1, -1, 0);
  }

  @Test
  void anIdentifierIsFollowedWhateverElseChanged() {
    String id = ID.formatted("i1");
    assertPlaces("* a\n" + id + "* b\n", "* b\n* p\n** DONE renamed\n" + id, 2, 0);
  }

  @Test
  void anEntryWhoseOwnTextChangedIsFoundByItsPlace() {
    assertPlaces("* a\none\n* b\n", "* DONE a :t:\ntwo\n* b\n", 0, 1);
    assertPlaces("* a\n* b\n* c\n", "* a\n* other name\n* c\n", 0, 1, 2);
    assertPlaces("* x\n1\n* x\n2\n", "* x\n1\n* x\n3\n", 0, 1);
  }

  /** It has another path then, and so may the entries after it. */
  @Test
  void anEntryThatWasPromotedOrDemotedIsFound() {
    assertPlaces("* a\n* b\n** c\n* d\n", "* a\n** b\n*** c\n* d\n", 0, 1, 2, 3);
    assertPlaces("* a\n** b\n** c\n", "* a\n* b\n** c\n", 0, 1, 2);
    assertPlaces("* a\n* b\n", "* a\n** other\n", 0, -1);
  }

  @Test
  void whatIsNotCertainIsNotFound() {
    assertPlaces("* x\n1\n* x\n2\n", "* x\n3\n", -1, -1);
    assertPlaces("* a\n* b\n", "* a\n", 0, -1);
  }

  /** What the store would write to is what the list keeps selected. */
  @Test
  void itAgreesWithTheReferencesOfTheStore() {
    Random random = new Random(7);
    int found = 0;
    for (int round = 0; round < 300; round++) {
      List<String> entries = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        entries.add(entry(random, round + "-" + i));
      }
      Document before = parse(String.join("", entries));
      switch (random.nextInt(3)) {
        case 0 -> entries.remove(random.nextInt(8));
        case 1 -> entries.add(random.nextInt(8), entry(random, round + "-n"));
        default -> entries.set(random.nextInt(8), entry(random, round + "-m"));
      }
      Document after = parse(String.join("", entries));

      int[] places = EntryMatches.places(before, after);

      for (int i = 0; i < places.length; i++) {
        if (EntryRef.capture(before, i).resolve(after) instanceof Resolution.Found(int index)) {
          // Children of namesakes may share a reference: one place is for one of them. And an
          // entry that has got an identifier is not looked for by its text.
          EntryRef reference = EntryRef.capture(before, i);
          boolean shared = EntryRef.captureAll(before).indexOf(reference) != i;
          boolean identified =
              reference.reference() instanceof ByContent
                  && EntryRef.capture(after, index).reference() instanceof ById;
          if (identified || shared) {
            assertTrue(places[i] < 0 || places[i] == index, "round " + round);
          } else {
            assertEquals(index, places[i], "round " + round);
            found++;
          }
        }
      }
      assertEquals(
          Arrays.stream(places).filter(place -> place >= 0).count(),
          Arrays.stream(places).filter(place -> place >= 0).distinct().count());
    }
    assertTrue(found > 1000, "" + found);
  }

  private static String entry(Random random, String id) {
    return "*".repeat(1 + random.nextInt(2))
        + " "
        + (char) ('a' + random.nextInt(3))
        + "\n"
        + (random.nextInt(3) == 0 ? ID.formatted(id) : "")
        + (random.nextBoolean() ? "text " + random.nextInt(3) + "\n" : "");
  }
}
