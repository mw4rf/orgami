package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.history.EntryMerge.Choice;
import orgami.engine.history.EntryMerge.Conflict;
import orgami.engine.history.EntryMerge.ContentRefused;
import orgami.engine.history.EntryMerge.Defect;
import orgami.engine.history.EntryMerge.MissingChoice;
import orgami.engine.history.EntryMerge.Resolution;
import orgami.engine.history.EntryMerge.Resolved;
import orgami.engine.history.EntryMerge.WholeFile;
import orgami.engine.operations.GeneratedChanges;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;

class EntryMergeTest {
  private static final Path NOTE = Path.of("note.org");
  private static final SettingsReader PLAIN = new SettingsReader(Files.preferences(""));

  private static EntryMerge merge(String ancestor, String mine, String theirs) {
    return EntryMerge.of(ancestor, mine, theirs, PLAIN, NOTE);
  }

  /** The text of a merge that asks nothing. */
  private static String clean(String ancestor, String mine, String theirs) {
    EntryMerge merge = merge(ancestor, mine, theirs);
    assertTrue(merge.clean(), merge::toString);
    return text(merge.resolve(Map.of()));
  }

  private static String text(Resolution resolution) {
    return assertInstanceOf(Resolved.class, resolution).text();
  }

  /** The text of a merge that asks one thing. */
  private static String one(EntryMerge merge, Choice choice) {
    assertEquals(1, merge.conflicts().size(), merge::toString);
    return text(merge.resolve(Map.of(0, choice)));
  }

  private static Set<Choice> choices(EntryMerge merge) {
    assertEquals(1, merge.conflicts().size(), merge::toString);
    return merge.conflicts().getFirst().choices();
  }

  private static final Set<Choice> ALL = Set.of(Choice.MINE, Choice.THEIRS, Choice.BOTH);
  private static final Set<Choice> ONE_OF_TWO = Set.of(Choice.MINE, Choice.THEIRS);

  @Test
  void changesOfDifferentEntriesAreBothThere() {
    EntryMerge merge =
        merge(
            "#+TITLE: t\n* a\n1\n** b\n2\n* c\n3\n* d\n",
            "#+TITLE: t\n* a\none\n** b\n2\n* c\n3\n* d\n",
            "#+TITLE: u\n* a\n1\n** TODO b\n2\n* d\n");
    assertEquals("#+TITLE: u\n* a\none\n** TODO b\n2\n* d\n", text(merge.resolve(Map.of())));
    assertEquals(4, merge.mergedByThemselves());
  }

  @Test
  void whatBothAddAtOnePlaceIsMineThenTheirs() {
    assertEquals(
        "* a\n** b\n** m\n** t\n* z\n",
        clean("* a\n** b\n* z\n", "* a\n** b\n** m\n* z\n", "* a\n** b\n** t\n* z\n"));
    assertEquals("* m\n* t\n* a\n", clean("* a\n", "* m\n* a\n", "* t\n* a\n"));
    // After the entries that mine put in the previous sibling, not among them.
    assertEquals(
        "* a\n** m\n* t\n* z\n", clean("* a\n* z\n", "* a\n** m\n* z\n", "* a\n* t\n* z\n"));
  }

  @Test
  void whatTheirsAddedGoesToTheEndWhenItsNeighbourOrParentIsGone() {
    assertEquals(
        "* a\n** c\n** t\n* z\n",
        clean("* a\n** b\n** c\n* z\n", "* a\n** c\n* z\n", "* a\n** b\n** t\n** c\n* z\n"));
    // On the first level it is no child of the last entry.
    EntryMerge merge = merge("* a\n** b\n* z\n", "* z\n", "* a\n** b\n** t\ntext\n*** u\n* z\n");
    assertEquals("* z\n* t\ntext\n** u\n", text(merge.resolve(Map.of())));
  }

  @Test
  void whatBothAddedAlikeIsThereOnce() {
    // As two machines that both begin the entry of a day.
    assertEquals(
        "* old\n* day\n** m\n** t\n",
        clean("* old\n", "* old\n* day\n** m\n", "* old\n* day\n** t\n"));
    assertEquals("* a\n* a\n", clean("", "* a\n", "* a\n* a\n"));
  }

