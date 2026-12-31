package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChoiceButton;
import orgami.app.i18n.Messages;
import orgami.app.model.InspectorModel;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;

/** The window on the files of a {@link TestWorkspace}, for tests of entries and properties. */
final class EntryWindow {
  private static final Path CASES = Path.of("..", "oracle", "cases");

  /** A view that lists all the entries. */
  static final String ALL =
      "\n[[view]]\nname = \"All\"\n[[view.block]]\nquery = \"done or not done\"\n";

  final TestWorkspace files;
  final Path file;
  final Messages messages;
  final Session session;
  MainWindow window;
  Workbench workbench;
  final Scene scene;

  /** Opens the window on one file. */
  static EntryWindow of(TestWorkspace files, Messages messages, String text, String settings) {
    return of(files, messages, text, settings, "All");
  }

  static EntryWindow of(
      TestWorkspace files, Messages messages, String text, String settings, String view) {
    files.write("a.org", text);
    return on(files, messages, settings, view);
  }

  /** Opens the window on {@code a.org} as it is. */
  static EntryWindow on(TestWorkspace files, Messages messages, String settings) {
    return on(files, messages, settings, "All");
  }

  private static EntryWindow on(
      TestWorkspace files, Messages messages, String settings, String view) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]" + ALL);
    return new EntryWindow(files, messages, files.root().resolve("a.org"), view);
  }

  /** Opens the window on the files as they are, with the preferences as they are. */
  static EntryWindow opened(TestWorkspace files, Messages messages) {
    return new EntryWindow(files, messages, files.root().resolve("a.org"), "All");
  }

  /** Opens the window on the demonstration files with the preferences of the sample. */
  static EntryWindow demo(TestWorkspace files, Messages messages, String view) {
    files.withDemo();
    files.preferences(files.read(files.preferencesFile()) + ALL);
    return new EntryWindow(files, messages, files.demo(), view);
  }

  private EntryWindow(TestWorkspace files, Messages messages, Path file, String view) {
    this.files = files;
    this.messages = messages;
    this.file = file;
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              files.layout.map(InterfacePreferences.DEFAULTS::with).orElse(TestWorkspace.PANES),
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 800);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
    if (fx(() -> !scene.lookup(".sidebar-pane").isVisible())) {
      // Over the page, in some of the layouts. It goes when the view is chosen.
      HeadlessFx.run(() -> window.commands().get(CommandId.TOGGLE_SIDEBAR).run());
      HeadlessFx.awaitLayout(scene);
    }
    SidebarLines.click(scene, view);
    HeadlessFx.waitUntil(
        "list",
        () ->
            list().listProperty().get().size() > 0
                && list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  static String oracle(String name, String part) throws Exception {
    return Files.readString(CASES.resolve(name).resolve(part), StandardCharsets.UTF_8);
  }

  static <T> T fx(Callable<T> question) {
    if (!Platform.isFxApplicationThread()) {
      return HeadlessFx.call(question);
    }
    try {
      return question.call();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  AgendaListView list() {
    return workbench.list().list();
  }

  List<EntryRow> rows() {
    return fx(() ->
        list().listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(EntryRow.class::cast)
            .toList());
  }

  String keyword(String title) {
    return rows().stream()
        .filter(row -> row.plainTitle().equals(title))
        .findFirst()
        .orElseThrow()
        .keyword()
        .map(mark -> mark.word())
        .orElse("");
  }

  void select(String title) {
    HeadlessFx.run(() -> {
      list().requestFocus();
      assertTrue(list().select(row -> row.plainTitle().equals(title)));
    });
    HeadlessFx.waitUntil(
        "inspector",
        () ->
            workbench
                .inspector()
                .model()
                .filter(model -> model.entry().info().title().equals(title))
                .isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  InspectorModel model() {
    return fx(() -> workbench.inspector().model().orElseThrow());
  }

  static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(EntryWindow::all))
        : Stream.of(node);
  }

  /** The sheet that is open. The lists of JavaFX have parts of the same style class. */
  Optional<Node> sheet() {
    return fx(() ->
        scene.getRoot().lookupAll(".sheet").stream()
            .filter(node -> node.lookup(".sheet-title") != null)
            .findFirst());
  }

  /** The nodes in sight, those of the sheet only if there is one. */
  private Stream<Node> inUse() {
    return all(sheet().orElse(scene.getRoot()));
  }

  <T extends Node> Optional<T> look(Class<T> type, String accessibleText) {
    return fx(() ->
        inUse()
            .filter(type::isInstance)
            .map(type::cast)
            .filter(node -> accessibleText.equals(node.getAccessibleText()))
            .findFirst());
  }

  <T extends Node> T find(Class<T> type, String accessibleText) {
    return look(type, accessibleText).orElseThrow(() -> new AssertionError("no " + accessibleText));
  }

  Button button(String text) {
    return fx(() ->
        inUse()
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(node -> text.equals(node.getText()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no button " + text)));
  }

  boolean says(String text) {
    return fx(() ->
        inUse()
            .filter(node -> node instanceof Labeled && isInSight(node))
            .anyMatch(node -> text.equals(((Labeled) node).getText())));
  }

  /** Whether a node is in a window and nothing hides it there; false without one. */
  static boolean isInSight(Node node) {
    if (node == null || node.getScene() == null) {
      return false;
    }
    for (Node one = node; one != null; one = one.getParent()) {
      if (!one.isVisible()) {
        return false;
      }
    }
    return true;
  }

  List<String> choices(String name) {
    return fx(() ->
        find(ChoiceButton.class, name).getItems().stream().map(item -> item.getText()).toList());
  }

  void choose(String name, String choice) {
    HeadlessFx.awaitLayout(scene);
    ChoiceButton button = find(ChoiceButton.class, name);
    HeadlessFx.run(() ->
        button.getItems().stream()
            .filter(item -> item.getText().equals(choice))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no choice " + choice))
            .fire());
    HeadlessFx.awaitLayout(scene);
  }

  /** Types a text in a field, over what is there, and commits it with Enter. */
  void type(String name, String text) {
    write(name, text);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
  }

  void write(String name, String text) {
    HeadlessFx.awaitLayout(scene);
    TextField field = find(TextField.class, name);
    HeadlessFx.run(() -> {
      field.requestFocus();
      field.setText(text);
    });
  }

  void press(Button button) {
    HeadlessFx.run(button::fire);
    HeadlessFx.awaitLayout(scene);
  }

  void run(CommandId id) {
    // In one go: a command that is disabled again does nothing, and says nothing.
    HeadlessFx.waitUntil(
        id + " enabled",
        () -> {
          Command command = window.commands().get(id);
          boolean enabled = !command.disabled().get();
          command.run();
          return enabled;
        });
    HeadlessFx.awaitLayout(scene);
  }

  /** Waits for a text of the file, and for the state that has it. */
  void awaitFile(String text) {
    HeadlessFx.waitUntil("file", () -> files.read(file).equals(text));
    HeadlessFx.waitUntil(
        "undo or redo",
        () ->
            !window.commands().get(CommandId.UNDO).disabled().get()
                || !window.commands().get(CommandId.REDO).disabled().get());
    HeadlessFx.awaitLayout(scene);
  }
}
