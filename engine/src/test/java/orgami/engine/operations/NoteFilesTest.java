package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NewNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.Preferences;
import orgami.store.Refusal.Plain;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/** Notes on real files, through the coordinator. */
class NoteFilesTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 9, 14, 5);
  private static final LocalDate DAY = NOW.toLocalDate();
  private static final String ID = "11111111-1111-4111-8111-000000000001";
  private static final String TEXT =
      ":PROPERTIES:\n:ID:       " + ID + "\n:END:\n#+title: Water the plants\n";

  @TempDir Path directory;

  private Session session(Preferences preferences, Map<String, String> files) {
    return new Session(directory, preferences, files, WritePolicy.ALWAYS);
  }

  private static NoteWriter writer(Preferences preferences) {
    return new NoteWriter(preferences, () -> ID);
  }

  private static WriteResult create(Session session, Operation operation, Path file) {
    return session.coordinator.submit(session.requests(NOW).creating(operation, file)).join();
  }

  @Test
  void aNoteIsWrittenOnce() {
    try (Session session = session(Preferences.DEFAULTS, Map.of("notes/a.org", "* A\n"))) {
      NewNote.Planned note =
          (NewNote.Planned)
              writer(Preferences.DEFAULTS)
                  .note("Water the plants", session.org.resolve("notes"), List.of(), DAY);
      WriteResult.Written written =
          assertInstanceOf(
              WriteResult.Written.class, create(session, note.operation(), note.file()));
      assertEquals(TEXT, Session.read(session.org.resolve("notes/water-the-plants.org")));

      // It stays: plan/SAFETY.md has no undo of a creation.
      WriteResult undone = session.coordinator.undo(written.undo()).join();
      assertInstanceOf(WriteResult.Refused.class, undone);
      assertEquals(TEXT, Session.read(note.file()));
    }
  }

  /** Someone else makes the file between the plan and the write. */
  @Test
  void aFileThatAppearsIsNotOverwritten() throws IOException {
    try (Session session = session(Preferences.DEFAULTS, Map.of("notes/a.org", "* A\n"))) {
      Path folder = session.org.resolve("notes");
      NoteWriter writer = writer(Preferences.DEFAULTS);
      NewNote.Planned note =
          (NewNote.Planned) writer.note("Water the plants", folder, List.of(), DAY);
      Files.writeString(note.file(), "* Mine\n");
      Map<String, String> before = Session.tree(session.home);

      assertEquals(
          new WriteResult.Refused(List.of(Plain.FILE_EXISTS)),
          create(session, note.operation(), note.file()));
      assertEquals(before, Session.tree(session.home));

      List<Path> taken = new ArrayList<>(List.of(note.file()));
      NewNote.Planned next = (NewNote.Planned) writer.note("Water the plants", folder, taken, DAY);
      assertInstanceOf(WriteResult.Written.class, create(session, next.operation(), next.file()));
      assertEquals(TEXT, Session.read(folder.resolve("water-the-plants-2.org")));
      assertEquals("* Mine\n", Session.read(note.file()));
    }
  }

  /**
   * Whatever makes the file, but an archive, whose name is that of Emacs. On Windows the store
   * refuses such a name first, before it looks at the disk: see {@code WindowsLikeTest}.
   */
  @Test
  void aNewFileHasANameForEverySystem() {
    NewEntry entry =
        new NewEntry(
            Optional.empty(),
            Optional.empty(),
            "A",
            List.of(),
            Optional.empty(),
            Optional.empty(),
            List.of(),
            "");
    List<Operation> operations =
        List.of(
            new CreateFile("* A\n"),
            new CreateDay(DAY),
            new CreatePeriod(NotePeriod.WEEK, NotePeriod.WEEK.start(DAY)),
            new CaptureEntry(
                new CaptureEntry.Target.TopLevel(), CaptureEntry.Position.LAST, entry));
    try (Session session = session(Preferences.DEFAULTS, Map.of("a.org", "* A\n"))) {
      Map<String, String> before = Session.tree(session.home);
      for (String name : List.of("con.org", "Aux.b.org")) {
        Path file = session.org.resolve(name);
        for (Operation operation : operations) {
          // The name is enough: nothing is asked of the file.
          assertEquals(
              new orgami.store.Operation.Outcome.Refused(Refusal.NAME_NOT_PORTABLE.key()),
              session.requests(NOW).creating(operation, file).operation().plan(null),
              name + " " + operation.name());
          assertInstanceOf(WriteResult.Refused.class, create(session, operation, file));
        }
      }
      assertEquals(before, Session.tree(session.home));
    }
  }

  @Test
  void noFolderIsCreated() {
    try (Session session = session(Preferences.DEFAULTS, Map.of("a.org", "* A\n"))) {
      Map<String, String> before = Session.tree(session.home);
      DailyNote.Missing daily = missing(session, Preferences.DEFAULTS, WorkspaceIndex.EMPTY);
      assertEquals(
          new WriteResult.Refused(List.of(Plain.DIRECTORY_NOT_FOUND)),
          create(session, daily.operation(), daily.file()));
      assertEquals(before, Session.tree(session.home));
    }
  }

  @Test
  void aFilePerDay() {
    try (Session session = session(Preferences.DEFAULTS, Map.of("journal/x.org", "* A\n"))) {
      DailyNote.Missing daily = missing(session, Preferences.DEFAULTS, WorkspaceIndex.EMPTY);
      assertInstanceOf(WriteResult.Written.class, create(session, daily.operation(), daily.file()));
      assertEquals(
          ":PROPERTIES:\n:ID:       " + ID + "\n:END:\n#+title: 2024-02-09\n",
          Session.read(session.org.resolve("journal/2024-02-09.org")));
    }
  }

  /** As oracle capture-new-file-datetree and datetree-create-crlf. */
  @Test
  void aDateTree() {
    Preferences preferences = orgami.engine.Files.preferences("notes.daily.mode = \"datetree\"\n");
    try (Session session = session(preferences, Map.of("a.org", "* A\n"))) {
      DailyNote.Missing daily = missing(session, preferences, WorkspaceIndex.EMPTY);
      assertInstanceOf(WriteResult.Written.class, create(session, daily.operation(), daily.file()));
      assertEquals(
          "\n* 2024\n** 2024-02 February\n*** 2024-02-09 Friday\n", Session.read(daily.file()));
    }
    String old = "#+title: J\r\n\r\n* 2024\r\n** 2024-02 February\r\n*** 2024-02-08 Thursday\r\nx";
    Path other = directory.resolve("other");
    try (Session session =
        new Session(other, preferences, Map.of("journal.org", old), WritePolicy.ALWAYS)) {
      Path file = session.org.resolve("journal.org");
      DailyNote.Missing daily = missing(session, preferences, index(session, file));
      assertFalse(daily.newFile());
      assertInstanceOf(
          WriteResult.Written.class,
          session
              .coordinator
              .submit(session.requests(NOW).onFile(daily.operation(), daily.file()))
              .join());
      assertEquals(old + "\r\n*** 2024-02-09 Friday\r\n", Session.read(file));
      assertInstanceOf(
          DailyNote.AtHeading.class, daily(session, preferences, index(session, file)));
    }
  }

  private static WorkspaceIndex index(Session session, Path file) {
    return WorkspaceIndex.of(List.of(FileIndex.of(session.displayed(file))));
  }

  private static DailyNote daily(Session session, Preferences preferences, WorkspaceIndex index) {
    return writer(preferences).daily(index, List.of(session.org), DAY).orElseThrow();
  }

  private static DailyNote.Missing missing(
      Session session, Preferences preferences, WorkspaceIndex index) {
    return assertInstanceOf(DailyNote.Missing.class, daily(session, preferences, index));
  }
}