  @Test
  void anEntryThatMineMovedAndTheirsEdited() {
    String ancestor = "* a\n** x\nold\n* b\n";
    String moved = "* a\n* b\n** x\nold\n";
    String edited = "* a\n** x\nnew\n* b\n";
    assertEquals("* a\n* b\n** x\nnew\n", clean(ancestor, moved, edited));
    assertEquals("* a\n* b\n** x\nnew\n", clean(ancestor, edited, moved));
    // Deeper than it was: the stars go with the place.
    assertEquals(
        "* b\n** c\n*** x\nnew\n",
        clean("* x\nold\n* b\n** c\n", "* b\n** c\n*** x\nold\n", "* x\nnew\n* b\n** c\n"));
    assertEquals(
        "* b\n* a\nnew\n* c\n",
        clean("* a\nold\n* b\n* c\n", "* b\n* a\nold\n* c\n", "* a\nnew\n* b\n* c\n"));
  }

  @Test
  void whatIsAddedInAnEntryThatChangedItsLevelGoesWithIt() {
    assertEquals(
        "* p\n** a\n*** b\n*** t\n**** u\n* z\n",
        clean(
            "* p\n* a\n** b\n* z\n",
            "* p\n** a\n*** b\n* z\n",
            "* p\n* a\n** b\n** t\n*** u\n* z\n"));
  }

  @Test
  void anEntryThatOneSideRemovedAndTheOtherEditedIsAChoice() {
    String ancestor = "* a\n* x\nold\n** y\n* b\n";
    String edited = "* a\n* x\nnew\n** y\n* b\n";
    String removed = "* a\n* b\n";
    EntryMerge merge = merge(ancestor, removed, edited);
    assertEquals(ONE_OF_TWO, choices(merge));
    Conflict conflict = merge.conflicts().getFirst();
    assertTrue(conflict.mine().isEmpty() && conflict.ancestor().isPresent());
    assertEquals("* x\nnew\n", SourceText.of(edited).text(conflict.theirs().orElseThrow().text()));
    assertEquals(removed, one(merge, Choice.MINE));
    // With what is in it, which nobody edited.
    assertEquals(edited, one(merge, Choice.THEIRS));
    assertEquals(0, merge.mergedByThemselves());

    EntryMerge reverse = merge(ancestor, edited, removed);
    assertEquals(ONE_OF_TWO, choices(reverse));
    assertEquals(edited, one(reverse, Choice.MINE));
    assertEquals(removed, one(reverse, Choice.THEIRS));
  }

  @Test
  void whatBothChangedInOneWayIsTakenOnce() {
    EntryMerge merge = merge("* TODO a\n* b\n", "* DONE a\n* b\n* m\n", "* DONE a\n* b\nt\n");
    assertEquals("* DONE a\n* b\nt\n* m\n", text(merge.resolve(Map.of())));
    assertEquals(2, merge.mergedByThemselves());
  }

  @Test
  void whatBothChangedDifferentlyIsAChoice() {
    EntryMerge merge =
        merge("* a\n1\n** c\n* b\n1\n", "* a\n2\n** c\n* b\n1\n", "* a\n3\n** c\n* b\n4\n");
    assertEquals(ALL, choices(merge));
    assertEquals("* a\n2\n** c\n* b\n4\n", one(merge, Choice.MINE));
    assertEquals("* a\n3\n** c\n* b\n4\n", one(merge, Choice.THEIRS));
    // Theirs comes after what is in mine, which stays there.
    assertEquals("* a\n2\n** c\n* a\n3\n* b\n4\n", one(merge, Choice.BOTH));
    assertEquals(1, merge.mergedByThemselves());
    assertEquals(new MissingChoice(List.of(0)), merge.resolve(Map.of()));
  }

