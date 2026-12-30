package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.store.EntryRef;

/** Several entries in one change give the bytes that each of them gives alone, in turn. */
class InTurnTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final Path HOME = Path.of("/home/someone").toAbsolutePath();

  /** What is done with each entry. */
  private enum Kind {
    DELETE(true, (file, entry) -> new DeleteSubtree()),
    REFILE_REMOVE(true, (file, entry) -> new RefileRemove(MovedSubtree.of(file, entry))),
    ARCHIVE_REMOVE(
        true,
        (file, entry) ->
            new RemoveArchived(
                file.document().source().text(SubtreeRemoval.span(file.document(), entry)))),
    TAG(false, (file, entry) -> new ToggleArchiveTag()),
    ARCHIVE(false, (file, entry) -> new ArchiveInFile(HOME, ArchiveRules.DEFAULTS)),
    REFILE(false, null);

    private final boolean fromTheEnd;
    private final BiFunction<OrgFile, Integer, Operation> maker;

    Kind(boolean fromTheEnd, BiFunction<OrgFile, Integer, Operation> maker) {
      this.fromTheEnd = fromTheEnd;
      this.maker = maker;
    }
  }

  private static OrgFile file(String text) {
    return Harness.file(Preferences.DEFAULTS, text);
  }

  private static String written(Operation operation, OrgFile file, int entry) {
    return switch (Harness.run(operation, file, entry, Preferences.DEFAULTS, NOW)) {
      case Harness.Result.Written written -> written.after().text();
      case Harness.Result.Unwritten(Outcome outcome) -> {
        assertInstanceOf(Outcome.NoChange.class, outcome);
        yield file.document().text();
      }
      case Harness.Result.Stopped stopped -> throw new AssertionError(stopped.failures());
    };
  }

  private static EntryRef ref(OrgFile file, int entry) {
    return EntryRef.capture(file.document(), entry);
  }

  private static Refile under(OrgFile file, int heading) {
    return new Refile(
        Optional.of(ref(file, heading)), RefilePlace.LAST, LogMode.NONE, new NoteInput.Unasked());
  }

  private static String title(OrgFile file, int entry) {
    return FileOutline.of(file).entries().get(entry).title();
  }

  private static int place(OrgFile file, String title) {
    for (int i = 0; i < file.document().allEntries().size(); i++) {
      if (title(file, i).equals(title)) {
        return i;
      }
    }
    throw new AssertionError("gone");
  }

  /** Every title is there once. Some have a cookie, which changes when a child goes away. */
  private static String text(Random random) {
    StringBuilder text = new StringBuilder(random.nextBoolean() ? "Before.\n" : "");
    text.append("#+ARCHIVE: ::* Finished\n");
    int level = 0;
    int finished = random.nextInt(12);
    for (int i = 0; i < 12; i++) {
      level = 1 + random.nextInt(level + 1);
      if (i == finished && random.nextInt(4) > 0) {
        text.append("* Finished\n");
        level = 1;
        continue;
      }
      String keyword = random.nextInt(3) == 0 ? "TODO " : random.nextInt(3) == 0 ? "DONE " : "";
      text.append("*".repeat(level)).append(' ').append(keyword);
      text.append("n").append(100 + i);
      text.append(random.nextInt(4) == 0 ? " [/]" : "").append("\n".repeat(1 + random.nextInt(2)));
      if (random.nextBoolean()) {
        text.append("Text.\n");
      }
    }
    if (random.nextInt(5) == 0) {
      text.setLength(text.length() - 1);
    }
    return text.toString();
  }

  /** Entries that do not contain each other, from the start. */
  private static List<Integer> choice(OrgFile file, Random random) {
    List<Entry> all = file.document().allEntries();
    List<Integer> chosen = new ArrayList<>();
    for (int i = 0; i < all.size(); ) {
      if (random.nextInt(3) == 0 && !title(file, i).equals("Finished")) {
        chosen.add(i);
        i = OutlinePaths.subtreeEnd(all, i);
      } else {
        i++;
      }
    }
    return chosen;
  }

  private static boolean isWithin(OrgFile file, int entry, List<Integer> containers) {
    return containers.stream()
        .anyMatch(one ->
            one <= entry && entry < OutlinePaths.subtreeEnd(file.document().allEntries(), one));
  }

  @ParameterizedTest
  @EnumSource
  void aChangeOfSeveralIsTheChangesOneAfterTheOther(Kind kind) {
    int compared = 0;
    int twins = 0;
    for (int seed = 0; seed < 600; seed++) {
      Random random = new Random(seed);
      String text = text(random);
      OrgFile file = file(text);
      List<Integer> chosen = choice(file, random);
      int heading = random.nextInt(file.document().allEntries().size());
      if (chosen.size() < 2
          || kind == Kind.REFILE && isWithin(file, heading, chosen)
          || kind == Kind.ARCHIVE && contains(file, chosen, "Finished")) {
        continue;
      }
      if (kind.fromTheEnd) {
        Collections.reverse(chosen);
      }
      String expected = text;
      for (int entry : chosen) {
        OrgFile now = file(expected);
        int place = place(now, title(file, entry));
        Operation alone =
            kind == Kind.REFILE
                ? under(now, place(now, title(file, heading)))
                : kind.maker.apply(now, place);
        expected = written(alone, now, place);
      }
      assertEquals(expected, together(kind, file, chosen, heading), "seed " + seed);
      compared++;

      // Entries that look the same are not taken for each other.
      String same = text.replaceAll("n1[0-9]{2}", "same");
      OrgFile alike = file(same);
      Operation operation = inTurn(kind, alike, chosen, heading);
      if (operation.plan(situation(alike)) instanceof Outcome.Refused refused) {
        assertEquals(Refusal.ENTRY_AMBIGUOUS_PATH.name(), ambiguity(refused.reason()));
      } else {
        assertEquals(
            expected.replaceAll("n1[0-9]{2}", "same"), written(operation, alike, -1), "" + seed);
        twins++;
      }
    }
    assertTrue(compared > 100 && twins > 20, compared + " " + twins);
  }

  /**
   * In any order, each change is about the entry that was named, or nothing is written. One that is
   * made alone names its entry by its title, which no other has.
   */
  @ParameterizedTest
  @EnumSource
  void inAnyOrderTheEntriesAreThoseThatWereNamed(Kind kind) {
    int compared = 0;
    int twins = 0;
    int refused = 0;
    for (int seed = 0; seed < 600; seed++) {
      Random random = new Random(seed);
      String text = text(random);
      OrgFile file = file(text);
      List<Integer> chosen = choice(file, random);
      if (random.nextInt(4) == 0) {
        // One that may contain another one, be in it, or be there twice.
        chosen.add(random.nextInt(file.document().allEntries().size()));
      }
      Collections.shuffle(chosen, random);
      int heading = random.nextInt(file.document().allEntries().size());
      if (chosen.size() < 2) {
        continue;
      }
      if (!(inTurn(kind, file, chosen, heading).plan(situation(file)) instanceof Outcome.Refused)) {
        String expected = text;
        for (int entry : chosen) {
          OrgFile now = file(expected);
          int place = place(now, title(file, entry));
          Operation alone =
              kind == Kind.REFILE
                  ? under(now, place(now, title(file, heading)))
                  : kind.maker.apply(now, place);
          expected = written(alone, now, place);
        }
        assertEquals(expected, together(kind, file, chosen, heading), "seed " + seed);
        compared++;

        OrgFile alike = file(text.replaceAll("n1[0-9]{2}", "same"));
        Operation operation = inTurn(kind, alike, chosen, heading);
        if (!(operation.plan(situation(alike)) instanceof Outcome.Refused)) {
          assertEquals(
              expected.replaceAll("n1[0-9]{2}", "same"), written(operation, alike, -1), "" + seed);
          twins++;
        }
      } else {
        refused++;
      }
    }
    assertTrue(
        compared > 100 && twins > 20 && refused > 20, compared + " " + twins + " " + refused);
  }

  @Test
  void deletionsFromTheTopAreThoseOfTheEntriesNamed() {
    OrgFile file = file("* A\n** Child\n* B\n* C\n* D\n");
    assertEquals("* B\n* D\n", written(each(file, new DeleteSubtree(), 0, 3), file, -1));
    assertEquals("* D\n", written(each(file, new DeleteSubtree(), 2, 0, 3), file, -1));

    // The text at the place of the second one, once the first is gone, is that of the third.
    OrgFile twins = file("* Same\n* Same\n* Same\n** Child\n");
    assertEquals("* Same\n** Child\n", written(each(twins, new DeleteSubtree(), 0, 1), twins, -1));
    assertEquals("* Same\n", written(each(twins, new DeleteSubtree(), 0, 2), twins, -1));
    assertEquals("* Same\n", written(each(twins, new DeleteSubtree(), 2, 0), twins, -1));
  }

  @Test
  void anEntryHasOneTurn() {
    OrgFile file = file("* A\n* B\n** Child\n*** Deep\n* C\n");
    for (Operation operation : List.of(new DeleteSubtree(), new MoveSubtree(1))) {
      for (int[] entries : new int[][] {{1, 1}, {0, 4, 0}, {1, 2}, {2, 1}, {3, 1}, {1, 4, 3}}) {
        int again = file.document().allEntries().get(entries[entries.length - 1]).span().start();
        assertEquals(
            new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, again),
            each(file, operation, entries).plan(situation(file)));
      }
    }
  }

  /** One change that stays in its entry does not make up for one that does not. */
  @Test
  void anEntryAndOneThatItContainsHaveTheirTurnsIfBothChangesStayInTheirEntry() {
    OrgFile file = file("* A [0/1]\n** TODO B\n* C\n");
    Operation tag = new SetTags(List.of("t"));
    assertEquals(
        "* A [0/1] :t:\n** TODO B :t:\n* C\n",
        written(each(file, tag, 0, 1), file, -1).replaceAll(" +:", " :"));
    assertEquals(
        new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, 0),
        each(file, tag, 0, 0).plan(situation(file)));
    for (List<Operation> two :
        List.of(List.of(tag, new DeleteSubtree()), List.of(new DeleteSubtree(), tag))) {
      Operation both =
          new InTurn(
              tag.name(),
              List.of(
                  new InTurn.Step(Optional.of(ref(file, 0)), two.getFirst()),
                  new InTurn.Step(Optional.of(ref(file, 1)), two.getLast())));
      assertEquals(
          new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, 10), both.plan(situation(file)));
    }
    // The counter in a title above changes with the state: that entry has its turn first.
    Operation done = state(Optional.of("DONE"), new NoteInput.Unasked());
    assertEquals("* DONE A [1/1]\n** DONE B\n* C\n", written(each(file, done, 0, 1), file, -1));
    assertEquals(
        new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, 0),
        each(file, done, 1, 0).plan(situation(file)));
  }

  private static SetState state(Optional<String> word, NoteInput note) {
    return new SetState(word, note, Repetition.CONTINUE_FAR);
  }

  /** What is done to each of several entries, the same for all or not. */
  private enum EachKind {
    STATE((entry, random, note) -> state(Optional.of("DONE"), note)),
    NO_STATE((entry, random, note) -> state(Optional.empty(), note)),
    STATE_WITH_PROPERTIES((entry, random, note) ->
        random.nextBoolean()
            ? state(Optional.of("DONE"), note)
            : new SetStateWithProperties(
                List.of(new SetProperty(PropertyHolder.ENTRY, "Kind", "new")),
                state(Optional.of("DONE"), note))),
    TAGS(
        (entry, random, note) -> new SetTags(random.nextBoolean() ? List.of() : List.of("a", "b"))),
    PRIORITY((entry, random, note) -> new SetPriority(new SetPriority.Choice.Value('B'))),
    DATE((entry, random, note) -> date(random, PlanningKeyword.SCHEDULED, note)),
    DATE_OR_WARNING((entry, random, note) ->
        entry.planning().flatMap(line -> line.pair(PlanningKeyword.DEADLINE)).isPresent()
                && random.nextBoolean()
            ? new SetWarning(PlanningKeyword.DEADLINE, 1 + random.nextInt(5))
            : date(random, PlanningKeyword.DEADLINE, note)),
    NO_DATE((entry, random, note) -> new RemoveDate(PlanningKeyword.SCHEDULED, note)),
    PROPERTY((entry, random, note) ->
        new SetProperty(PropertyHolder.ENTRY, random.nextBoolean() ? "Kind" : "Size", "3")),
    NO_PROPERTY((entry, random, note) -> new DeleteProperty(PropertyHolder.ENTRY, "Kind"));

    private interface Maker {
      Operation make(Entry entry, Random random, NoteInput note);
    }

    private final Maker maker;

    EachKind(Maker maker) {
      this.maker = maker;
    }

    private static SetDate date(Random random, PlanningKeyword which, NoteInput note) {
      return new SetDate(
          which,
          new When(
              new OrgDate(2024, 3, 1 + random.nextInt(28)), Optional.empty(), Optional.empty()),
          Optional.empty(),
          Optional.empty(),
          note);
    }
  }

  /** Entries with a state, a priority, dates, properties, a log and counters, or some of them. */
  private static String full(Random random) {
    StringBuilder text = new StringBuilder("#+STARTUP: lognotedone lognotereschedule\n");
    if (random.nextBoolean()) {
      text.append("#+STARTUP: lognoteredeadline logdrawer\n");
    }
    int level = 0;
    for (int i = 0; i < 10; i++) {
      level = 1 + random.nextInt(level + 1);
      text.append("*".repeat(level)).append(' ');
      text.append(random.nextInt(3) == 0 ? "" : random.nextBoolean() ? "TODO " : "DONE ");
      text.append(random.nextInt(4) == 0 ? "[#A] " : "").append('n').append(100 + i);
      text.append(random.nextInt(3) == 0 ? " [/]" : "");
      text.append(random.nextInt(4) == 0 ? " :a:old:" : "").append('\n');
      List<String> dates = new ArrayList<>();
      if (random.nextInt(3) == 0) {
        dates.add("SCHEDULED: <2024-01-10 Wed" + (random.nextBoolean() ? " ++1d" : " 10:00") + ">");
      }
      if (random.nextInt(3) == 0) {
        dates.add("DEADLINE: <2024-02-20 Tue" + (random.nextBoolean() ? " +1w" : " -2d") + ">");
      }
      text.append(dates.isEmpty() ? "" : String.join(" ", dates) + "\n");
      if (random.nextInt(3) == 0) {
        text.append(":PROPERTIES:\n:Kind: old\n:END:\n");
      }
      text.append(random.nextInt(3) == 0 ? "- [X] item\n" : "");
      text.append(random.nextBoolean() ? "Text.\n" : "").append("\n".repeat(random.nextInt(2)));
    }
    if (random.nextInt(5) == 0) {
      text.setLength(text.length() - 1);
    }
    return text.toString();
  }

  /**
   * Entries may contain each other here, and none moves: its place says which it is. If one cannot
   * be changed, all together are refused for the reason it has alone.
   */
  @ParameterizedTest
  @EnumSource
  void changesThatStayInTheirEntriesAreThoseMadeOneAfterTheOther(EachKind kind) {
    int compared = 0;
    int nested = 0;
    for (int seed = 0; seed < 500; seed++) {
      Random random = new Random(seed);
      String text = full(random);
      if (random.nextInt(3) == 0) {
        text = text.replaceAll("n1[0-9]{2}", "same");
      }
      OrgFile file = file(text);
      List<Entry> all = file.document().allEntries();
      List<InTurn.Step> steps = new ArrayList<>();
      Set<Integer> chosen = new TreeSet<>();
      for (int i = 0; i < 5; i++) {
        chosen.add(random.nextInt(all.size()));
      }
      String expected = text;
      Optional<Outcome.Refused> refused = Optional.empty();
      for (int entry : chosen) {
        long choices = random.nextLong();
        Operation operation =
            kind.maker.make(all.get(entry), new Random(choices), new NoteInput.Unasked());
        // Only an entry that asks for a note takes one. The others do not change that.
        if (operation.plan(new Situation(file, OptionalInt.of(entry), Preferences.DEFAULTS, NOW))
            instanceof Outcome.NeedsInput) {
          operation =
              kind.maker.make(all.get(entry), new Random(choices), new NoteInput.Text("Why."));
        }
        steps.add(new InTurn.Step(Optional.of(ref(file, entry)), operation));
        if (refused.isEmpty()) {
          OrgFile now = file(expected);
          Outcome alone =
              operation.plan(new Situation(now, OptionalInt.of(entry), Preferences.DEFAULTS, NOW));
          if (alone instanceof Outcome.Refused(Refusal reason, _)) {
            refused = Optional.of(new Outcome.Refused(reason, all.get(entry).span().start()));
          } else {
            expected = written(operation, now, entry);
          }
        }
      }
      InTurn together = new InTurn(steps.getLast().operation().name(), steps);
      assertEquals(steps.getLast().operation().name(), together.name());
      Outcome outcome = together.plan(situation(file));
      if (outcome instanceof Outcome.Refused(Refusal reason, _)
          && reason == Refusal.ENTRY_AMBIGUOUS_PATH) {
        continue;
      }
      if (refused.isPresent()) {
        assertEquals(refused.get(), outcome, "seed " + seed);
        continue;
      }
      assertEquals(expected, written(together, file, -1), "seed " + seed);
      compared++;
      nested +=
          chosen.stream()
                  .anyMatch(one ->
                      chosen.stream()
                          .anyMatch(
                              other -> one < other && other < OutlinePaths.subtreeEnd(all, one)))
              ? 1
              : 0;
    }
    assertTrue(compared > 100 && nested > 50, compared + " " + nested);
  }

  @Test
  void severalEntriesAreAddedToOneHeading() {
    OrgFile file = file("* A [0/0]\n* B\n");
    Operation one = adding("* TODO One\n");
    Operation two = adding("* DONE Two\n");
    OrgFile first = file(written(one, file, 0));
    String expected = written(two, first, 0);
    assertEquals(
        expected,
        written(
            new InTurn(
                List.of(
                    new InTurn.Step(Optional.of(ref(file, 0)), one),
                    new InTurn.Step(Optional.of(ref(file, 0)), two))),
            file,
            -1));
  }

  private static Operation adding(String text) {
    return new RefileAdd(
        MovedSubtree.of(file(text), 0),
        true,
        RefilePlace.LAST,
        LogMode.NONE,
        new NoteInput.Unasked());
  }

  /** An operation that breaks its word: it changes another entry than its own. */
  private record OnTheNext(Operation operation) implements Operation {
    @Override
    public String name() {
      return operation.name();
    }

    @Override
    public Outcome plan(Situation now) {
      return operation.plan(
          new Situation(
              now.file(), OptionalInt.of(now.target() + 1), now.preferences(), now.now()));
    }
  }

  @Test
  void anEntryThatAnEarlierStepRewritesOrTakesAwayIsRefused() {
    OrgFile file = file("* A\n* B\n* C\n");
    assertEquals(
        new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, 4),
        each(file, new OnTheNext(new ToggleArchiveTag()), 0, 1).plan(situation(file)));
    assertEquals(
        new Outcome.Refused(Refusal.ENTRY_NOT_FOUND, 4),
        each(file, new OnTheNext(new DeleteSubtree()), 0, 1).plan(situation(file)));
    // Two entries with the same text: the one that is left is not taken for the other.
    OrgFile twins = file("* A\n* Same\n* Same\n");
    assertEquals(
        new Outcome.Refused(Refusal.ENTRY_NOT_FOUND, 4),
        each(twins, new OnTheNext(new DeleteSubtree()), 0, 1).plan(situation(twins)));
  }

  /**
   * Moves an entry under the last one of the file, then another one under a heading that has gone
   * with it.
   */
  private static Outcome underOneThatLeft(String text, int moved, int heading, int last) {
    OrgFile file = file(text);
    int to = file.document().allEntries().size() - 1;
    return new InTurn(
            List.of(
                new InTurn.Step(Optional.of(ref(file, moved)), under(file, to)),
                new InTurn.Step(Optional.of(ref(file, last)), under(file, heading))))
        .plan(situation(file));
  }

  @Test
  void aHeadingThatAnEarlierStepTakesAwayIsNotFound() {
    assertEquals(
        new Outcome.Refused(Refusal.DESTINATION_NOT_FOUND, 4),
        underOneThatLeft("* H\n* B\n* X\n", 0, 0, 1));
    assertEquals(
        new Outcome.Refused(Refusal.DESTINATION_NOT_FOUND, 9),
        underOneThatLeft("* A\n** H\n* B\n* X\n", 0, 1, 2));
    // Its identifier would still find the copy, which is another entry than the one named.
    String identified = "* H\n:PROPERTIES:\n:ID: one\n:END:\n";
    assertEquals(
        new Outcome.Refused(Refusal.DESTINATION_NOT_FOUND, identified.length()),
        underOneThatLeft(identified + "* B\n* X\n", 0, 0, 1));
  }

  /** Once the first is gone, the second has the path, the rank and the text of the first. */
  @Test
  void aNamesakeDoesNotStandInForAHeadingThatIsTakenAway() {
    assertEquals(
        new Outcome.Refused(Refusal.DESTINATION_NOT_FOUND, 8),
        underOneThatLeft("* H\n* H\n* B\n* X\n", 0, 0, 2));
  }

  private static InTurn removing(OrgFile file, int... entries) {
    return new InTurn(
        IntStream.of(entries)
            .mapToObj(entry ->
                new InTurn.Step(
                    Optional.of(ref(file, entry)), Kind.ARCHIVE_REMOVE.maker.apply(file, entry)))
            .toList());
  }

  /** The keywords are those of a line in the second entry: without it, the last one is done. */
  @Test
  void aStepThatChangesTheKeywordsForTheNextOneIsRefused() {
    OrgFile file = file("* [/]\n** \n#+TODO:\n** \n** DONE\n");
    assertEquals(
        new Outcome.Refused(Refusal.ENTRIES_CHANGE_SETTINGS, 6),
        removing(file, 1, 2).plan(situation(file)));
    // The line leaves with the last step, as when each is made alone.
    OrgFile first = file(written(Kind.ARCHIVE_REMOVE.maker.apply(file, 2), file, 2));
    assertEquals(
        written(Kind.ARCHIVE_REMOVE.maker.apply(first, 1), first, 1),
        written(removing(file, 2, 1), file, -1));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "#+SEQ_TODO: OPEN | SHUT",
        "#+TYP_TODO: OPEN | SHUT",
        "#+TODO: TODO(t) | DONE(d!)",
        "#+ARCHIVE: ::* Elsewhere",
        "#+PROPERTY: ARCHIVE ::* Elsewhere",
        "#+STARTUP: logdone",
        "#+FILETAGS: :all:",
        "#+TAGS: { one : two }",
        "#+CATEGORY: other",
        "#+PRIORITIES: 1 9 5",
      })
  void everyLineOfSettingsCounts(String line) {
    OrgFile leaving = file("* A\n" + line + "\n* B\n* C\n");
    assertEquals(
        new Outcome.Refused(Refusal.ENTRIES_CHANGE_SETTINGS, 0),
        each(leaving, new DeleteSubtree(), 0, 1).plan(situation(leaving)));
    assertEquals("* C\n", written(each(leaving, new DeleteSubtree(), 1, 0), leaving, -1));

    // The lines that stay are no obstacle to a change.
    OrgFile staying = file("Before.\n" + line + "\n#+SETUPFILE: x\n* A\n* B\n* C\n");
    assertEquals(
        "Before.\n" + line + "\n#+SETUPFILE: x\n* C\n",
        written(each(staying, new DeleteSubtree(), 0, 1), staying, -1));
  }

  /** Each step reads this option in the text that it changes: nothing is out of date. */
  @Test
  void whatEachStepReadsForItselfIsNoObstacle() {
    OrgFile file = file("* A\n#+STARTUP: lognoterefile\n* B\n* C\n");
    assertEquals("* C\n", written(each(file, new DeleteSubtree(), 0, 1), file, -1));
  }

  @Test
  void anEntryThatBringsSettingsToAnotherFileIsRefusedUnlessItIsTheLast() {
    OrgFile file = file("* Plan\n");
    Operation bringing = adding("* A\n#+TODO: OPEN | SHUT\n");
    Operation plain = adding("* B\n");
    assertEquals(
        new Outcome.Refused(Refusal.ENTRIES_CHANGE_SETTINGS, 0),
        toFirst(file, bringing, plain).plan(situation(file)));
    assertEquals(
        "* Plan\n** B\n** A\n#+TODO: OPEN | SHUT\n",
        written(toFirst(file, plain, bringing), file, -1));
  }

  /** Under two entries without a title, two of one title: alone, neither can be changed then. */
  @Test
  void anEntryThatAnEarlierStepMakesLikeAnotherIsRefused() {
    OrgFile file = file("** \n*** TODO\n*** \n*** TODO\n");
    assertEquals(
        new Outcome.Refused(Refusal.ENTRY_AMBIGUOUS_PATH, 4),
        each(file, new Promote(true), 2, 1).plan(situation(file)));
    OrgFile now = file(written(new Promote(true), file, 2));
    assertTrue(Harness.isAmbiguous(now.document(), 1));
    assertEquals(
        "** \n** TODO\n*** \n*** TODO\n", written(each(file, new Promote(true), 1), file, -1));
  }

  /** The counter was out of date: the first removal corrects it, the second returns it. */
  @Test
  void aCounterThatIsAtLastWhatItWasIsNotAChange() {
    String text = "* A [0/1]\n** TODO B\n** TODO C\n** TODO D\n";
    OrgFile file = file(text);
    assertEquals("* A [0/1]\n** TODO D\n", written(removing(file, 1, 2), file, -1));
    OrgFile first = file(written(removing(file, 1), file, -1));
    assertEquals("* A [0/2]\n** TODO C\n** TODO D\n", first.document().text());
    assertEquals("* A [0/1]\n** TODO D\n", written(removing(first, 1), first, -1));
  }

  /** Two that change places twice: nothing is written. */
  @Test
  void changesThatUndoEachOtherAreNoChange() {
    OrgFile file = file("* A\n* B\n* C\n");
    assertEquals(
        new Outcome.NoChange(), each(file, new MoveSubtree(1), 0, 1).plan(situation(file)));
  }

  private static InTurn toFirst(OrgFile file, Operation... operations) {
    return new InTurn(
        Stream.of(operations)
            .map(operation -> new InTurn.Step(Optional.of(ref(file, 0)), operation))
            .toList());
  }

  private static String ambiguity(Refusal reason) {
    return reason == Refusal.DESTINATION_NOT_FOUND
        ? Refusal.ENTRY_AMBIGUOUS_PATH.name()
        : reason.name();
  }

  private static boolean contains(OrgFile file, List<Integer> chosen, String title) {
    for (int i = 0; i < file.document().allEntries().size(); i++) {
      if (title(file, i).equals(title) && isWithin(file, i, chosen)) {
        return true;
      }
    }
    return false;
  }

  private static Situation situation(OrgFile file) {
    return new Situation(file, OptionalInt.empty(), Preferences.DEFAULTS, NOW);
  }

  private static InTurn inTurn(Kind kind, OrgFile file, List<Integer> chosen, int heading) {
    return new InTurn(
        chosen.stream()
            .map(entry ->
                new InTurn.Step(
                    Optional.of(ref(file, entry)),
                    kind == Kind.REFILE ? under(file, heading) : kind.maker.apply(file, entry)))
            .toList());
  }

  private static String together(Kind kind, OrgFile file, List<Integer> chosen, int heading) {
    return written(inTurn(kind, file, chosen, heading), file, -1);
  }

  private static InTurn each(OrgFile file, Operation operation, int... entries) {
    List<InTurn.Step> steps = new ArrayList<>();
    for (int entry : entries) {
      steps.add(new InTurn.Step(Optional.of(ref(file, entry)), operation));
    }
    return new InTurn(steps);
  }

  @Test
  void siblingsKeepTheirOrderWhenTheyMoveTogether() {
    OrgFile file = file("* A\n* B\n** Child\n* C\n* D\n");
    assertEquals(
        "* A\n* D\n* B\n** Child\n* C\n", written(each(file, new MoveSubtree(1), 3, 1), file, -1));
    assertEquals(
        "* B\n** Child\n* C\n* A\n* D\n", written(each(file, new MoveSubtree(-1), 1, 3), file, -1));
    OrgFile deep = file("* A\n** B\n*** Child\n** C\n* D\n");
    assertEquals(
        "* A\n* B\n** Child\n* C\n* D\n", written(each(deep, new Promote(true), 1, 3), deep, -1));
    assertEquals(
        "* A\n*** B\n**** Child\n*** C\n* D\n",
        written(each(deep, new Demote(true), 1, 3), deep, -1));
  }

  @Test
  void oneThatIsNotPossibleStopsAllOfThem() {
    OrgFile file = file("* A\n** B\n* C\n");
    assertEquals(
        new Outcome.Refused(Refusal.FIRST_LEVEL, 9),
        each(file, new Promote(true), 1, 2).plan(situation(file)));

    InTurn delete = each(file, new DeleteSubtree(), 2, 0);
    OrgFile changed = file("* A\nWritten since.\n** B\n* C\n");
    assertEquals(
        new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, 0), delete.plan(situation(changed)));
    assertEquals(
        new Outcome.Refused(Refusal.ENTRY_NOT_FOUND, 0), delete.plan(situation(file("* A\n"))));
  }

  @Test
  void whatIsUnderAnEntryIsPartOfWhatWasSeen() {
    OrgFile file = file("* A\n** B\n* C\n");
    Operation delete = new Unchanged(MovedSubtree.of(file, 0), new DeleteSubtree());
    assertEquals("* C\n", written(delete, file, 0));
    OrgFile changed = file("* A\n** B\n** New\n* C\n");
    assertEquals(
        new Outcome.Refused(Refusal.ENTRY_CONTENT_CHANGED, 0),
        delete.plan(new Situation(changed, OptionalInt.of(0), Preferences.DEFAULTS, NOW)));
    assertEquals("delete-subtree", delete.name());
    assertEquals(Operation.Reach.SUBTREE, delete.reach());
  }

  @Test
  void aNoteIsAskedForBeforeAnythingElse() {
    OrgFile file = file("#+STARTUP: lognoterefile\n* A\n* B\n* C\n");
    assertEquals(
        new Outcome.NeedsInput(Outcome.Question.REFILE_NOTE),
        new InTurn(
                List.of(
                    new InTurn.Step(Optional.of(ref(file, 0)), under(file, 2)),
                    new InTurn.Step(Optional.of(ref(file, 1)), under(file, 2))))
            .plan(situation(file)));
  }

  @Test
  void theChangesAreOfOneKindOrTheOneToNameIsGiven() {
    OrgFile file = file("* A\n* B\n");
    assertThrows(IllegalArgumentException.class, () -> new InTurn(List.of()));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new InTurn(
                List.of(
                    new InTurn.Step(Optional.of(ref(file, 0)), new DeleteSubtree()),
                    new InTurn.Step(Optional.of(ref(file, 1)), new ToggleArchiveTag()))));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new InTurn(
                "set-state",
                List.of(new InTurn.Step(Optional.of(ref(file, 0)), new DeleteSubtree()))));
  }
}
