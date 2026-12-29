package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.testing.EventfulSession;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleWords;
import orgami.app.testing.TestWorkspace;

/** Whatever happens in a session, the log holds nothing that the user wrote (AGENTS.md §2). */
@ExtendWith(HeadlessFx.class)
class LogContentTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private EventfulSession eventful;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    eventful = new EventfulSession(files);
  }

  @AfterEach
  void close() {
    files.close();
    eventful.close();
  }

  /** Without these, a session in which nothing happens would pass. */
  private void assertEverythingWasLogged() {
    String log = eventful.file();
    for (String expected :
        List.of(
            "set-title: refused, file untouched: EntryNotResolved NOT_FOUND",
            "set-title: refused, file untouched: ByPolicy test.held",
            "set-property: written, test.open",
            "set-title: given up, another program changed the file",
            "A change could not be prepared: java.lang.IllegalStateException",
            "git cannot be started",
            "synchronisation stopped at STATUS: GIT_NOT_FOUND",
            "untouched: DIRECTORY_NOT_FOUND")) {
      assertTrue(log.contains(expected), () -> "not logged: " + expected);
    }
    assertTrue(eventful.logged().contains("set-title: written"));
  }

  @Test
  void aMarkedWorkspaceLeavesNoMark() {
    eventful.withMarkedWorkspace().run("zqx first", "ZQXDONE");

    assertEverythingWasLogged();
    String log = eventful.logged();
    assertFalse(log.toLowerCase(Locale.ROOT).contains(EventfulSession.MARKER), log);
    assertFalse(log.contains(directory.toString()), log);
  }

  @Test
  void theSecondSampleLeavesNoName() {
    eventful.withSecondSample().run("Hedge trimmer cuts out", "MENDED");

    assertEverythingWasLogged();
    SessionState state = HeadlessFx.call(() -> eventful.session().stateProperty().get());
    Set<String> words = SampleWords.of(state);
    assertTrue(words.size() > 100, () -> words.size() + " words");
    assertEquals(Set.of(), SampleWords.in(eventful.logged(), words));
    assertFalse(eventful.logged().contains(directory.toString()));
  }
}