  @Test
  void eachChoiceIsForItsOwnEntry() {
    EntryMerge merge =
        merge("* a\n1\n* b\n1\n* c\n1\n", "* b\n2\n* a\n2\n* c\n2\n", "* a\n3\n* b\n3\n");
    assertEquals(3, merge.conflicts().size());
    // In the order of mine.
    assertEquals(
        List.of(0, 1, 2),
        merge.conflicts().stream().map(one -> one.mine().orElseThrow().entry()).toList());
    assertEquals(
        "* b\n3\n* a\n2\n",
        text(merge.resolve(Map.of(0, Choice.THEIRS, 1, Choice.MINE, 2, Choice.THEIRS))));
    assertEquals(
        "* b\n2\n* a\n3\n* c\n2\n",
        text(merge.resolve(Map.of(2, Choice.MINE, 1, Choice.THEIRS, 0, Choice.MINE))));
    assertEquals(new MissingChoice(List.of(0, 2)), merge.resolve(Map.of(1, Choice.MINE)));
  }

  @Test
  void anIdentifierIsNeverThereTwice() {
    String entry = "* a\n:PROPERTIES:\n:id: 1\n:END:\n";
    EntryMerge merge = merge(entry + "x\n", entry + "m\n", entry + "t\n");
    assertEquals(ONE_OF_TWO, choices(merge));
    assertEquals(entry + "t\n", one(merge, Choice.THEIRS));
    assertThrows(IllegalArgumentException.class, () -> merge.resolve(Map.of(0, Choice.BOTH)));
    assertThrows(IllegalArgumentException.class, () -> merge.resolve(Map.of(1, Choice.MINE)));

    // Both added it: one entry, in one place.
    EntryMerge added = merge("* z\n", "* z\n" + entry + "m\n", entry + "t\n* z\n");
    assertEquals(ONE_OF_TWO, choices(added));
    assertTrue(added.conflicts().getFirst().ancestor().isEmpty());
    assertEquals("* z\n" + entry + "t\n", one(added, Choice.THEIRS));
  }

  @Test
  void anIdentifierGivenToTwoEntriesIsRefused() {
    String drawer = ":PROPERTIES:\n:ID: 1\n:END:\n";
    // Neither text has it twice, and no choice would help.
    EntryMerge merge = merge("* a\n* b\n", "* a\n" + drawer + "* b\n", "* a\n* b\n" + drawer);
    assertTrue(merge.wholeFileOnly() && !merge.clean());
    assertEquals(Optional.of(Defect.SAME_IDENTIFIER), merge.defect());
    assertEquals(new WholeFile(Choice.THEIRS), merge.resolve(Map.of(0, Choice.THEIRS)));
  }

  @Test
  void theTextBeforeTheFirstHeadlineIsAnEntryWithoutBoth() {
    EntryMerge merge = merge("#+A: 1\n* a\n", "#+A: 2\n* a\n", "#+A: 3\n* a\n* b\n");
    assertEquals(ONE_OF_TWO, choices(merge));
    assertEquals(EntryPairs.TOP, merge.conflicts().getFirst().mine().orElseThrow().entry());
    assertEquals("#+A: 2\n* a\n* b\n", one(merge, Choice.MINE));
    assertEquals("#+A: 3\n* a\n* b\n", one(merge, Choice.THEIRS));
  }

  @Test
  void anEntryThatBothMovedElsewhereIsAChoiceOfPlace() {
    EntryMerge merge =
        merge("* a\n** x\n1\n* b\n* c\n", "* a\n* b\n** x\n1\n* c\n", "* a\n* b\n* c\n** x\n2\n");
    assertEquals(ONE_OF_TWO, choices(merge));
    assertTrue(merge.conflicts().getFirst().place() && !merge.conflicts().getFirst().text());
    assertEquals("* a\n* b\n** x\n2\n* c\n", one(merge, Choice.MINE));
    assertEquals("* a\n* b\n* c\n** x\n2\n", one(merge, Choice.THEIRS));
  }

  @Test
  void entriesThatWouldBeInEachOtherAreRefused() {
    EntryMerge merge = merge("* a\n1\n* b\n2\n", "* b\n2\n** a\n1\n", "* a\n1\n** b\n2\n");
    assertEquals(Optional.of(Defect.STRUCTURE), merge.defect());
    assertTrue(merge.wholeFileOnly());
  }

