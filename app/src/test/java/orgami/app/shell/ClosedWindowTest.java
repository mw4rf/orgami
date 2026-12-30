package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;

/**
 * Nothing keeps a window that was closed, with the files that it shows. What waits for the next
 * minute did, and the tests of a minute filled the memory of the run.
 */
@ExtendWith(HeadlessFx.class)
class ClosedWindowTest {
  @TempDir private Path directory;

  @Test
  void aClosedWindowIsForgottenWithAllItsPages() throws Exception {
    WeakReference<Workbench> closed = useAndClose();

    // Far less than the minute for which a clock may wait. The second window takes the place of the
    // first one where JavaFX remembers the last that had the pointer or the focus.
    try (TestWorkspace files = new TestWorkspace(directory.resolve("next"))) {
      EntryWindow next = EntryWindow.demo(files, Messages.load(Messages.Language.ENGLISH), "All");
      assertTrue(HeadlessFx.call(next.window.stage()::isShowing));
      long start = System.nanoTime();
      while (closed.get() != null && System.nanoTime() - start < 10e9) {
        System.gc();
        Thread.sleep(20);
      }
      assertNull(closed.get(), "the closed window is still reachable");
    }
  }

  /** A method of its own: a variable of the test could keep the window. */
  private WeakReference<Workbench> useAndClose() {
    try (TestWorkspace files = new TestWorkspace(directory.resolve("first"))) {
      EntryWindow at = EntryWindow.demo(files, Messages.load(Messages.Language.ENGLISH), "All");
      for (CommandId page :
          List.of(
              CommandId.SHOW_DAY,
              CommandId.SHOW_WEEK,
              CommandId.SHOW_MONTH,
              CommandId.SHOW_YEAR,
              CommandId.SHOW_WEEK)) {
        at.run(page);
      }
      new HeadlessFx().afterEach(null);
      return new WeakReference<>(at.workbench);
    }
  }
}
