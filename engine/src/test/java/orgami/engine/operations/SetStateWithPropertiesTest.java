package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/** One change against the commands of Emacs that it stands for (oracle state-with-properties). */
class SetStateWithPropertiesTest {
  private static final String PREFIX = "state-with-properties-";
  private static final String OTHER_ORDER = "-state-first";
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  private static List<OperationCase> cases() {
    return OperationCase.all().values().stream()
        .filter(one -> one.name().startsWith(PREFIX))
        .toList();
  }

  private static String written(OperationCase one, String profile) {
    Preferences preferences = Profiles.preferences(profile, one.settings());
    OrgFile file = Harness.file(preferences, one.input());
    Step last = one.steps().getFirst();
    List<SetProperty> properties = new ArrayList<>();
    for (Step step : one.steps()) {
      if (step.command().equals("org-set-property")) {
        properties.add(new SetProperty(PropertyHolder.ENTRY, step.text(0), step.text(1)));
      } else {
        last = step;
      }
    }
    int entry = Replay.locate(file, one.steps().getFirst().target().orElseThrow(), 0);
    Operation both =
        new SetStateWithProperties(
            properties, new SetState(Optional.of(last.text(0)), last.note()));
    // Through the gate, as one plan.
    return Replay.after(both, file, entry, preferences, last.time()).text();
  }

  @TestFactory
  Stream<DynamicTest> oneChangeWritesWhatTheCommandsOfEmacsWrite() {
    assertTrue(cases().size() >= 10);
    return cases().stream()
        .filter(one -> !one.name().endsWith(OTHER_ORDER))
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

  /** Why the properties come first: a user who fills them in for a state wants them heeded. */
  @Test
  void theOtherOrderGivesOtherBytes() {
    List<OperationCase> others =
        cases().stream().filter(one -> one.name().endsWith(OTHER_ORDER)).toList();
    assertEquals(2, others.size());
    for (OperationCase one : others) {
      assertFalse(
          one.expectedFiles("org-defaults")
              .get(OperationCase.INPUT)
              .equals(written(one, "org-defaults")),
          one.name());
    }
  }

  private static Outcome outcome(Operation operation, String text) {
    return operation.plan(
        new Situation(
            Harness.file(Preferences.DEFAULTS, text),
            OptionalInt.of(0),
            Preferences.DEFAULTS,
            NOW));
  }

  private static SetProperty property(String key, String value) {
    return new SetProperty(PropertyHolder.ENTRY, key, value);
  }

  private static SetState to(String state) {
    return new SetState(Optional.of(state), new NoteInput.Unasked());
  }

  @Test
  void whatTheStateAsksIsAskedForTheWhole() {
    assertEquals(
        new Outcome.NeedsInput(Outcome.Question.STATE_NOTE),
        outcome(
            new SetStateWithProperties(List.of(property("A", "1")), to("WAIT")),
            "#+TODO: TODO WAIT(w@) | DONE\n* TODO a\n"));
    // A property that is set in the same change already counts.
    assertEquals(
        new Outcome.NeedsInput(Outcome.Question.STATE_NOTE),
        outcome(
            new SetStateWithProperties(List.of(property("LOGGING", "DONE(@)")), to("DONE")),
            "* TODO a\n"));
  }

  @Test
  void oneRefusalRefusesTheWhole() {
    assertEquals(
        new Outcome.Refused(Refusal.INVALID_PROPERTY_NAME, 0),
        outcome(
            new SetStateWithProperties(
                List.of(property("A", "1"), property("b c", "")), to("DONE")),
            "* TODO a\n"));
    assertEquals(
        new Outcome.Refused(Refusal.UNKNOWN_STATE, 0),
        outcome(new SetStateWithProperties(List.of(property("A", "1")), to("NONE")), "* TODO a\n"));
  }

  @Test
  void withoutPropertiesItIsTheChangeOfState() {
    assertEquals(
        outcome(to("DONE"), "* TODO a\n"),
        outcome(new SetStateWithProperties(List.of(), to("DONE")), "* TODO a\n"));
    assertEquals(
        new Outcome.NoChange(),
        outcome(new SetStateWithProperties(List.of(), to("TODO")), "* TODO a\n"));
  }

  @Test
  void aValueThatIsTakenBackChangesNothing() {
    List<SetProperty> twice = List.of(property("A", "1"), property("A", "2"));
    assertEquals(
        new Outcome.NoChange(),
        outcome(
            new SetStateWithProperties(twice, to("TODO")),
            "* TODO a\n:PROPERTIES:\n:A:        2\n:END:\n"));
  }

  @Test
  void itIsForAnEntry() {
    List<SetProperty> ofTheFile = List.of(new SetProperty(PropertyHolder.FILE, "A", "1"));
    assertThrows(
        IllegalArgumentException.class, () -> new SetStateWithProperties(ofTheFile, to("DONE")));
  }
}