  @Test
  void noLineIsJoinedWithTheNext() {
    // The last line of each text has no end.
    assertEquals("* a\n* m\n* t\n", clean("* a", "* a\n* m", "* a\n* t"));
    assertEquals("* a\r\n* m\r\n* t\r\n", clean("* a", "* a\r\n* m", "* a\r\n* t"));
    assertEquals("x\n* m\n* t\n", clean("x", "x\n* m\n", "x\n* t"));
    assertEquals("* b\nn\n* a\n", clean("* a\n* b", "* b\n* a", "* a\n* b\nn"));
    // There is no end of line in any of the three.
    assertEquals("* a b\n* c d\n", clean("", "* a b", "* c d"));
    // A byte order mark is no line.
    assertEquals(
        "\uFEFF* a\n* m\n* t\n", clean("\uFEFF* a\n", "\uFEFF* a\n* m\n", "\uFEFF* a\n* t\n"));
  }

  @Test
  void blankLinesAloneAreNoQuestion() {
    // Theirs put a blank line before the entry that it added; mine edited the entry above.
    assertEquals("* a\n2\n\n* t\n", clean("* a\n1\n", "* a\n2\n", "* a\n1\n\n* t\n"));
    assertEquals("* a\n\n\n* b\n", clean("* a\n* b\n", "* a\n\n\n* b\n", "* a\n\n* b\n"));
  }

  @Test
  void linesDoNotEndInTwoWays() {
    EntryMerge merge = merge("* a\n1\n* b\n2\n", "* a\n3\n* b\n2\n", "* a\r\n1\r\n* b\r\n2\r\n");
    Map<Integer, Choice> mine =
        merge.conflicts().stream().collect(Collectors.toMap(Conflict::id, _ -> Choice.MINE));
    assertEquals(new ContentRefused(Defect.LINE_ENDINGS), merge.resolve(mine));
    Map<Integer, Choice> theirs =
        merge.conflicts().stream().collect(Collectors.toMap(Conflict::id, _ -> Choice.THEIRS));
    assertEquals("* a\r\n1\r\n* b\r\n2\r\n", text(merge.resolve(theirs)));
  }

  @Test
  void aWholeFileIsOneSideOrTheOther() {
    EntryMerge whole = EntryMerge.whole();
    assertTrue(whole.wholeFileOnly() && !whole.clean() && whole.defect().isEmpty());
    assertEquals(ONE_OF_TWO, choices(whole));
    assertEquals(new MissingChoice(List.of(0)), whole.resolve(Map.of()));
    assertEquals(new WholeFile(Choice.MINE), whole.resolve(Map.of(0, Choice.MINE)));
  }

  @Test
  void nothingOfTheTextIsPrinted() {
    EntryMerge merge = merge("* secret\n1\n", "* secret\n2\n", "* secret\n3\n");
    assertFalse(
        (merge + "" + merge.conflicts() + merge.resolve(Map.of(0, Choice.MINE)))
            .contains("secret"));
  }

  @Test
  void manyChangesTakeNoTime() {
    StringBuilder ancestor = new StringBuilder();
    StringBuilder mine = new StringBuilder();
    StringBuilder theirs = new StringBuilder();
    for (int i = 0; i < 4_000; i++) {
      String entry = "* Entry " + i + "\nThe words of the entry " + i + " of this file.\n";
      ancestor.append(entry);
      mine.append(i % 20 == 0 ? entry + "More.\n" : entry);
      theirs.append(i % 20 == 1 ? entry + "More.\n" : entry);
      if (i % 2 == 0) {
        mine.append("* Mine ").append(i).append("\n");
        theirs.append("* Theirs ").append(i).append("\n");
      }
    }
    assertTimeout(
        Duration.ofSeconds(10),
        () -> {
          EntryMerge merge = merge(ancestor.toString(), mine.toString(), theirs.toString());
          assertEquals(4_400, merge.mergedByThemselves());
          assertInstanceOf(Resolved.class, merge.resolve(Map.of()));
        });
  }

