package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.history.Against;
import orgami.app.history.PastView;
import orgami.app.history.Sight;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestRepositories;
import orgami.app.testing.TestWorkspace;
import orgami.engine.git.GitEnvironment;
import orgami.engine.git.GitProcess;
import orgami.engine.preferences.InterfacePreferences;

/** The versions of a note on its page, in the layout that a window has at first. */
@ExtendWith(HeadlessFx.class)
class PageHistoryTest {
  /** Invented. */
  private static final String FIRST =
      """
      #+title: House by the lake
      * House by the lake
      ** TODO Visit of the building site
      SCHEDULED: <2026-12-02 Wed 09:30-11:00>
      The scaffold is *up* on the south side.
      *** To check
      - [X] Way to the yard
      - [ ] Height of the rails
      """;

  private static final String SECOND =
      FIRST + "** TODO Choose the tiles\nGrey ones, see [[*To check][the list]].\n";
  private static final String THIRD =
      SECOND.replace("Grey ones", "Blue ones").replace("- [ ] Height", "- [X] Height");
  private static final String NOW = THIRD.replace("TODO Choose", "DONE Choose");

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private TestRepositories repositories;
  private Path house;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = LocalDate.of(2026, 12, 13);
    files.clock = new SettableClock("2026-12-13T09:40:00", ZoneOffset.UTC);
    repositories = new TestRepositories(directory, files.root(), "* Nothing\n");
    house = files.root().resolve("notes/house.org");
    commit(FIRST, "Test", "2026-12-02T18:05:00Z");
    commit(SECOND, "Ada Verne", "2026-12-11T08:12:00Z");
    commit(THIRD, "Test", "2026-12-12T14:32:00Z");
    commit(NOW, "Test", "2026-12-12T16:01:00Z");
    files.history =
        where -> new GitProcess(repositories.starter(), where, GitEnvironment.inherited());
  }

  private void commit(String text, String author, String date) {
    files.write("notes/house.org", text);
    repositories.git(files.root(), "add", "notes/house.org");
    repositories.git(
        files.root(),
        "-c",
        "user.name=" + author,
        "commit",
        "--quiet",
        "--date=" + date,
        "-m",
        "change");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  private void open(double width) {
    files.preferences(
        "[notes]\nfile_id = false\nroots = [\"notes\"]\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, _) -> {},
              new FakeSystemCalendar(),
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, 700);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> workbench.openFile(house));
    HeadlessFx.awaitLayout(scene);
  }

  private static <T> T fx(Callable<T> question) {
    return NoteWindow.fx(question);
  }

  private PastView past() {
    return workbench.notes().past();
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void showHistory(int count) {
    run(CommandId.SHOW_HISTORY);
    HeadlessFx.waitUntil("bar", () -> past().isShowing());
    HeadlessFx.waitUntil(
        "versions", () -> past().versions().size() == count && !past().loadingProperty().get());
    settle();
  }

  private void settle() {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
  }

  private void go(int index) {
    HeadlessFx.run(() ->
        past()
            .open(
                house,
                past().versions().get(index).id(),
                new Sight.Nothing(),
                new Against.Before()));
    HeadlessFx.waitUntil(
        "version",
        () ->
            past().shownProperty().get().filter(past().versions().get(index)::equals).isPresent());
    settle();
  }

  private void awaitChanges() {
    HeadlessFx.waitUntil(
        "changes",
        () ->
            past().node().lookup(".time-changes") instanceof javafx.scene.control.Label label
                && !label.getText().isEmpty());
    settle();
  }

  @Test
  void thePageOfAVersionIsReadAndNotWritten() {
    open(1000);
    showHistory(4);
    go(2);
    assertTrue(fx(() -> past().reader().isOnPage()));
    assertEquals(SECOND, fx(() -> past().reader().text()));
    Node box =
        fx(() ->
            past().reader().node().lookupAll(".page-box").stream()
                .filter(node -> NoteWindow.isInSight(node))
                .findFirst()
                .orElseThrow());
    HeadlessFx.click(box);
    settle();
    assertEquals(SECOND, fx(() -> past().reader().text()));
    HeadlessFx.type(KeyCode.X);
    settle();
    assertEquals(SECOND, fx(() -> past().reader().text()));
    assertEquals(NOW, files.read(house));
    HeadlessFx.run(past()::backToNow);
    assertEquals(NOW, fx(() -> workbench.notes().editor().text()));
    assertFalse(workbench.notes().isBusy());
  }

  /** The same from the test of the page: leaving the text saves it, a visit does not. */
  @Test
  void theFocusLeavesThePastWithoutASave() {
    open(1000);
    showHistory(4);
    HeadlessFx.run(() -> {
      workbench.notes().editor().requestFocus();
      workbench.notes().editor().moveToEnd();
    });
    HeadlessFx.run(() ->
        ((orgami.app.editor.EditorControl) workbench.notes().editor().node().lookup(".org-editor"))
            .type("More.\n"));
    go(1);
    HeadlessFx.run(() -> past().reader().requestFocus());
    settle();
    HeadlessFx.run(() ->
        scene.getRoot().lookupAll(".button").stream()
            .filter(NoteWindow::isInSight)
            .filter(node -> node.isFocusTraversable() && !isIn(past().node(), node))
            .findFirst()
            .orElseThrow()
            .requestFocus());
    HeadlessFx.run(workbench.notes()::leaveWindow);
    HeadlessFx.run(workbench.notes()::saveByItself);
    settle();
    assertFalse(workbench.notes().isBusy());
    assertEquals(NOW, files.read(house));
    HeadlessFx.run(past()::backToNow);
    assertTrue(fx(() -> workbench.notes().editor().text()).contains("More."));
    // As after the last change, by itself.
    HeadlessFx.waitUntil("saved", () -> files.read(house).contains("More."));
  }

  private static boolean isIn(Node parent, Node node) {
    for (Node at = node; at != null; at = at.getParent()) {
      if (at == parent) {
        return true;
      }
    }
    return false;
  }

  // --- Looks ---------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(Language.class)
  void images(Language language) {
    messages = Messages.load(language);
    for (int width : new int[] {1000, 760}) {
      String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
      open(width);
      showHistory(4);
      awaitChanges();
      Snapshots.save("history-now" + end, scene);
      go(2);
      awaitChanges();
      Snapshots.save("history-past" + end, scene);
      HeadlessFx.run(window.stage()::hide);
    }
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void imagesWithoutVersions(Language language) {
    messages = Messages.load(language);
    for (int width : new int[] {1000, 760}) {
      String end = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
      CountDownLatch held = new CountDownLatch(1);
      files.history =
          where ->
              new GitProcess(
                  _ -> {
                    try {
                      held.await();
                    } catch (InterruptedException e) {
                      throw new IOException(e);
                    }
                    throw new IOException("no git in this test");
                  },
                  where,
                  GitEnvironment.inherited());
      open(width);
      run(CommandId.SHOW_HISTORY);
      HeadlessFx.waitUntil("bar", () -> past().isShowing());
      settle();
      assertTrue(fx(() -> past().loadingProperty().get()));
      Snapshots.save("history-loading" + end, scene);
      held.countDown();
      HeadlessFx.waitUntil("read", () -> !past().loadingProperty().get());
      settle();
      Snapshots.save("history-empty" + end, scene);
      HeadlessFx.run(window.stage()::hide);
      assertFalse(fx(() -> past().isShowing()), "nothing is read for a window that is gone");
    }
  }

  @Test
  void theBarHasItsNamesItsKeysAndItsContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open(1000);
    showHistory(4);
    awaitChanges();
    audit(audit, "history at now");
    go(2);
    awaitChanges();
    audit(audit, "history in the past");
    assertEquals(
        AccessibleRole.LIST_VIEW,
        fx(() -> past().node().lookup(".version-strip").getAccessibleRole()));
    AccessibilityBaseline.check("history", audit);
  }

  private void audit(AccessibilityAudit audit, String page) {
    HeadlessFx.run(() -> {
      audit.readNames(page, past().node());
      audit.readSizes(page, past().node());
    });
    audit.measure(page, scene, scene::getRoot);
    audit.walk(page, scene, scene::getRoot);
  }

  /** The languages and the size of the window that the plan asks for are both in the images. */
  @Test
  void aNarrowWindowHasTheWholeBar() {
    open(760);
    showHistory(4);
    go(2);
    awaitChanges();
    for (String type : List.of(".version-strip", ".time-read-only", ".time-when")) {
      assertTrue(
          fx(() -> {
            var bounds =
                past()
                    .node()
                    .lookup(type)
                    .localToScene(past().node().lookup(type).getLayoutBounds());
            return bounds.getMinX() >= 0 && bounds.getMaxX() <= scene.getWidth();
          }),
          type);
    }
  }
}
