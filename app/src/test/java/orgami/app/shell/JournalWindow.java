package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalPage;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;

/**
 * The window in the Journal layout on the files of a {@link TestWorkspace}, for the tests that walk
 * the whole Journal, and what every file of the folder has to be. It says no text of the
 * demonstration file.
 */
final class JournalWindow {
  final TestWorkspace files;
  final Messages messages;
  Session session;
  MainWindow window;
  Workbench workbench;
  Scene scene;

  /** Every file as it has to be. */
  private final Map<Path, byte[]> expected = new TreeMap<>();

  JournalWindow(TestWorkspace files, Messages messages) {
    this.files = files;
    this.messages = messages;
  }

  void open(double width, double height) {
    expected.putAll(tree());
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
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
      window.stage().setMinWidth(0);
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    awaitPage();
  }

  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
      window = null;
    }
  }

  void resize(double width, double height) {
    HeadlessFx.run(() -> {
      window.stage().setWidth(width);
      window.stage().setHeight(height);
    });
    awaitPage();
  }

  JournalPage page() {
    return workbench.journalView();
  }

  void awaitPage() {
    // What is shown may ask for more, such as the links of a page.
    for (int i = 0; i < 3; i++) {
      HeadlessFx.waitUntil(
          "page", () -> workbench.isComplete() && (!isJournal() || page().under().isReady()));
      HeadlessFx.awaitLayout(scene);
    }
  }

  private boolean isJournal() {
    return page().getScene() != null && EntryWindow.isInSight(page());
  }

  // --- What is done ------------------------------------------------------------

  boolean isEnabled(CommandId id) {
    return fx(() -> !window.commands().get(id).disabled().get());
  }

  void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> isEnabled(id));
    HeadlessFx.run(window.commands().get(id)::run);
    awaitPage();
  }

  void type(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(scene);
    }
  }

  /** Types a text, with the two events that each letter of a real keyboard has. */
  void write(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .mapToObj(Character::toString)
            .forEach(letter -> {
              fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED);
              fire(KeyEvent.KEY_TYPED, letter);
            }));
    HeadlessFx.awaitLayout(scene);
  }

  private void fire(EventType<KeyEvent> type, String letter) {
    Event.fireEvent(
        scene.getFocusOwner(),
        new KeyEvent(type, letter, "", KeyCode.UNDEFINED, false, false, false, false));
  }

  /** Drags a node from its middle, and lets go of it, or holds it. */
  void drag(Node node, Point2D to, boolean release) {
    Point2D from = centre(node);
    mouse(MouseEvent.MOUSE_MOVED, node, from, false);
    mouse(MouseEvent.MOUSE_PRESSED, node, from, true);
    mouse(MouseEvent.MOUSE_DRAGGED, node, from.midpoint(to), true);
    mouse(MouseEvent.MOUSE_DRAGGED, node, to, true);
    if (release) {
      mouse(MouseEvent.MOUSE_RELEASED, node, to, false);
    }
  }

  private void mouse(EventType<MouseEvent> type, Node target, Point2D at, boolean down) {
    HeadlessFx.run(() -> {
      Point2D screen = scene.getRoot().localToScreen(at);
      Event.fireEvent(
          target,
          new MouseEvent(
              type,
              at.getX(),
              at.getY(),
              screen.getX(),
              screen.getY(),
              type == MouseEvent.MOUSE_MOVED ? MouseButton.NONE : MouseButton.PRIMARY,
              type == MouseEvent.MOUSE_MOVED ? 0 : 1,
              false,
              false,
              false,
              false,
              down,
              false,
              false,
              true,
              false,
              type != MouseEvent.MOUSE_DRAGGED,
              new PickResult(target, at.getX(), at.getY())));
    });
    HeadlessFx.awaitLayout(scene);
  }

  static Point2D centre(Node node) {
    return fx(() -> {
      Bounds bounds = node.localToScene(node.getLayoutBounds());
      return new Point2D(bounds.getCenterX(), bounds.getCenterY());
    });
  }

  // --- What is on the disk -------------------------------------------------------

  /** Every file of the folder, whatever its name. */
  private Map<Path, byte[]> tree() {
    Map<Path, byte[]> found = new TreeMap<>();
    try (Stream<Path> all = Files.walk(files.root())) {
      for (Path file : all.filter(Files::isRegularFile).toList()) {
        found.put(file, NoteWindow.bytes(file));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return found;
  }

  String known(Path file) {
    return new String(expected.get(file), StandardCharsets.UTF_8);
  }

  /** A step has given a file this text: waits until the drive and the window have it. */
  void awaitText(Path file, String text) {
    try {
      HeadlessFx.waitUntil(
          file.getFileName() + " written",
          Duration.ofSeconds(20),
          () -> Files.exists(file) && files.read(file).equals(text));
    } catch (AssertionError e) {
      if (file.equals(files.demo()) || !Files.exists(file)) {
        throw e;
      }
      assertEquals(text, files.read(file), e.getMessage());
    }
    TestWorkspace.await(session, state -> has(state, file, text));
    awaitPage();
    expected.put(file, text.getBytes(StandardCharsets.UTF_8));
  }

  private static boolean has(SessionState state, Path file, String text) {
    return state
        .content()
        .outline(file)
        .filter(one -> one.file().document().text().equals(text))
        .isPresent();
  }

  /** No other file has changed, none is new, none is gone, and the window complains of nothing. */
  void assertNothingElse(String step) {
    Map<Path, byte[]> found = tree();
    Set<Path> all = new TreeSet<>(found.keySet());
    all.addAll(expected.keySet());
    for (Path file : all) {
      assertTrue(found.containsKey(file), step + ": gone: " + file.getFileName());
      assertTrue(expected.containsKey(file), step + ": new: " + file.getFileName());
      if (!Arrays.equals(expected.get(file), found.get(file))) {
        if (file.equals(files.demo())) {
          fail(step + ": the demonstration file has changed");
        }
        assertEquals(known(file), new String(found.get(file), StandardCharsets.UTF_8), step);
      }
    }
    assertEquals(
        List.of(),
        fx(() -> window.banners().banners().stream().map(one -> one.title()).toList()),
        step);
    assertFalse(fx(workbench::hasFailed), step);
  }

  // --- What is in sight ------------------------------------------------------------

  Stream<Node> inSight() {
    return EntryWindow.all(scene.getRoot()).filter(EntryWindow::isInSight);
  }

  Stream<Node> inSight(String styleClass) {
    return inSight().filter(node -> node.getStyleClass().contains(styleClass));
  }

  boolean isThere(String styleClass) {
    return fx(() -> inSight(styleClass).findAny().isPresent());
  }

  /** The texts of the nodes in sight that have a style class, from the top. */
  List<String> texts(String styleClass) {
    return fx(() ->
        inSight(styleClass)
            .map(node -> node instanceof Labeled one ? one.getText() : ((Text) node).getText())
            .toList());
  }

  /** Whether a text is drawn in a part of the window. */
  boolean says(Node in, String text) {
    return fx(() ->
        EntryWindow.all(in)
            .filter(EntryWindow::isInSight)
            .anyMatch(node -> node instanceof Text one && one.getText().contains(text)));
  }

  void awaitSaid(Node in, String text) {
    HeadlessFx.waitUntil("says " + text, () -> says(in, text));
    awaitPage();
  }

  /** The node in sight that has a style class and a text or a name with these words. */
  Node node(String styleClass, String words) {
    return fx(() ->
        inSight(styleClass)
            .filter(node -> name(node).contains(words))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no " + styleClass + " " + words)));
  }

  private static String name(Node node) {
    String text =
        switch (node) {
          case Labeled one -> one.getText();
          case Text one -> one.getText();
          default -> "";
        };
    return text + "\n" + node.getAccessibleText();
  }

  Node line(String title) {
    return fx(() ->
        inSight("journal-row")
            .filter(row -> title(row).equals(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no line " + title)));
  }

  static String title(Node row) {
    return ((Text) row.lookup(".journal-row-title")).getText();
  }

  Node titleOf(String title) {
    return fx(() -> line(title).lookup(".journal-row-title"));
  }
}