  // Generated files.

  private record Three(
      Preferences preferences, String place, String ancestor, String mine, String theirs) {
    EntryMerge merge() {
      return EntryMerge.of(ancestor, mine, theirs, settings(), NOTE);
    }

    SettingsReader settings() {
      return new SettingsReader(preferences);
    }

    Document read(String text) {
      return settings().read(NOTE, SourceText.of(text)).document();
    }
  }

  /** Two changes of one text by operations, or by damage. */
  private static List<Three> generated(int seeds) {
    List<Three> all = new ArrayList<>();
    for (int seed = 0; seed < seeds; seed++) {
      Random random = new Random(seed);
      List<GeneratedChanges.Change> changes = GeneratedChanges.of(seed);
      for (GeneratedChanges.Change mine : changes) {
        GeneratedChanges.Change theirs = changes.get(random.nextInt(changes.size()));
        all.add(
            new Three(
                mine.preferences(),
                "seed " + seed + ", " + mine.operation() + ", " + theirs.operation(),
                mine.before(),
                mine.after(),
                theirs.after()));
      }
    }
    return all;
  }

  @Test
  void withOneSideTheResultIsThatSide() {
    for (Three one : generated(150)) {
      String a = one.ancestor();
      String m = one.mine();
      for (List<String> texts : List.of(List.of(a, m, a), List.of(a, a, m), List.of(a, m, m))) {
        EntryMerge merge =
            EntryMerge.of(texts.get(0), texts.get(1), texts.get(2), one.settings(), NOTE);
        assertTrue(merge.clean(), one.place());
        assertEquals(m, text(merge.resolve(Map.of())), one.place());
        // Entry by entry it is the same: the short way hides nothing.
        MergeAssembly entryByEntry =
            EntryMerge.assembly(texts.get(0), texts.get(1), texts.get(2), one.settings(), NOTE);
        assertEquals(List.of(), entryByEntry.tree().conflicts(), one.place());
        if (entryByEntry.assemble(Map.of()) instanceof Resolved(String result)) {
          assertTrue(MergeText.isComplete(result) && MergeText.alike(result, m), one.place());
        } else {
          // Only for a line that the missing end would change.
          assertTrue(!MergeText.isComplete(m), one.place());
        }
      }
    }
  }

  @Test
  void everythingComesFromTheThreeTextsAndNothingIsLost() {
    int cleanOnes = 0;
    int asked = 0;
    int refused = 0;
    List<Three> all = generated(300);
    for (Three one : all) {
      EntryMerge merge = one.merge();
      Random random = new Random(one.place().hashCode());
      if (merge.wholeFileOnly()) {
        refused++;
        continue;
      }
      cleanOnes += merge.clean() ? 1 : 0;
      asked += merge.clean() ? 0 : 1;
      Map<Integer, Choice> choices = new LinkedHashMap<>();
      for (Conflict conflict : merge.conflicts()) {
        List<Choice> offered = conflict.choices().stream().sorted().toList();
        choices.put(conflict.id(), offered.get(random.nextInt(offered.size())));
      }
      Resolution resolution = merge.resolve(choices);
      Map<Integer, Choice> backwards = new LinkedHashMap<>();
      choices.keySet().stream()
          .sorted((x, y) -> y - x)
          .forEach(id -> backwards.put(id, choices.get(id)));
      assertEquals(resolution, one.merge().resolve(backwards), one.place());
      if (resolution instanceof Resolved(String result)) {
        check(one, merge, choices, result);
      } else {
        refused++;
      }
    }
    String counts = all.size() + ": " + cleanOnes + " clean, " + asked + " asked, " + refused;
    assertTrue(cleanOnes > 1_000 && asked > 1_000 && refused * 20 < all.size(), counts);
  }

