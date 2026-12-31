package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.history.EntryPairs.Pair;
import orgami.engine.history.EntryPairs.Reason;

class EntryPairsTest {
  private static final String TEXT = "Some words that say what this entry is about.\n";

  private static EntryPairs pairs(String before, String after) {
    return EntryPairs.between(
        Files.file("a.org", "", before).document(), Files.file("a.org", "", after).document());
  }

  /** The pairs without that of the top, then what was removed and added. */
  private static String show(String before, String after) {
    EntryPairs pairs = pairs(before, after);
    assertEquals(new Pair(EntryPairs.TOP, EntryPairs.TOP, Reason.TOP), pairs.pairs().getFirst());
    return pairs.pairs().stream()
            .skip(1)
            .map(pair -> pair.earlier() + "=" + pair.later() + " " + pair.reason())
            .collect(Collectors.joining(", "))
        + " -"
        + pairs.removed()
        + " +"
        + pairs.added();
  }

  private static String withId(String heading, String id) {
    return heading + "\n:PROPERTIES:\n:ID: " + id + "\n:END:\n";
  }

  @Test
  void anIdentifierWinsWhereverTheEntryWent() {
    assertEquals(
        "1=0 PLACE, 0=1 ID -[] +[]",
        show(withId("* a", "1") + "* b\n", "* b\n" + withId("** TODO other", "1")));
    // The title is now that of another entry.
    assertEquals(
        "1=0 ID, 0=1 ID -[] +[]",
        show(withId("* a", "1") + withId("* b", "2"), withId("* a", "2") + withId("* b", "1")));
  }

  @Test
  void differentIdentifiersAreDifferentEntries() {
    assertEquals(" -[0] +[0]", show(withId("* a", "1") + TEXT, withId("* a", "2") + TEXT));
    // One that got its identifier is the same.
    assertEquals("0=0 PLACE -[] +[]", show("* a\n", withId("* a", "2")));
  }

  @Test
  void anIdentifierThatIsThereTwice() {
    assertEquals(
        "0=0 ID, 1=2 ID -[] +[1]",
        show(
            withId("* a", "1") + withId("* b", "1"),
            withId("* a", "1") + "* c\n" + withId("* b", "1")));
  }

  @Test
  void aTitleIsLookedForUnderTheSameParent() {
    assertEquals(
        "0=0 PLACE, 1=1 PLACE, 2=2 PLACE, 3=3 PLACE -[] +[]",
        show("* a\n** x\n* b\n** x\n", "* a\n** x\n1\n* b\n** x\n2\n"));
    // A cookie that counts otherwise is the same title.
    assertEquals("0=0 PLACE -[] +[]", show("* a [0/1]\n", "* a [1/1]\n"));
  }

  @Test
  void ofSeveralWithOneTitleTheTextDecides() {
    assertEquals(
        "0=1 PLACE, 1=2 PLACE -[] +[0]",
        show(
            "* log\nfirst one\n* log\nsecond one\n",
            "* log\nnew\n* log\nfirst one\n* log\nsecond one more\n"));
  }

  @Test
  void theTextTellsAnEntryThatMovedOrHasAnotherTitle() {
    assertEquals(
        "1=0 PLACE, 0=1 TEXT -[] +[]", show("* a\n" + TEXT + "* b\n", "* b\n** a\n" + TEXT));
    assertEquals(
        "1=0 PLACE, 0=1 TEXT -[] +[]",
        show("* a\n" + TEXT + "* b\n", "* b\n** new\n" + TEXT.replace("about", "for")));
    assertEquals("0=0 TEXT -[] +[]", show("* a\n" + TEXT, "* other title\n" + TEXT));
    // Children are found under the parent that was found.
    assertEquals(
        "0=0 TEXT, 1=1 PLACE, 2=2 PLACE -[] +[]",
        show(
            "* a\n" + TEXT + "** x\n** y\n",
            "* new\n" + TEXT.replace("about", "for") + "** x\n** y\n"));
  }

  @Test
  void twoTasksOfOneDayAreNotOne() {
    String date = "SCHEDULED: <2026-01-05 Mon>\n";
    assertEquals(
        "1=0 PLACE -[0] +[1]",
        show("* call the bank\n" + date + "* b\n", "* b\n** water plants\n" + date));
  }

  /** In the same turn, with nothing else that changed. */
  @Test
  void aTitleAloneMayChange() {
    assertEquals(
        "0=0 PLACE, 1=1 PLACE, 2=2 PLACE -[] +[]", show("* a\n* b\n* c\n", "* a\n* x\n* c\n"));
    assertEquals("0=0 PLACE, 2=2 PLACE -[1] +[1]", show("* a\n* TODO b\n* c\n", "* a\n* x\n* c\n"));
  }
}
