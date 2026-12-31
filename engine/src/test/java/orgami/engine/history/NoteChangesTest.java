package orgami.engine.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.history.ChangedEntry.Changed;
import orgami.engine.history.NoteChanges.Added;
import orgami.engine.history.NoteChanges.Removed;
import orgami.engine.history.NoteChanges.Summary;
import orgami.engine.operations.AddNote;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.DeleteProperty;
import orgami.engine.operations.DeleteSubtree;
import orgami.engine.operations.Demote;
import orgami.engine.operations.EnsureId;
import orgami.engine.operations.GeneratedChanges;
import orgami.engine.operations.InsertHeading;
import orgami.engine.operations.MoveSubtree;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Promote;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Refile;
import orgami.engine.operations.RefilePlace;
import orgami.engine.operations.RemoveDate;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.SetPriority;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetState;
import orgami.engine.operations.SetTags;
import orgami.engine.operations.SetTitle;
import orgami.engine.operations.Situation;
import orgami.engine.operations.When;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.store.EntryRef;

class NoteChangesTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 5, 10, 0);
  private static final NoteInput UNASKED = new NoteInput.Unasked();

  /** Titles that are all different, entries with and without text, children, dates, identifiers. */
  private static final String NOTE =
      """
      #+TITLE: Garden

      Some words before the first headline.
      * Spring [0/2]
      ** TODO [#A] Sow the beans :seed:warm:
      SCHEDULED: <2026-04-12 Sun>
      :PROPERTIES:
      :ID: beans
      :Effort: 1:00
      :END:
      Two rows along the southern wall.
      ** TODO Buy string
      ** Prune
      * Summer
      Water in the evening, never at noon.
      ** Harvest
      Take the ripe ones first.
      *** Dry
      *** Freeze
      * Autumn
      """;

  private static final int SPRING = 0;
  private static final int BEANS = 1;
  private static final int STRING = 2;
  private static final int HARVEST = 5;
  private static final int AUTUMN = 8;

  private static NoteChanges compare(String before, String after) {
    return compare(Files.preferences(""), before, after);
  }

  private static NoteChanges compare(Preferences preferences, String before, String after) {
    return NoteChanges.between(before, after, new SettingsReader(preferences), Path.of("note.org"));
  }

  private static NoteChanges after(int entry, Operation operation) {
    return after("", NOTE, entry, operation);
  }

  private static NoteChanges after(String settings, String text, int entry, Operation operation) {
    Preferences preferences = Files.preferences(settings);
    OrgFile file = Files.file("note.org", settings, text);
    Outcome outcome = operation.plan(new Situation(file, OptionalInt.of(entry), preferences, NOW));
    if (!(outcome instanceof Outcome.Planned(var plan))) {
      throw new AssertionError(operation.name() + ": " + outcome);
    }
    String after = plan.apply(file.document().source()).text().text();
    NoteChanges changes = compare(preferences, text, after);
    assertEquals(text, changes.earlierText());
    return changes;
  }

  /** The facts of the only entry that changed. */
  private static List<EntryFact> facts(NoteChanges changes) {
    assertEquals(1, changes.entries().size(), () -> describe(changes));
    return ((Changed) changes.entries().getFirst()).facts();
  }

  private static String describe(NoteChanges changes) {
    return changes.entries().stream().map(Object::toString).collect(Collectors.joining("\n"));
  }

  private static EntryRef ref(int entry) {
    return EntryRef.capture(Files.file("note.org", "", NOTE).document(), entry);
  }

  private static SetDate schedule(PlanningKeyword which) {
    return new SetDate(
        which,
        new When(OrgDate.of(LocalDate.of(2026, 4, 15)), Optional.empty(), Optional.empty()),
        Optional.empty(),
        Optional.empty(),
        UNASKED);
  }

  @Test
  void aStateIsAState() {
    // The cookie of the parent counts one more: that is no change of the parent.
    NoteChanges changes = after(BEANS, new SetState(Optional.of("DONE"), UNASKED));
    assertEquals(
        List.of(new EntryFact.State(Optional.of("TODO"), Optional.of("DONE"))), facts(changes));
    assertEquals(new Summary(1, 0, 0, 0, 0, 0), changes.summary());
    assertEquals(BEANS, ((Changed) changes.entries().getFirst()).later());
    assertEquals(
        List.of(new EntryFact.State(Optional.of("TODO"), Optional.empty())),
        facts(after(STRING, new SetState(Optional.empty(), UNASKED))));
  }

  @Test
  void whatIsRecordedWithAStateIsToldApart() {
    NoteChanges changes =
        after("log.done = \"time\"", NOTE, STRING, new SetState(Optional.of("DONE"), UNASKED));
    assertEquals(
        List.of(
            new EntryFact.State(Optional.of("TODO"), Optional.of("DONE")),
            new EntryFact.Planned(
                PlanningKeyword.CLOSED, Optional.empty(), Optional.of("[2026-01-05 Mon 10:00]"))),
        facts(changes));
    assertEquals(new Summary(1, 0, 0, 0, 0, 0), changes.summary());
    assertEquals(
        List.of(new EntryFact.Log()),
        facts(after(HARVEST, new AddNote(new NoteInput.Text("a word")))));
    assertEquals(
        List.of(new EntryFact.Log()),
        facts(
            after(
                "log.into_drawer = \"LOGBOOK\"",
                NOTE,
                HARVEST,
                new AddNote(new NoteInput.Text("a word")))));
    assertEquals(
        List.of(new EntryFact.Log()),
        facts(after(HARVEST, new ClockIn(new ClockIn.Answer.Unasked()))));
  }

  @Test
  void headingsAndDates() {
    assertEquals(
        List.of(new EntryFact.Priority(Optional.of("A"), Optional.of("B"))),
        facts(after(BEANS, new SetPriority(new SetPriority.Choice.Value('B')))));
    assertEquals(
        List.of(new EntryFact.Tags(List.of("sun"), List.of("warm"))),
        facts(after(BEANS, new SetTags(List.of("seed", "sun")))));
    assertEquals(
        List.of(new EntryFact.Title("Buy string", "Fetch wire")),
        facts(after(STRING, new SetTitle("Fetch wire"))));
    assertEquals(
        List.of(new EntryFact.Title("Harvest", "Pick")),
        facts(after(HARVEST, new SetTitle("Pick"))));
    NoteChanges moved = after(BEANS, schedule(PlanningKeyword.SCHEDULED));
    assertEquals(
        List.of(
            new EntryFact.Planned(
                PlanningKeyword.SCHEDULED,
                Optional.of("<2026-04-12 Sun>"),
                Optional.of("<2026-04-15 Wed>"))),
        facts(moved));
    assertEquals(new Summary(0, 0, 0, 0, 1, 0), moved.summary());
    assertEquals(
        List.of(
            new EntryFact.Planned(
                PlanningKeyword.DEADLINE, Optional.empty(), Optional.of("<2026-04-15 Wed>"))),
        facts(after(AUTUMN, schedule(PlanningKeyword.DEADLINE))));
    assertEquals(
        List.of(
            new EntryFact.Planned(
                PlanningKeyword.SCHEDULED, Optional.of("<2026-04-12 Sun>"), Optional.empty())),
        facts(after(BEANS, new RemoveDate(PlanningKeyword.SCHEDULED, UNASKED))));
  }

  @Test
  void properties() {
    assertEquals(
        List.of(new EntryFact.Property("Effort", Optional.of("1:00"), Optional.of("2:00"))),
        facts(after(BEANS, new SetProperty(PropertyHolder.ENTRY, "Effort", "2:00"))));
    assertEquals(
        List.of(new EntryFact.Property("Effort", Optional.of("1:00"), Optional.empty())),
        facts(after(BEANS, new DeleteProperty(PropertyHolder.ENTRY, "Effort"))));
    assertEquals(
        List.of(new EntryFact.Property("ID", Optional.empty(), Optional.of("new"))),
        facts(after(HARVEST, new EnsureId(PropertyHolder.ENTRY, "new"))));
    NoteChanges ofFile = after(0, new SetProperty(PropertyHolder.FILE, "Place", "north"));
    assertEquals(
        List.of(new EntryFact.Property("Place", Optional.empty(), Optional.of("north"))),
        facts(ofFile));
    assertEquals(EntryPairs.TOP, ((Changed) ofFile.entries().getFirst()).later());
  }

  @Test
  void anEntryThatMovedIsOneEntry() {
    for (int entry : new int[] {BEANS, STRING, HARVEST}) {
      for (RefilePlace place : RefilePlace.values()) {
        NoteChanges changes =
            after(entry, new Refile(Optional.of(ref(AUTUMN)), place, LogMode.NONE, UNASKED));
        List<EntryFact> facts = facts(changes);
        assertEquals(1, facts.size());
        assertEquals(
            new EntryFact.Moved(List.of(entry == HARVEST ? "Summer" : "Spring"), List.of("Autumn")),
            facts.getFirst());
        assertEquals(new Summary(0, 0, 0, 1, 0, 0), changes.summary());
        // All of it is a move, its children too; the cookie of Spring is not.
        assertEquals(
            entry == HARVEST ? 3 : 1,
            changes.added().stream().filter(range -> range.move().isPresent()).count());
        assertEquals(
            entry == HARVEST ? 3 : 1,
            changes.removed().stream().filter(range -> range.move().isPresent()).count());
      }
    }
  }

  @Test
  void anEntryThatChangedItsPlaceAmongItsNeighboursMoved() {
    NoteChanges changes = after(BEANS, new MoveSubtree(2));
    assertEquals(
        List.of(new EntryFact.Moved(List.of("Spring"), List.of("Spring"))), facts(changes));
    assertEquals(OptionalInt.of(BEANS), changes.pairs().earlierOf(3));
    assertEquals(3, ((Changed) changes.entries().getFirst()).later());
  }

  /** Two entries that differ by the blank line after them: which one moved, nobody can see. */
  @Test
  void theBlankLinesAfterAnEntryAreNotItsText() {
    NoteChanges twins = after("", "* a\n** TODO b\n** TODO b\n\n", 2, new MoveSubtree(-1));
    assertEquals(List.of(), twins.entries());
    assertEquals(new Summary(0, 0, 0, 0, 0, 0), twins.summary());
    assertEquals(1, twins.added().size());
    assertEquals(1, twins.removed().size());

    String before = "top\n* a\none\n* b\n- Note taken on [2026-01-05 Mon 10:00]\n* c\n";
    String spaced = "top\n\n* a\none\n \n\n* b\n- Note taken on [2026-01-05 Mon 10:00]\n\n* c\n\n";
    for (NoteChanges changes : List.of(compare(before, spaced), compare(spaced, before))) {
      assertEquals(List.of(), changes.entries());
      assertFalse(changes.isEmpty());
    }
    assertEquals(before, compare(before, spaced).earlierText());
    assertEquals(spaced, compare(spaced, before).earlierText());

    // Inside the text a blank line parts two paragraphs; and new words are told with or without.
    assertEquals(
        List.of(new EntryFact.Body(1)), facts(compare("* a\none\ntwo\n", "* a\none\n\ntwo\n")));
    assertEquals(
        List.of(new EntryFact.Body(1)), facts(compare("* a\none\n\n", "* a\none\n\ntwo\n")));
  }

  /** The text stays where it is: only the stars are others. */
  @Test
  void aLevelIsNoMove() {
    assertEquals(List.of(new EntryFact.Level(1, 2)), facts(after(AUTUMN, new Demote(false))));
    assertEquals(List.of(new EntryFact.Level(2, 1)), facts(after(HARVEST, new Promote(true))));
    assertEquals(
        List.of(new EntryFact.Level(2, 3)),
        facts(after("format.adapt_indentation = true", NOTE, HARVEST, new Demote(true))));
  }

  @Test
  void entriesThatCameAndWent() {
    NoteChanges gone = after(HARVEST, new DeleteSubtree());
    assertEquals(new Summary(0, 0, 3, 0, 0, 0), gone.summary());
    int at = NOTE.indexOf("** Harvest");
    assertEquals(
        new ChangedEntry.Removed(
            HARVEST,
            new Span(at, at + "** Harvest".length()),
            new Span(at, NOTE.indexOf("*** Dry")),
            at),
        gone.entries().getFirst());
    NoteChanges came =
        after(
            HARVEST,
            new InsertHeading(new InsertHeading.Place.AfterSubtree(), false, false, "Eat"));
    int place = NOTE.indexOf("* Autumn");
    assertEquals(List.of(new ChangedEntry.Added(8, new Span(place, place + 6))), came.entries());
    assertEquals(List.of(new Added(new Span(place, place + 7), OptionalInt.empty())), came.added());
    assertEquals(List.of(), came.removed());
  }

  @Test
  void theTextIsComparedDownToWords() {
    String after =
        NOTE.replace("southern wall", "northern wall").replace("Take the ripe ones first.\n", "");
    NoteChanges changes = compare(NOTE, after);
    int word = NOTE.indexOf("southern");
    int line = NOTE.indexOf("Take the");
    assertEquals(
        List.of(new Added(new Span(word, word + 8), OptionalInt.empty())), changes.added());
    assertEquals(
        List.of(
            new Removed(new Span(word, word + 8), word, OptionalInt.empty()),
            new Removed(
                new Span(line, line + "Take the ripe ones first.\n".length()),
                after.indexOf("*** Dry"),
                OptionalInt.empty())),
        changes.removed());
    assertEquals("southern", changes.text(changes.removed().getFirst()));
    assertEquals(new Summary(0, 0, 0, 0, 0, 2), changes.summary());
    assertEquals(List.of(new EntryFact.Body(1)), ((Changed) changes.entries().getFirst()).facts());
  }

  @Test
  void theTextBeforeTheFirstHeadlineIsAnEntryToo() {
    NoteChanges changes = compare(NOTE, NOTE.replace("Some words", "No words"));
    assertEquals(
        List.of(
            new Changed(
                EntryPairs.TOP, EntryPairs.TOP, new Span(0, 0), List.of(new EntryFact.Body(1)))),
        changes.entries());
  }

  /** A child that changed its place inside an entry that moved says so itself. */
  @Test
  void aMoveInsideAMove() {
    String before = "* a\n** x\none\n** y\ntwo\n* b\n* c\n";
    String after = "* b\n* c\n* a\n** y\ntwo\n** x\none\n";
    NoteChanges changes = compare(before, after);
    assertEquals(2, changes.summary().entriesMoved(), describe(changes));
    assertEquals(before, changes.earlierText());
  }

  @Test
  void aRepeatedKeyIsSeveralProperties() {
    NoteChanges changes =
        compare(
            "* a\n:PROPERTIES:\n:K: 1\n:k: 2\n:K+: 3\n:END:\n",
            "* a\n:PROPERTIES:\n:K: 1\n:K: 4\n:END:\n");
    assertEquals(
        List.of(
            new EntryFact.Property("K", Optional.of("2"), Optional.of("4")),
            new EntryFact.Property("K+", Optional.of("3"), Optional.empty())),
        facts(changes));
  }

  @Test
  void theEndsOfLinesAreTextButNoFact() {
    NoteChanges changes = compare("* a\nb\n* c", "* a\r\nb\n* c\n");
    assertEquals(List.of(), changes.entries());
    assertFalse(changes.isEmpty());
    assertEquals("* a\nb\n* c", changes.earlierText());
  }

  @Test
  void nothingOfTheTextIsPrinted() {
    NoteChanges changes =
        compare(
            "* secret\n:PROPERTIES:\n:secret: 1\n:END:\n", "* TODO [#A] secret :secret:\nsecret\n");
    assertFalse(changes.isEmpty());
    assertFalse((changes + describe(changes) + changes.pairs()).contains("secret"));
  }

  /** The heart of it, over generated files, all operations and edits without sense. */
  @Test
  void theEarlierTextCanBeMadeAgain() {
    int compared = 0;
    int withMoves = 0;
    for (int seed = 0; seed < 500; seed++) {
      List<GeneratedChanges.Change> all = GeneratedChanges.of(seed);
      for (GeneratedChanges.Change one : all) {
        String place = "seed " + seed + ", " + one.operation();
        NoteChanges changes = compare(one.preferences(), one.before(), one.after());
        assertEquals(one.before(), changes.earlierText(), place);
        assertEquals(one.before().equals(one.after()), changes.isEmpty(), place);
        assertTrue(!changes.isEmpty() || changes.entries().isEmpty(), place);
        checkPairs(changes, place);
        checkRanges(changes, one.after(), place);
        checkOperation(changes, one.operation(), place);
        compared++;
        withMoves += changes.summary().entriesMoved() > 0 ? 1 : 0;
      }
      String text = all.getFirst().before();
      assertTrue(compare(text, text).isEmpty(), "seed " + seed);
    }
    assertTrue(compared > 10_000 && withMoves > 100, compared + " pairs, " + withMoves + " moves");
  }

  private static void checkPairs(NoteChanges changes, String place) {
    EntryPairs pairs = changes.pairs();
    assertEquals(pairs.added().size() + pairs.pairs().size() - 1, pairs.laterSide().count(), place);
    assertEquals(
        pairs.removed().size() + pairs.pairs().size() - 1, pairs.earlierSide().count(), place);
    assertEquals(
        pairs.pairs().size(),
        pairs.pairs().stream().map(EntryPairs.Pair::earlier).distinct().count(),
        place);
    for (EntryPairs.Pair pair : pairs.pairs()) {
      if (pair.earlier() != EntryPairs.TOP) {
        Optional<String> before = pairs.earlierSide().id(pair.earlier());
        Optional<String> after = pairs.laterSide().id(pair.later());
        assertTrue(before.isEmpty() || after.isEmpty() || before.equals(after), place);
      }
    }
  }

  private static void checkRanges(NoteChanges changes, String later, String place) {
    int end = 0;
    for (Added range : changes.added()) {
      assertTrue(range.span().start() >= end && !range.span().isEmpty(), place);
      end = range.span().end();
      range.move().ifPresent(move -> assertMoved(changes, move, place));
    }
    assertTrue(end <= later.length(), place);
    int at = 0;
    for (Removed passage : changes.removed()) {
      assertTrue(passage.at() >= at && !passage.span().isEmpty(), place);
      at = passage.at();
      passage.move().ifPresent(move -> assertMoved(changes, move, place));
    }
    assertTrue(at <= later.length(), place);
  }

  private static void assertMoved(NoteChanges changes, int move, String place) {
    assertTrue(
        changes.entries().get(move) instanceof Changed changed
            && changed.fact(EntryFact.Moved.class).isPresent(),
        place);
  }

  /**
   * What the changes of one entry can be said to have done, whatever the file. The text is there
   * where a generated file has a log or a date that Org does not read as one.
   */
  private static final Map<String, Set<Class<? extends EntryFact>>> FACTS =
      Map.ofEntries(
          Map.entry("set-priority", Set.of(EntryFact.Priority.class, EntryFact.Title.class)),
          Map.entry("set-tags", Set.of(EntryFact.Tags.class)),
          Map.entry("toggle-archive-tag", Set.of(EntryFact.Tags.class)),
          Map.entry("set-property", Set.of(EntryFact.Property.class)),
          Map.entry("delete-property", Set.of(EntryFact.Property.class)),
          Map.entry("toggle-ordered", Set.of(EntryFact.Property.class)),
          Map.entry("ensure-id", Set.of(EntryFact.Property.class)),
          Map.entry("ensure-ids", Set.of(EntryFact.Property.class)),
          Map.entry("set-warning", Set.of(EntryFact.Planned.class)),
          Map.entry(
              "set-planning-date",
              Set.of(EntryFact.Planned.class, EntryFact.Log.class, EntryFact.Body.class)),
          Map.entry(
              "set-state",
              Set.of(
                  EntryFact.State.class,
                  EntryFact.Planned.class,
                  EntryFact.Property.class,
                  EntryFact.Title.class,
                  EntryFact.Log.class,
                  EntryFact.Body.class)),
          Map.entry("add-note", Set.of(EntryFact.Log.class, EntryFact.Body.class)),
          Map.entry("toggle-checkbox", Set.of(EntryFact.Log.class, EntryFact.Body.class)),
          Map.entry("move-subtree", Set.of(EntryFact.Moved.class)));

  private static void checkOperation(NoteChanges changes, String operation, String place) {
    Set<Class<? extends EntryFact>> facts = FACTS.get(operation);
    if (facts != null) {
      for (ChangedEntry entry : changes.entries()) {
        assertTrue(
            entry instanceof Changed changed
                && changed.facts().stream().allMatch(fact -> facts.contains(fact.getClass())),
            () -> place + ": " + describe(changes));
      }
    }
  }

  /** One megabyte, 200 changed lines, all over the file; and the same in one entry only. */
  @Test
  void aLargeNoteIsComparedInTime() {
    for (boolean headings : new boolean[] {true, false}) {
      Random random = new Random(7);
      StringBuilder text = new StringBuilder(headings ? "" : "* all\n");
      for (int i = 0; text.length() < 1_000_000; i++) {
        text.append(headings && i % 12 == 0 ? "* TODO task " + i / 12 % 700 : "some words " + i)
            .append(" and ")
            .append(random.nextInt(1_000))
            .append(" more of them on this line\n");
      }
      String[] lines = text.toString().split("(?<=\n)");
      for (int i = 0; i < 200; i++) {
        int line = random.nextInt(1, lines.length);
        lines[line] = lines[line].replace("and", "or").replace("TODO", "DONE");
      }
      OrgFile before = Files.file("note.org", "", text.toString());
      String changed = String.join("", lines);
      long first = 0;
      long best = Long.MAX_VALUE;
      long withReading = Long.MAX_VALUE;
      for (int run = 0; run < 15; run++) {
        long start = System.nanoTime();
        OrgFile after =
            new SettingsReader(Files.preferences(""))
                .read(Path.of("note.org"), SourceText.of(changed));
        long read = System.nanoTime();
        NoteChanges changes = NoteChanges.between(before, after);
        long end = System.nanoTime();
        first = run == 0 ? end - read : first;
        best = Math.min(best, end - read);
        withReading = Math.min(withReading, end - start);
        assertEquals(text.length(), changes.earlierText().length());
        assertEquals(0, changes.summary().entriesAdded());
      }
      System.out.printf(
          "1 MB, 200 changed lines, %s: compared in %d ms (first run %d), %d ms with reading one version%n",
          headings ? "many entries" : "one entry",
          best / 1_000_000,
          first / 1_000_000,
          withReading / 1_000_000);
      assertTrue(best < 1_000_000_000L, best / 1_000_000 + " ms");
    }
  }

  /** Thousands of entries that are alike, or that have nothing in common. */
  @Test
  void theTimeIsLimited() {
    StringBuilder alike = new StringBuilder("* a\nfirst\n");
    StringBuilder others = new StringBuilder("* b\n");
    StringBuilder more = new StringBuilder("* a\nother\n");
    for (int i = 0; i < 20_000; i++) {
      alike.append("* a\n");
      more.append("* a\n").append(i % 50 == 0 ? "* a\nthe text number " + i + "\n" : "");
      others
          .append("* one ")
          .append(i * 31)
          .append("\nsome text that is new ")
          .append(i)
          .append('\n');
    }
    for (List<StringBuilder> one :
        List.of(List.of(alike, more), List.of(alike, others), List.of(others, more))) {
      long start = System.nanoTime();
      NoteChanges changes = compare(one.get(0) + "* c\n1\n", one.get(1) + "* d\n2\n");
      long millis = (System.nanoTime() - start) / 1_000_000;
      assertEquals(one.get(0) + "* c\n1\n", changes.earlierText());
      assertTrue(millis < 10_000, millis + " ms");
    }
  }
}
