package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.journal.DayProperties;
import orgami.engine.journal.DayProperties.Change;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.Preferences;
import orgami.store.EntryRef;
import orgami.store.UndoToken;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/** The properties of days on real files, through the coordinator, against the oracle. */
class DayPropertyFilesTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final LocalDate DAY = NOW.toLocalDate();
  private static final String ID = "11111111-1111-4111-8111-000000000001";
  private static final String FILE = "journal/2024-02-29.org";
  private static final String TREE = "journal.org";

  @TempDir Path directory;

  private static Preferences preferences(boolean tree) {
    return orgami.engine.Files.preferences(
        tree ? "notes.daily.mode = \"datetree\"\n" : "notes.file_id = false\n");
  }

  private Session session(Preferences preferences, Map<String, String> files) {
    return new Session(directory, preferences, files, WritePolicy.ALWAYS);
  }

  /** What the window knows: the files as they are now. */
  private static DayProperties properties(Session session) {
    List<FileIndex> files =
        Stream.of(FILE, TREE)
            .map(session.org::resolve)
            .filter(Files::exists)
            .map(file -> FileIndex.of(session.displayed(file)))
            .toList();
    return new DayProperties(
        session.preferences,
        () -> ID,
        NOW,
        DateNames.ENGLISH,
        WorkspaceIndex.of(files),
        List.of(session.org));
  }

  private static UndoToken written(Session session, Change change) {
    var requests = session.requests(NOW);
    WriteRequest request =
        switch (change) {
          case Change.OfFile(Path file, Operation operation) -> requests.onFile(operation, file);
          case Change.InNewFile(Path file, Operation operation) ->
              requests.creating(operation, file);
          case Change.OfHeading(var day, Operation operation) ->
              requests.onEntry(
                  operation,
                  day.file().path(),
                  EntryRef.capture(
                      day.file().document(),
                      day.file().document().allEntries().indexOf(day.entry())));
          case Change.Unneeded _, Change.Refused _ -> throw new AssertionError(change.toString());
        };
    WriteResult result = session.coordinator.submit(request).join();
    return assertInstanceOf(WriteResult.Written.class, result, result::toString).undo();
  }

  private static UndoToken set(Session session, String name, String value) {
    return written(session, properties(session).set(DAY, name, value).orElseThrow());
  }

  private static UndoToken remove(Session session, String name) {
    return written(session, properties(session).remove(DAY, name).orElseThrow());
  }

  private static void undo(Session session, UndoToken token, Path file, String text) {
    assertInstanceOf(WriteResult.Written.class, session.coordinator.undo(token).join(), "undone");
    assertEquals(text, Session.read(file));
  }

  private static OperationCase oracle(String name) {
    return OperationCase.all().get(name);
  }

  private static String input(String name) {
    return oracle(name).files().get(OperationCase.INPUT);
  }

  private static String expected(String name) {
    return oracle(name).expectedFiles("org-defaults").get(OperationCase.INPUT);
  }

  /** Each of these sets A to 1. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "property-file-level-text-only",
        "property-file-level-empty-file",
        "property-file-level-newline-only",
        "property-file-level-no-final-newline",
        "property-file-level-comments-only",
        "property-file-level-comment-then-blank",
        "property-file-level-crlf"
      })
  void aFirstPropertyOfAFile(String name) {
    String before = input(name);
    try (Session session = session(preferences(false), Map.of(FILE, before))) {
      Path file = session.org.resolve(FILE);
      UndoToken token = set(session, "A", "1");
      assertEquals(expected(name), Session.read(file));
      undo(session, token, file, before);
    }
  }

  @Test
  void severalChangesOfAFile() {
    String before = input("property-file-level-several");
    try (Session session = session(preferences(false), Map.of(FILE, before))) {
      Path file = session.org.resolve(FILE);
      set(session, "A", "1");
      set(session, "Effort", "1:00");
      String two = Session.read(file);
      undo(session, set(session, "a", "22"), file, two);
      set(session, "a", "22");
      assertEquals(expected("property-file-level-several"), Session.read(file));
      remove(session, "A");
      String one = Session.read(file);
      undo(session, remove(session, "Effort"), file, one);
      remove(session, "Effort");
      assertEquals(before, Session.read(file));
    }
  }

  @Test
  void aPropertySharesTheDrawerOfTheIdentifier() {
    String with = input("property-file-level-after-id");
    try (Session session = session(preferences(false), Map.of(FILE, with))) {
      Path file = session.org.resolve(FILE);
      set(session, "Effort", "1:00");
      assertEquals(expected("property-file-level-after-id"), Session.read(file));
      remove(session, "Effort");
      assertEquals(with, Session.read(file));
    }
  }

  /** The day is created with its property by one write, which one Undo takes back. */
  @ParameterizedTest
  @ValueSource(strings = {"property-datetree-day-empty-file", "property-datetree-day-blank-lines"})
  void aNewDayInATree(String name) {
    String before = input(name);
    try (Session session = session(preferences(true), Map.of(TREE, before))) {
      Path file = session.org.resolve(TREE);
      UndoToken token = set(session, "A", "1");
      assertEquals(expected(name), Session.read(file));
      undo(session, token, file, before);
    }
  }

  @Test
  void severalChangesOfADayInATree() {
    try (Session session =
        session(preferences(true), Map.of(TREE, input("property-datetree-day")))) {
      Path file = session.org.resolve(TREE);
      set(session, "A", "1");
      set(session, "Effort", "1:00");
      String two = Session.read(file);
      undo(session, set(session, "A", "22"), file, two);
      set(session, "A", "22");
      undo(session, remove(session, "Effort"), file, two.replace(":A:        1", ":A:        22"));
      remove(session, "Effort");
      assertEquals(expected("property-datetree-day"), Session.read(file));
    }
  }

  /**
   * One write makes the file with the property. It stays: the application deletes no Org file, so
   * the undo of a creation is refused (plan/SAFETY.md §8).
   */
  @Test
  void aNewFile() {
    try (Session session =
        session(orgami.engine.Files.preferences(""), Map.of("journal/x.org", "* A\n"))) {
      Path file = session.org.resolve(FILE);
      UndoToken token = set(session, "Effort", "1:00");
      String text =
          expected("property-file-level-after-id").replace("Notes\nText\n", "2024-02-29\n");
      assertEquals(text, Session.read(file));
      assertInstanceOf(WriteResult.Refused.class, session.coordinator.undo(token).join());
      assertEquals(text, Session.read(file));
    }
  }

  @Test
  void aNewTreeFile() {
    try (Session session = session(preferences(true), Map.of("a.org", "* A\n"))) {
      set(session, "A", "1");
      assertEquals(
          expected("property-datetree-day-empty-file"), Session.read(session.org.resolve(TREE)));
    }
  }

  /** Someone else made the day between the look and the write: it gets the property. */
  @Test
  void aDayThatAppearsGetsTheProperty() {
    String day = "* 2024\n** 2024-02 February\n*** 2024-02-29 Thursday\n";
    var operation = new CreateDayWithProperty(DAY, "A", "1");
    assertEquals(
        day + ":PROPERTIES:\n:A:        1\n:END:\nText\n",
        PropertiesTest.after(operation, "", day + "Text\n", 0));
    assertEquals(
        new Outcome.NoChange(),
        PropertiesTest.outcome(operation, "", day + ":PROPERTIES:\n:A: 1\n:END:\n", 0));
  }

  @Test
  void aRefusedPropertyCreatesNoDay() {
    assertEquals(
        new Outcome.Refused(Refusal.INVALID_PROPERTY_VALUE, 0),
        PropertiesTest.outcome(new CreateDayWithProperty(DAY, "Effort", "x"), "", "* a\n", 0));
    assertEquals(
        new Outcome.Refused(Refusal.PROPERTY_IS_STATE, 0),
        PropertiesTest.outcome(new CreateDayWithProperty(DAY, "TODO", "x"), "", "* a\n", 0));
  }
}