  private static void check(
      Three one, EntryMerge merge, Map<Integer, Choice> choices, String result) {
    Document ancestor = one.read(one.ancestor());
    Document mine = one.read(one.mine());
    Document theirs = one.read(one.theirs());
    Document merged = one.read(result);
    Map<String, Integer> left = bodies(merged);
    Set<String> known = new HashSet<>();
    List.of(ancestor, mine, theirs).forEach(document -> known.addAll(bodies(document).keySet()));
    assertTrue(known.containsAll(left.keySet()), one.place());

    Map<String, Integer> ids = MergeTree.countIdentifiers(merged);
    ids.forEach((id, count) ->
        assertTrue(
            count < 2
                || List.of(ancestor, mine, theirs).stream()
                    .anyMatch(text -> MergeTree.countIdentifiers(text).getOrDefault(id, 0) > 1),
            one.place()));
    boolean mixed =
        List.of(mine, theirs).stream()
            .anyMatch(text -> text.source().lineEndings().style() == LineEndings.Style.MIXED);
    assertTrue(
        mixed || merged.source().lineEndings().style() != LineEndings.Style.MIXED, one.place());

    // What a side added or edited is there as that side has it, unless the other was chosen.
    Set<Integer> chosenAway = new HashSet<>();
    Set<Integer> chosenAwayOfTheirs = new HashSet<>();
    for (Conflict conflict : merge.conflicts()) {
      Choice choice = choices.get(conflict.id());
      if (choice == Choice.THEIRS) {
        conflict.mine().ifPresent(version -> chosenAway.add(version.entry()));
      } else if (choice == Choice.MINE) {
        conflict.theirs().ifPresent(version -> chosenAwayOfTheirs.add(version.entry()));
      }
    }
    assertKept(one, ancestor, mine, chosenAway, left);
    assertKept(one, ancestor, theirs, chosenAwayOfTheirs, left);
  }

  private static void assertKept(
      Three one,
      Document ancestor,
      Document side,
      Set<Integer> chosenAway,
      Map<String, Integer> left) {
    EntryPairs pairs = EntryPairs.between(ancestor, side);
    for (int entry = EntryPairs.TOP; entry < pairs.laterSide().count(); entry++) {
      String body = body(pairs.laterSide(), entry);
      boolean changed =
          pairs.earlierOf(entry).isEmpty()
              || !body(pairs.earlierSide(), pairs.earlierOf(entry).getAsInt()).equals(body);
      if (changed && !chosenAway.contains(entry)) {
        assertTrue(left.containsKey(body), one.place() + ", entry " + entry);
      }
    }
  }

  /** The texts of the entries without their stars, nor the end of the last line. */
  private static Map<String, Integer> bodies(Document document) {
    Side side = new Side(document);
    Map<String, Integer> bodies = new HashMap<>();
    IntStream.range(EntryPairs.TOP, side.count())
        .forEach(entry -> bodies.merge(body(side, entry), 1, Integer::sum));
    return bodies;
  }

  private static String body(Side side, int entry) {
    return MergeText.of(side, entry).bodyWithoutEnd();
  }

  /** Each entry in turn is edited by one side or the other, and some moved by the other. */
  @Test
  void editsOfDifferentEntriesAreAllThere() {
    for (int seed = 0; seed < 300; seed++) {
      Random random = new Random(seed);
      List<String> ancestor = new ArrayList<>();
      List<String> mine = new ArrayList<>();
      List<String> theirs = new ArrayList<>();
      List<String> expected = new ArrayList<>();
      int level = 0;
      int count = 1 + random.nextInt(30);
      for (int i = 0; i < count; i++) {
        level = 1 + random.nextInt(Math.min(level + 1, 5));
        String title = "*".repeat(level) + " title " + i + "\n";
        String text = title + "text of " + i + "\n";
        boolean ofMine = random.nextBoolean();
        String edited = random.nextBoolean() ? text : title + "words " + seed + " of " + i + "\n";
        ancestor.add(text);
        mine.add(ofMine ? edited : text);
        theirs.add(ofMine ? text : edited);
        expected.add(edited);
      }
      EntryMerge merge =
          merge(String.join("", ancestor), String.join("", mine), String.join("", theirs));
      assertTrue(merge.clean(), "seed " + seed);
      assertEquals(String.join("", expected), text(merge.resolve(Map.of())), "seed " + seed);
    }
  }
}
