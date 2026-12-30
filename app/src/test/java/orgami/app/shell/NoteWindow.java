package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.event.EventType;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.StageStyle;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.editor.EditorControl;
import orgami.app.editor.Motion;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.SidebarModel.Row;
import orgami.app.note.OrgEditor;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;

/** The window with the note editor, on the files of a {@link TestWorkspace}. */
final class NoteWindow implements AutoCloseable {
  private static final String ALL =
      "\n[[view]]\nname = \"All\"\n[[view.block]]\nquery = \"done or not done\"\n";

  final TestWorkspace files;
  final Path file;
  final Session session;
  final Messages messages;
  MainWindow window;
  Workbench workbench;
  final Scene scene;

  /**
   * Opens the window on a file, with a view that lists all of its entries.
   *
   * @param settings preferences; the folder is added if they do not say which one it is
   */
  NoteWindow(TestWorkspace files, String text, String settings) {
    this(files, text.getBytes(StandardCharsets.UTF_8), settings, Messages.Language.ENGLISH);
  }

  NoteWindow(TestWorkspace files, byte[] text, String settings, Messages.Language language) {
    this(files, written(files, text, settings), Messages.load(language));
  }

  /** Opens the window on the files as they are, with preferences that have the view. */
  NoteWindow(TestWorkspace files, Path file, Messages messages) {
    this.files = files;
    this.file = file;
    this.messages = messages;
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
    });
    HeadlessFx.show(window.stage(), 1000, 800);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(
        fx(() ->
            scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell
                        && cell.getItem() instanceof Row row
                        && row.label().equals("All"))
                .findFirst()
                .orElseThrow()));
    HeadlessFx.waitUntil(
        "list",
        () ->
            list().listProperty().get().size() > 0
                && list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private static Path written(TestWorkspace files, byte[] text, String settings) {
    String folder = "\n[workspace]\nroots = [\"" + files.root() + "\"]";
    files.preferences(settings + (settings.contains("[workspace]") ? "" : folder) + ALL);
    return files.write(files.root().resolve("a.org"), text);
  }

  @Override
  public void close() {
    HeadlessFx.run(() -> window.stage().hide());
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

  // --- The window ------------------------------------------------------------

  AgendaListView list() {
    return workbench.list().list();
  }

  static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(NoteWindow::all))
        : Stream.of(node);
  }

  void select(String title) {
    HeadlessFx.run(() -> {
      list().requestFocus();
      assertTrue(list().select(row -> row.plainTitle().equals(title)));
    });
    awaitInspector(title);
  }

  void awaitInspector(String title) {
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

  boolean isEnabled(CommandId id) {
    return fx(() -> !window.commands().get(id).disabled().get());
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

  Optional<Button> button(String key) {
    return fx(() ->
        all(scene.getRoot())
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(button -> messages.text(key).equals(button.getText()) && isInSight(button))
            .findFirst());
  }

  void press(String key) {
    HeadlessFx.waitUntil(
        "button " + key, () -> button(key).filter(button -> !button.isDisabled()).isPresent());
    HeadlessFx.run(button(key).orElseThrow()::fire);
    HeadlessFx.awaitLayout(scene);
  }

  static boolean isInSight(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (!one.isVisible()) {
        return false;
      }
    }
    return true;
  }

  /** Whether a text is in sight, alone or in a longer one. */
  boolean says(String text) {
    return fx(() ->
        all(scene.getRoot())
            .filter(Labeled.class::isInstance)
            .map(Labeled.class::cast)
            .anyMatch(label ->
                label.getText() != null && label.getText().contains(text) && isInSight(label)));
  }

  void awaitSaid(String key, Object... arguments) {
    String text = messages.text(key, arguments);
    HeadlessFx.waitUntil("said: " + key, () -> says(text));
  }

  List<Banner> banners() {
    return fx(() -> window.banners().banners());
  }

  // --- The editor ------------------------------------------------------------

  OrgEditor editor() {
    return workbench.notes().editor();
  }

  EditorControl control() {
    return (EditorControl) fx(() -> workbench.notes().node().lookup(".org-editor"));
  }

  boolean isEditing() {
    return fx(() -> workbench.notes().node().getScene() != null);
  }

  /** Opens an entry with its child entries. */
  void edit(String title) {
    select(title);
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil("editor", this::isEditing);
    HeadlessFx.awaitLayout(scene);
  }

  String text() {
    return fx(() -> editor().text());
  }

  /** Types over a part of the text that is there once. */
  void replace(String before, String after) {
    HeadlessFx.run(() -> {
      String text = editor().text();
      int start = text.indexOf(before);
      assertTrue(start >= 0 && start == text.lastIndexOf(before), "there once");
      EditorControl control = control();
      control.select(
          control.document().pointAt(start), control.document().pointAt(start + before.length()));
      if (after.isEmpty()) {
        control.delete(Motion.CHARACTER_FORWARD);
      } else {
        control.type(after);
      }
    });
  }

  /** Types characters where the caret is, as keys. */
  void typeKeys(String text) {
    HeadlessFx.run(() ->
        text.codePoints()
            .forEach(c -> {
              fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, KeyCode.UNDEFINED, false);
              fire(KeyEvent.KEY_TYPED, Character.toString(c), KeyCode.UNDEFINED, false);
            }));
  }

  void control(KeyCode code) {
    HeadlessFx.run(() -> {
      fire(KeyEvent.KEY_PRESSED, KeyEvent.CHAR_UNDEFINED, code, true);
      fire(KeyEvent.KEY_RELEASED, KeyEvent.CHAR_UNDEFINED, code, true);
    });
  }

  private void fire(EventType<KeyEvent> type, String character, KeyCode code, boolean control) {
    control().fireEvent(new KeyEvent(type, character, "", code, false, control, false, false));
  }

  TextPoint caret() {
    return fx(() -> control().selection().caret());
  }

  void awaitSaved() {
    HeadlessFx.waitUntil("saved", () -> !editor().isModified());
  }

  // --- The files -------------------------------------------------------------

  byte[] bytes() {
    return bytes(file);
  }

  static byte[] bytes(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  void assertFile(String expected) {
    assertArrayEquals(
        expected.getBytes(StandardCharsets.UTF_8),
        bytes(),
        () -> "the file is\n" + files.read(file));
  }

  void awaitFile(String expected) {
    try {
      HeadlessFx.waitUntil("file", () -> files.read(file).equals(expected));
    } catch (AssertionError e) {
      // What the window says may tell why.
      boolean asked = fx(() -> window.sheets().openProperty().get());
      throw new AssertionError(
          e.getMessage()
              + (asked ? ", a sheet is open" : "")
              + ", banners: "
              + banners().stream().map(banner -> banner.tone() + " " + banner.title()).toList(),
          e);
    }
    assertFile(expected);
  }

  /** The number of saves of the editor in the journal. */
  int saves() {
    String all = journal();
    return all.split("edit-body", -1).length - 1;
  }

  private String journal() {
    Path journal = files.data().resolve("journal");
    if (!Files.exists(journal)) {
      return "";
    }
    try (Stream<Path> segments = Files.walk(journal)) {
      StringBuilder text = new StringBuilder();
      segments
          .filter(Files::isRegularFile)
          .forEach(one -> text.append(new String(bytes(one), StandardCharsets.ISO_8859_1)));
      return text.toString();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The number of files in the backups. */
  long backups() {
    Path backups = files.data().resolve("backups");
    if (!Files.exists(backups)) {
      return 0;
    }
    try (Stream<Path> all = Files.walk(backups)) {
      return all.filter(Files::isRegularFile).count();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
