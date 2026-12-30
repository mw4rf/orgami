package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executor;
import javafx.geometry.Bounds;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.controls.AgendaListView;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.shell.WindowState.ShownFile;
import orgami.app.shell.WindowState.ShownView;
import orgami.app.testing.HeadlessFx;

/** The line that the user chose last is shown, whenever the files are read again around it. */
@ExtendWith(HeadlessFx.class)
class ClickDuringReloadTest extends FileWindow {
  private static final SidebarItem.Key TODAY = new SidebarItem.View("Today");

  /** Keeps work back until it is let go. */
  private static final class Gate implements Executor {
    private final Executor behind;
    private final List<Runnable> waiting = new ArrayList<>();
    private boolean closed;

    Gate(Executor behind) {
      this.behind = behind;
    }

    @Override
    public synchronized void execute(Runnable task) {
      if (closed) {
        waiting.add(task);
      } else {
        behind.execute(task);
      }
    }

    synchronized void close() {
      closed = true;
    }

    synchronized boolean hasWaiting() {
      return !waiting.isEmpty();
    }

    /** Lets go what waits, and keeps back what comes next. */
    synchronized void letThrough() {
      waiting.forEach(behind::execute);
      waiting.clear();
    }

    synchronized void open() {
      closed = false;
      waiting.forEach(behind::execute);
      waiting.clear();
    }
  }

  /** One for a test: a new one would be at the corner of the screen. */
  private Robot robot;

  private Gate reading;
  private Gate working;

  private void openGated() {
    files.loader = reading = new Gate(files.loader);
    files.work = working = new Gate(files.work);
    open("");
  }

  /** What is kept back would keep the session from closing. */
  @AfterEach
  void letGo() {
    if (reading != null) {
      reading.open();
      working.open();
    }
  }

  private static SidebarItem.Key outline(Path file) {
    return new SidebarItem.OrgFile(file, true);
  }

  /** Another program writes: the numbers of the views change, and lines come above others. */
  private void writeElsewhere() {
    files.write("a.org", "* One :first:\n* Two :second:\n");
    files.write("a-new-one.org", "* New\n");
  }

  private void reload() {
    writeElsewhere();
    files.refresh(window.session, path("a.org"), path("a-new-one.org"));
    awaitReloaded();
  }

  private void awaitReloaded() {
    HeadlessFx.waitUntil("sidebar", () -> has(outline(path("a-new-one.org"))));
    HeadlessFx.awaitLayout(window.scene);
  }

  private ListCell<?> cell(SidebarItem.Key key) {
    return window.scene.getRoot().lookupAll(".sidebar-row").stream()
        .filter(node -> node.isVisible())
        .map(ListCell.class::cast)
        .filter(cell -> cell.getItem() instanceof Row row && row.key().equals(key))
        .findFirst()
        .orElseThrow();
  }

  private void click(SidebarItem.Key key) {
    HeadlessFx.click(window.scene, () -> cell(key));
  }

  private void press(SidebarItem.Key key) {
    HeadlessFx.run(() -> {
      ListCell<?> cell = cell(key);
      Bounds bounds = cell.localToScreen(cell.getLayoutBounds());
      robot = new Robot();
      robot.mouseMove(bounds.getCenterX(), bounds.getCenterY());
      robot.mousePress(MouseButton.PRIMARY);
    });
  }

  private void release() {
    HeadlessFx.run(() -> robot.mouseRelease(MouseButton.PRIMARY));
  }

  private Optional<WindowState.Shown> shown() {
    return NoteWindow.fx(() -> window.window.shownProperty().get());
  }

  private String title() {
    return NoteWindow.fx(() -> ((Labeled) window.scene.lookup(".view-title")).getText());
  }

  /** Waits for the page of the line, with nothing left to do that could take it away. */
  private void assertShows(SidebarItem.Key key) {
    WindowState.Shown wanted =
        key instanceof SidebarItem.OrgFile(Path path, _)
            ? new ShownFile(path)
            : new ShownView("Today");
    HeadlessFx.awaitLayout(window.scene);
    assertEquals(Optional.of(wanted), shown());
    if (wanted instanceof ShownView) {
      assertEquals("Today", title());
      HeadlessFx.waitUntil(
          "list",
          () ->
              NoteWindow.fx(() -> window.list().statusProperty().get())
                  == AgendaListView.Status.READY);
    }
    HeadlessFx.awaitLayout(window.scene);
    assertEquals(Optional.of(wanted), shown());
  }

  private SidebarItem.Key line(boolean isFile) {
    return isFile ? outline(path("a.org")) : TODAY;
  }

  /** What a test must not do: the list gives its cells to other lines. */
  @Test
  void aCellThatWasFoundBeforeShowsAnotherLineAfterwards() {
    openGated();
    ListCell<?> found = NoteWindow.fx(() -> cell(TODAY));
    reload();
    assertNotEquals(
        TODAY, NoteWindow.fx(() -> found.getItem() instanceof Row row ? row.key() : null));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theFilesAreReadWhileTheButtonIsDown(boolean isFile) {
    openGated();
    press(line(isFile));
    reload();
    release();
    assertShows(line(isFile));
  }

  /** The click comes first: neither the files nor the sidebar may bring back the page before. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theFilesAreReadAfterTheClick(boolean isFile) {
    openGated();
    reading.close();
    writeElsewhere();
    window.session.refresh();
    HeadlessFx.waitUntil("reading", reading::hasWaiting);
    click(line(isFile));
    reading.open();
    awaitReloaded();
    assertShows(line(isFile));
  }

  /** The files are there, their sidebar is not: the lines that are clicked are those of before. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theSidebarIsMadeAfterTheClick(boolean isFile) {
    openGated();
    writeElsewhere();
    working.close();
    files.refresh(window.session, path("a.org"), path("a-new-one.org"));
    HeadlessFx.waitUntil("working", working::hasWaiting);
    click(line(isFile));
    working.open();
    awaitReloaded();
    assertShows(line(isFile));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theClickComesLast(boolean isFile) {
    openGated();
    reload();
    click(line(isFile));
    assertShows(line(isFile));
  }

  /** The line has the old name for a moment. */
  @Test
  void theLineOfAFileThatWasJustRenamedLeadsToIt() {
    files.write("free.org", "* Free\n");
    openGated();
    Path old = path("free.org");
    goTo(outline(old));
    HeadlessFx.type(KeyCode.F2);
    // No link leads to it, and so nothing is asked; what is made from the new state waits.
    working.close();
    type(field(), "later");
    HeadlessFx.waitUntil("asked", working::hasWaiting);
    working.letThrough();
    awaitFile("later.org");
    assertTrue(has(outline(old)), "the sidebar is that of before");
    click(outline(old));
    working.open();
    HeadlessFx.waitUntil("sidebar", () -> has(outline(path("later.org"))));
    assertShows(outline(path("later.org")));
  }

  @Test
  void aButtonThatGoesUpOnAnotherLineChoosesNothing() {
    openGated();
    Optional<WindowState.Shown> before = shown();
    press(TODAY);
    HeadlessFx.run(() -> {
      ListCell<?> cell = cell(outline(path("a.org")));
      Bounds bounds = cell.localToScreen(cell.getLayoutBounds());
      robot.mouseMove(bounds.getCenterX(), bounds.getCenterY());
    });
    release();
    HeadlessFx.awaitLayout(window.scene);
    assertEquals(before, shown());
  }
}
