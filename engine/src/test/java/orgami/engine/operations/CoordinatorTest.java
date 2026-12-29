package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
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
import java.util.TreeMap;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.operations.OperationCase.Step;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.store.EntryRef;
import orgami.store.GateVerdict;
import orgami.store.PairResult;
import orgami.store.Preview;
import orgami.store.Refusal.ByOperation;
import orgami.store.Refusal.EntryNotResolved;
import orgami.store.Retention;
import orgami.store.UndoToken;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteCoordinator;
import orgami.store.WriteCoordinator.UndoRefusals;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * The operations through the real {@link WriteCoordinator}, on files of a temporary directory: what
 * is on the disk afterwards is what Emacs wrote, and undoing gives the old bytes back.
 */
class CoordinatorTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  @TempDir Path directory;

  /** A session of the application on one file. */
  private static final class Session implements AutoCloseable {
    final Path application;
    final Path org;
    final Path file;
    final Preferences preferences;
    final WriteCoordinator coordinator;

    Session(Path directory, Preferences preferences, String text) {
      this.application = directory.resolve("application");
      this.org = directory.resolve("org");
      this.file = org.resolve("case.org");
      this.preferences = preferences;
      try {
        Files.createDirectories(org);
        Files.writeString(file, text);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      Workspace workspace =
          Workspace.open(
              new WorkspaceSettings(
                  List.of(org), List.of("**/*.org"), List.of(), List.of(), 1 << 20),
              new SettingsReader(preferences)::syntax,
              Runnable::run);
      this.coordinator =
          WriteCoordinator.open(
              workspace, application, new Retention(30, 200), WritePolicy.ALWAYS, Runnable::run);
      assertEquals(Optional.empty(), coordinator.started().join().obstacle());
    }

    OperationRequests requests(LocalDateTime now) {
      return new OperationRequests(
          preferences, Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    }

    OrgFile displayed() {
      return Harness.file(preferences, read(file));
    }

    WriteRequest request(Operation operation, int entry, LocalDateTime now) {
      return requests(now)
          .onEntry(operation, file, EntryRef.capture(displayed().document(), entry));
    }

    WriteResult write(Operation operation, int entry) {
      return coordinator.submit(request(operation, entry, NOW)).join();
    }

    UndoToken written(Operation operation, int entry) {
      WriteResult result = write(operation, entry);
      return assertInstanceOf(WriteResult.Written.class, result, result::toString).undo();
    }

    UndoToken undo(UndoToken write) {
      return assertInstanceOf(WriteResult.Written.class, coordinator.undo(write).join()).undo();
    }

    @Override
    public void close() {
      coordinator.shutDown().join();
    }
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Every file under a directory, with its bytes. */
  private static Map<String, String> tree(Path directory) {
    Map<String, String> files = new TreeMap<>();
    try (Stream<Path> found = Files.walk(directory)) {
      for (Path one : found.toList()) {
        files.put(
            one.toString(),
            Files.isDirectory(one)
                ? ""
                : new String(Files.readAllBytes(one), StandardCharsets.ISO_8859_1));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return files;
  }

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
      if (OperationRegistry.IMPLEMENTED.contains(one.feature())
          && !OperationRegistry.NOT_REPLAYED.containsKey(one.name())) {
        for (String profile : one.profiles()) {
          String name = one + ", " + profile;
          tests.add(DynamicTest.dynamicTest(name, () -> writesUndoesAndRedoes(one, profile, name)));
        }
      }
    }
    System.out.println("through the coordinator: " + tests.size());
    return tests.stream();
  }

  private void writesUndoesAndRedoes(OperationCase one, String profile, String name)
      throws IOException {
    Preferences preferences = Profiles.preferences(profile, one.settings());
    Path place = Files.createDirectory(directory.resolve(name));
    try (Session session = new Session(place, preferences, one.input())) {
      List<byte[]> states = new ArrayList<>(List.of(Files.readAllBytes(session.file)));
      List<UndoToken> writes = new ArrayList<>();
      for (Step step : one.steps()) {
        OrgFile file = session.displayed();
        int entry = step.target().map(title -> Replay.locate(file, title, 0)).orElse(-1);
        Operation operation = OperationRegistry.COMMANDS.get(step.command()).of(step, file, entry);
        WriteRequest request =
            entry < 0
                ? session.requests(step.time()).onFile(operation, session.file)
                : session.request(operation, entry, step.time());
        Map<String, String> before = tree(place);
        Preview preview = session.coordinator.dryRun(request).join();
        assertEquals(before, tree(place), "a dry run writes nothing");
        switch (session.coordinator.submit(request).join()) {
          case WriteResult.Written written -> {
            Preview.Change change = assertInstanceOf(Preview.Change.class, preview);
            assertInstanceOf(GateVerdict.Passed.class, change.verdict());
            assertFalse(change.diff().isEmpty());
            writes.add(written.undo());
            states.add(Files.readAllBytes(session.file));
          }
          case WriteResult.NoChange _ -> {
            assertInstanceOf(Preview.NoChange.class, preview);
            assertEquals(before, tree(place), "nothing to write");
          }
          case WriteResult.Refused(var reasons) -> {
            assertTrue(reasons.stream().allMatch(ByOperation.class::isInstance), "" + reasons);
            assertInstanceOf(Preview.Refused.class, preview);
            assertEquals(before, tree(place), "a refusal writes nothing, not even a backup");
          }
          case WriteResult other -> throw new AssertionError(other.toString());
        }
      }
      assertEquals(OracleReplayTest.expected(one, profile), read(session.file));

      for (int i = writes.size() - 1; i >= 0; i--) {
        writes.set(i, session.undo(writes.get(i)));
        assertArrayEquals(states.get(i), Files.readAllBytes(session.file), "undo");
      }
      for (int i = 0; i < writes.size(); i++) {
        session.undo(writes.get(i));
        assertArrayEquals(states.get(i + 1), Files.readAllBytes(session.file), "redo");
      }
    }
  }

  private static final String TWO = "* TODO a\nbody\n* TODO b\n";

  /** The store wants the whole file as the write left it, not the changed region only. */
  @Test
  void undoIsRefusedAfterAnyOtherChange() throws IOException {
    try (Session session = new Session(directory, Preferences.DEFAULTS, TWO)) {
      UndoToken first = session.written(to("DONE"), 0);
      session.written(to("DONE"), 1);
      WriteResult refused = refusedBy(UndoRefusals.CHANGED_SINCE);
      String both = read(session.file);
      assertEquals(refused, session.coordinator.undo(first).join(), "changed by orgami elsewhere");
      Files.writeString(session.file, both.replace("DONE a", "TODO a"));
      String outside = read(session.file);
      assertEquals(refused, session.coordinator.undo(first).join(), "changed by others, there");
      assertEquals(outside, read(session.file));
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
    try (Session session = new Session(directory, preferences, text)) {
      assertEquals(refusedBy("operation.carriage-return"), session.write(to("TODO"), 0));
      assertEquals(text, read(session.file));
    }
  }

  @Test
  void journalHasTheNameOfTheOperation() {
    try (Session session = new Session(directory, Preferences.DEFAULTS, TWO)) {
      session.written(to("DONE"), 0);
      assertTrue(
          tree(session.application).values().stream().anyMatch(text -> text.contains("set-state")));
    }
  }

  @Test
  void refusalsHaveStableKeys() {
    String text = "* TODO a\nSCHEDULED: <2024-02-29 Thu +1w>\n";
    try (Session session = new Session(directory, Preferences.DEFAULTS, text)) {
      Map<String, String> before = tree(directory);
      assertEquals(refusedBy("operation.repeating-entry"), session.write(to("DONE"), 0));
      assertEquals(refusedBy("operation.unknown-state"), session.write(to("NONE"), 0));
      assertEquals(before, tree(directory));
    }
  }

  @Test
  void asksBeforeItSubmits() {
    Preferences preferences = orgami.engine.Files.preferences("log.done = \"note\"");
    try (Session session = new Session(directory, preferences, TWO)) {
      OperationRequests requests = session.requests(NOW);
      OptionalInt entry = OptionalInt.of(0);
      assertEquals(
          Optional.of(Outcome.Question.CLOSING_NOTE),
          requests.question(to("DONE"), session.displayed(), entry));
      assertEquals(refusedBy(OperationRequests.NEEDS_INPUT), session.write(to("DONE"), 0));

      SetState answered = new SetState(Optional.of("DONE"), new NoteInput.Text("why"));
      assertEquals(Optional.empty(), requests.question(answered, session.displayed(), entry));
      session.written(answered, 0);
      assertTrue(read(session.file).contains("  why\n"));
    }
  }

  /** The plan is made on the file as it is, not as it was displayed. */
  @Test
  void plansOnWhatIsOnTheDisk() throws IOException {
    try (Session session = new Session(directory, Preferences.DEFAULTS, TWO)) {
      WriteRequest second = session.request(to("DONE"), 1, NOW);
      WriteRequest first = session.request(to("DONE"), 0, NOW);
      Files.writeString(session.file, "* new\n" + TWO.replace("body", "other body"));
      assertInstanceOf(WriteResult.Written.class, session.coordinator.submit(second).join());
      assertEquals("* new\n* TODO a\nother body\n* DONE b\n", read(session.file));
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
    try (Session session = new Session(directory, Preferences.DEFAULTS, text)) {
      WriteRequest request = session.request(new UpdateCookies(true), 1, NOW);
      Files.writeString(session.file, "* a [/]\n** DONE c\n");
      assertEquals(
          refusedBy("operation.entry-not-found"), session.coordinator.submit(request).join());
      session.written(new UpdateCookies(true), 1);
      assertEquals("* a [1/1]\n** DONE c\n", read(session.file));
    }
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new OperationRequests(Preferences.DEFAULTS, Clock.systemUTC())
                .onFile(to("DONE"), directory));
  }

  @Test
  void refusesOtherKeywordsThanTheOnesOfTheReading() {
    try (Session session = new Session(directory, Preferences.DEFAULTS, TWO)) {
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
    try (Session session = new Session(directory, preferences, "* TODO a\n")) {
      Path other = session.org.resolve("other.org");
      Files.writeString(other, "* TODO a\n");
      EntryRef entry = EntryRef.capture(session.displayed().document(), 0);
      OperationRequests requests = new OperationRequests(preferences, new Ticking());
      WriteRequest first = requests.onEntry(to("DONE"), session.file, entry);
      WriteRequest second = requests.onEntry(to("DONE"), other, entry);
      PairResult.Done done =
          assertInstanceOf(
              PairResult.Done.class, session.coordinator.submitPair(first, second).join());
      assertEquals("* DONE a\nCLOSED: [2024-02-29 Thu 14:05]\n", read(session.file));
      assertEquals("* DONE a\nCLOSED: [2024-02-29 Thu 14:06]\n", read(other));
      assertInstanceOf(
          PairResult.Done.class,
          session.coordinator.undoPair(done.first().undo(), done.second().undo()).join());
      assertEquals("* TODO a\n", read(session.file));
      assertEquals("* TODO a\n", read(other));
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
