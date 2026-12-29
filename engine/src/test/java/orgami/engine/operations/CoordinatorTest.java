package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.preferences.Preferences;
import orgami.engine.write.OperationRequests;
import orgami.store.EntryRef;
import orgami.store.PairResult;
import orgami.store.Refusal.ByOperation;
import orgami.store.Refusal.EntryNotResolved;
import orgami.store.UndoToken;
import orgami.store.WriteCoordinator;
import orgami.store.WriteCoordinator.UndoRefusals;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * The operations through the real {@link WriteCoordinator}, on files of a temporary directory: what
 * is on the disk afterwards is what Emacs wrote, and undoing gives the old bytes back.
 */
class CoordinatorTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  @TempDir Path directory;

  private static SetState to(String state) {
    return new SetState(Optional.of(state), new NoteInput.Unasked());
  }

  private static WriteResult refusedBy(String key) {
    return new WriteResult.Refused(List.of(new ByOperation(key)));
  }

  @TestFactory
  Stream<DynamicTest> casesThroughTheCoordinator() {
    List<DynamicTest> tests = new ArrayList<>();
    for (OperationCase one : OperationCase.all().values()) {
      if (OracleReplayTest.isReplayed(one)) {
        for (String profile : one.profiles()) {
          String name = one + ", " + profile;
          tests.add(
              DynamicTest.dynamicTest(name, () -> replays(one, profile, directory.resolve(name))));
        }
      }
    }
    System.out.println("through the coordinator: " + tests.size());
    return tests.stream();
  }

  private static void replays(OperationCase one, String profile, Path place) {
    new CoordinatorReplay(one, profile, OperationRegistry.COMMANDS)
        .replay(place, OracleReplayTest.expected(one, profile));
  }

  private static final String TWO = "* TODO a\nbody\n* TODO b\n";

  /** The store wants the whole file as the write left it, not the changed region only. */
  @Test
  void undoIsRefusedAfterAnyOtherChange() throws IOException {
    try (Session session = Session.of(directory, Preferences.DEFAULTS, TWO)) {
      UndoToken first = session.written(to("DONE"), 0);
      session.written(to("DONE"), 1);
      WriteResult refused = refusedBy(UndoRefusals.CHANGED_SINCE);
      String both = Session.read(session.file);
      assertEquals(refused, session.coordinator.undo(first).join(), "changed by orgami elsewhere");
      Files.writeString(session.file, both.replace("DONE a", "TODO a"));
      String outside = Session.read(session.file);
      assertEquals(refused, session.coordinator.undo(first).join(), "changed by others, there");
      assertEquals(outside, Session.read(session.file));
    }
  }

  /**
   * A carriage return is a character of its line in a file with mixed endings, and would become an
   * ending in all of them; the undo could not bring it back (plan/SAFETY.md §8).
   */
  @Test
  void refusesToRemoveTheLastLineWithAnotherEnding() {
    String text = "* DONE a\r\nCLOSED: [2024-02-29 Thu 14:05]\n* b\r\n";
    Preferences preferences = orgami.engine.Files.preferences("log.done = \"time\"");
    try (Session session = Session.of(directory, preferences, text)) {
      assertEquals(refusedBy("operation.carriage-return"), session.write(to("TODO"), 0));
      assertEquals(text, Session.read(session.file));
    }
  }

  @Test
  void journalHasTheNameOfTheOperation() {
    try (Session session = Session.of(directory, Preferences.DEFAULTS, TWO)) {
      session.written(to("DONE"), 0);
      assertTrue(
          Session.tree(session.application).values().stream()
              .anyMatch(text -> text.contains("set-state")));
    }
  }

  @Test
  void refusalsHaveStableKeys() {
    String text = "* TODO a\nSCHEDULED: <2024-02-29 Thu +1w>\n";
    try (Session session = Session.of(directory, Preferences.DEFAULTS, text)) {
      Map<String, String> before = Session.tree(directory);
      assertEquals(refusedBy("operation.repeating-entry"), session.write(to("DONE"), 0));
      assertEquals(refusedBy("operation.unknown-state"), session.write(to("NONE"), 0));
      assertEquals(before, Session.tree(directory));
    }
  }

  @Test
  void asksBeforeItSubmits() {
    Preferences preferences = orgami.engine.Files.preferences("log.done = \"note\"");
    try (Session session = Session.of(directory, preferences, TWO)) {
      OperationRequests requests = session.requests(NOW);
      OptionalInt entry = OptionalInt.of(0);
      assertEquals(
          Optional.of(Outcome.Question.CLOSING_NOTE),
          requests.question(to("DONE"), session.displayed(), entry));
      assertEquals(refusedBy(OperationRequests.NEEDS_INPUT), session.write(to("DONE"), 0));

      SetState answered = new SetState(Optional.of("DONE"), new NoteInput.Text("why"));
      assertEquals(Optional.empty(), requests.question(answered, session.displayed(), entry));
      session.written(answered, 0);
      assertTrue(Session.read(session.file).contains("  why\n"));
    }
  }

  /** The plan is made on the file as it is, not as it was displayed. */
  @Test
  void plansOnWhatIsOnTheDisk() throws IOException {
    try (Session session = Session.of(directory, Preferences.DEFAULTS, TWO)) {
      WriteRequest second = session.request(to("DONE"), 1, NOW);
      WriteRequest first = session.request(to("DONE"), 0, NOW);
      Files.writeString(session.file, "* new\n" + TWO.replace("body", "other body"));
      assertInstanceOf(WriteResult.Written.class, session.coordinator.submit(second).join());
      assertEquals("* new\n* TODO a\nother body\n* DONE b\n", Session.read(session.file));
      assertEquals(
          new WriteResult.Refused(
              List.of(new EntryNotResolved(EntryRef.Resolution.Failure.CONTENT_CHANGED))),
          session.coordinator.submit(first).join());
    }
  }

  /** An operation may start from an entry and reach the whole file: it still gets the entry. */
  @Test
  void findsTheEntryOfAnOperationOnTheFile() throws IOException {
    String text = "* a [/]\n** DONE b\n";
    try (Session session = Session.of(directory, Preferences.DEFAULTS, text)) {
      WriteRequest request = session.request(new UpdateCookies(true), 1, NOW);
      Files.writeString(session.file, "* a [/]\n** DONE c\n");
      assertEquals(
          refusedBy("operation.entry-not-found"), session.coordinator.submit(request).join());
      session.written(new UpdateCookies(true), 1);
      assertEquals("* a [1/1]\n** DONE c\n", Session.read(session.file));
    }
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new OperationRequests(Preferences.DEFAULTS, Clock.systemUTC())
                .onFile(to("DONE"), directory));
  }

  @Test
  void refusesOtherKeywordsThanTheOnesOfTheReading() {
    try (Session session = Session.of(directory, Preferences.DEFAULTS, TWO)) {
      Preferences others =
          orgami.engine.Files.preferences(
              "[[todo.sequence]]\nactive = [\"TODO\"]\ndone = [\"KILLED\"]\n");
      WriteRequest request =
          new OperationRequests(others, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
              .onEntry(
                  to("KILLED"), session.file, EntryRef.capture(session.displayed().document(), 0));
      assertEquals(
          refusedBy(OperationRequests.SETTINGS_CHANGED),
          session.coordinator.submit(request).join());
    }
  }

  /** The store plans the second change of a pair twice, which must give one text. */
  @Test
  void timeIsReadOncePerRequest() throws IOException {
    Preferences preferences = orgami.engine.Files.preferences("log.done = \"time\"");
    try (Session session = Session.of(directory, preferences, "* TODO a\n")) {
      Path other = session.org.resolve("other.org");
      Files.writeString(other, "* TODO a\n");
      EntryRef entry = EntryRef.capture(session.displayed().document(), 0);
      OperationRequests requests = new OperationRequests(preferences, new Ticking());
      WriteRequest first = requests.onEntry(to("DONE"), session.file, entry);
      WriteRequest second = requests.onEntry(to("DONE"), other, entry);
      PairResult.Done done =
          assertInstanceOf(
              PairResult.Done.class, session.coordinator.submitPair(first, second).join());
      assertEquals("* DONE a\nCLOSED: [2024-02-29 Thu 14:05]\n", Session.read(session.file));
      assertEquals("* DONE a\nCLOSED: [2024-02-29 Thu 14:06]\n", Session.read(other));
      assertInstanceOf(
          PairResult.Done.class,
          session.coordinator.undoPair(done.first().undo(), done.second().undo()).join());
      assertEquals("* TODO a\n", Session.read(session.file));
      assertEquals("* TODO a\n", Session.read(other));
    }
  }

  /** A minute passes each time it is read. */
  private static final class Ticking extends Clock {
    private Instant next = NOW.toInstant(ZoneOffset.UTC);

    @Override
    public Instant instant() {
      Instant now = next;
      next = next.plus(Duration.ofMinutes(1));
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      throw new UnsupportedOperationException();
    }
  }
}
