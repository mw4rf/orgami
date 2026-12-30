package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.operations.WithIdentifiers.Scope;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.PlanningKeyword;

/** A change with the identifiers that ids.ensure gives, as Emacs gives them after it. */
class WithIdentifiersTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final String DRAWER = ":PROPERTIES:\n:ID:       %s\n:END:\n";

  private static String id(int number) {
    return "11111111-1111-4111-8111-00000000000" + number;
  }

  private static String drawer(int number) {
    return DRAWER.formatted(id(number));
  }

  private static List<String> ids() {
    return IntStream.range(1, 10).mapToObj(WithIdentifiersTest::id).toList();
  }

  @TestFactory
  Stream<DynamicTest> oneWriteHasTheBytesOfTheTwoCommands() {
    List<OperationCase> cases =
        OperationCase.all().values().stream()
            .filter(one -> one.name().startsWith("id-after-"))
            .toList();
    assertEquals(3, cases.size());
    return cases.stream()
        .flatMap(one ->
            one.profiles().stream()
                .map(profile ->
                    DynamicTest.dynamicTest(
                        one + ", " + profile,
                        () ->
                            assertEquals(
                                one.expectedFiles(profile).get(OperationCase.INPUT),
                                written(one, profile)))));
  }

  private static String written(OperationCase one, String profile) {
    Preferences preferences = Profiles.preferences(profile, one.settings());
    OrgFile file = Harness.file(preferences, one.input());
    Step first = one.steps().getFirst();
    Operation change =
        first.command().equals("org-todo")
            ? new SetState(Optional.of(first.text(0)), first.note())
            : schedule();
    int entry = Replay.locate(file, first.target().orElseThrow(), 0);
    return Replay.after(
            new WithIdentifiers(change, Scope.ENTRY, one.steps().getFirst().ids()),
            file,
            entry,
            preferences,
            first.time())
        .text();
  }

  private static Operation schedule() {
    return new SetDate(
        PlanningKeyword.SCHEDULED,
        When.day(new OrgDate(2024, 3, 5)),
        Optional.empty(),
        Optional.empty(),
        new NoteInput.Unasked());
  }

  private static String after(Operation change, Scope scope, String text) {
    return Replay.after(
            new WithIdentifiers(change, scope, ids()),
            Harness.file(Preferences.DEFAULTS, text),
            0,
            Preferences.DEFAULTS,
            NOW)
        .text();
  }

  private static String typed(Scope scope, String before, String after) {
    return after(new ReplaceBody(ReplaceBody.Extent.WHOLE_FILE, before, after), scope, before);
  }

  @Test
  void onlyAHeadingThatIsNewForCertainGetsOne() {
    assertEquals(
        "* A\n* New\n" + drawer(1) + "text\n* B\n",
        typed(Scope.NEW_HEADINGS, "* A\n* B\n", "* A\n* New\ntext\n* B\n"));
    // Renamed, moved, and with another level: none is new.
    for (String now : List.of("* C\n* B\n", "* B\n* A\n", "* A\n** B\n", "* A\nmore\n* B\n")) {
      assertEquals(now, typed(Scope.NEW_HEADINGS, "* A\n* B\n", now));
    }
    // One of the two is the old one under another name, and none can tell which.
    assertEquals("* C\n* D\n", typed(Scope.NEW_HEADINGS, "* A\n", "* C\n* D\n"));
    // Its text tells: the other one is new.
    assertEquals(
        "* C\nown\n* D\n" + drawer(1), typed(Scope.NEW_HEADINGS, "* A\nown\n", "* C\nown\n* D\n"));
  }

  @Test
  void aChangedEntryGetsOneAndItsNeighboursDoNot() {
    String before = "* A\n* B\ntext\n* C\n" + drawer(9) + "text\n";
    assertEquals(
        "* A\n* B\n" + drawer(1) + "other\n* C\n" + drawer(9) + "other\n",
        typed(Scope.CHANGED_ENTRIES, before, before.replace("text", "other")));
    assertEquals("* B\n* A\n", typed(Scope.CHANGED_ENTRIES, "* A\n* B\n", "* B\n* A\n"));
  }

  @ParameterizedTest
  @CsvSource({"nil", "own", "''"})
  void anEntryThatHasOneKeepsIt(String own) {
    String drawer = ":PROPERTIES:\n:ID: " + own + "\n:END:\n";
    String given = own.isEmpty() ? drawer(1) : drawer;
    assertEquals(
        "* A\nSCHEDULED: <2024-03-05 Tue>\n" + given,
        after(schedule(), Scope.ENTRY, "* A\n" + drawer));
  }

  /** The change decides alone. */
  @Test
  void aChangeOfNothingGivesNone() {
    OrgFile file = Harness.file(Preferences.DEFAULTS, "* TODO A\n");
    Outcome outcome =
        new WithIdentifiers(
                new SetState(Optional.of("TODO"), new NoteInput.Unasked()), Scope.ENTRY, ids())
            .plan(new Situation(file, OptionalInt.of(0), Preferences.DEFAULTS, NOW));
    assertInstanceOf(Outcome.NoChange.class, outcome);
  }
}
