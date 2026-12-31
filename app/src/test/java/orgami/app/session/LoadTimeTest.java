package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.SidebarModel;
import orgami.app.model.SidebarOrders;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.TestWorkspace;
import orgami.engine.notes.Notes;

/** Prints how long it takes to open a workspace; the wait for a state is the only limit. */
@ExtendWith(HeadlessFx.class)
class LoadTimeTest {
  private static final int FILES = 200;
  private static final int ENTRIES = 250;

  @TempDir private Path directory;

  @Test
  void theDemoWorkspace() {
    try (TestWorkspace files = new TestWorkspace(directory).withDemo()) {
      measure(files, "demo");
    }
  }

  @Test
  void aWorkspaceOfTwoHundredFiles() {
    try (TestWorkspace files = new TestWorkspace(directory).withDemo()) {
      String text = SampleAgenda.synthetic(SampleAgenda.preferences(), ENTRIES);
      for (int i = 1; i < FILES; i++) {
        files.write("agenda/f" + i + ".org", text);
      }
      Session session = measure(files, FILES + " files");
      assertEquals(
          FILES, HeadlessFx.call(() -> session.stateProperty().get().content().files().size()));

      Path edited = files.root().resolve("agenda/f7.org");
      files.edit(edited, "Entry 9 with", "Entry 9 is with");
      long start = System.nanoTime();
      SessionState state = files.refresh(session, edited);
      print(FILES + " files", "after a change of one file", start);
      assertEquals(1, state.content().reread().size());
    }
  }

  private static Session measure(TestWorkspace files, String name) {
    Session session = null;
    for (int round = 1; round <= 3; round++) {
      session = files.session(Optional.empty());
      long start = System.nanoTime();
      session.start();
      SessionState state = TestWorkspace.await(session, now -> now.phase() instanceof Ready);
      print(
          name + ", " + state.content().entryCount() + " entries", "opened, round " + round, start);

      start = System.nanoTime();
      SidebarModel.of(
          state,
          FilesOnDisk.look(state, Set.of()),
          SidebarOrders.DEFAULT,
          Notes::title,
          Messages.load(Language.ENGLISH));
      print(name, "sidebar counted", start);
    }
    return session;
  }

  private static void print(String workspace, String what, long start) {
    long millis = (System.nanoTime() - start) / 1_000_000;
    System.out.println("Session: " + workspace + ", " + what + ": " + millis + " ms");
  }
}
