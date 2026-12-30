package orgami.app.shell;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;

/** A window on a few files with links between them, and what the tests of their commands ask it. */
abstract class FileWindow {
  static final String TITLED = "#+title: Tall trees\n[[file:../a.org][the list]]\n";

  /** Keeps work back until it is let go. */
  static final class Gate implements Executor {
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

  @TempDir private Path directory;
  TestWorkspace files;
  NoteWindow window;

  @BeforeEach
  void prepare() throws IOException {
    files = new TestWorkspace(directory);
    files.write("notes/tall-trees.org", TITLED);
    files.write("notes/ash.org", "#+title: Ash and its wood\nSee [[file:tall-trees.org]].\n");
    files.write("work/plan.org", "* Plan\n[[file:../notes/tall-trees.org::*Leaves][leaves]]\n");
    files.write("old.org_archive", "* Old\n[[file:notes/tall-trees.org]]\n");
    Files.createDirectories(path("empty"));
  }

  @AfterEach
  void close() {
    if (window != null) {
      window.close();
    }
    files.close();
  }

  void open(String settings) {
    window = new NoteWindow(files, "* One\n[[file:notes/ash.org]]\n", settings);
  }

  Path path(String name) {
    return files.root().resolve(name);
  }

  /** Every file of the workspace with its text, by its path with slashes. */
  Map<String, String> tree() {
    Map<String, String> tree = new TreeMap<>();
    try {
      Files.walkFileTree(
          files.root(),
          new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path folder, BasicFileAttributes attributes) {
              tree.put(name(folder), "");
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                throws IOException {
              if (!isTemporary(file)) {
                tree.put(name(file), Files.readString(file));
              }
              return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException e) throws IOException {
              if (isTemporary(file)) {
                return FileVisitResult.CONTINUE;
              }
              throw e;
            }
          });
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return tree;
  }

  private String name(Path file) {
    return files.root().relativize(file).toString().replace('\\', '/');
  }

  /** Whether this is the file of a write that is under way, which may be gone in a moment. */
  private static boolean isTemporary(Path file) {
    String name = file.getFileName().toString();
    return name.startsWith(".orgami-") && name.endsWith(".tmp");
  }

  /** An undo gives the file its name back first, then the links. */
  void awaitTree(Map<String, String> wanted) {
    HeadlessFx.waitUntil("files as before", () -> tree().equals(wanted));
  }

  ListView<?> lines() {
    return (ListView<?>) NoteWindow.fx(() -> window.scene.lookup(".sidebar-list"));
  }

  boolean has(SidebarItem.Key key) {
    return NoteWindow.fx(
        () -> window.workbench.sidebar().rows().stream().map(Row::key).anyMatch(key::equals));
  }

  /** Puts the cursor and the keyboard on a line of the sidebar, which shows nothing. */
  void goTo(SidebarItem.Key key) {
    HeadlessFx.waitUntil("line", () -> has(key));
    HeadlessFx.run(() -> {
      ListView<?> list = lines();
      list.requestFocus();
      int index = window.workbench.sidebar().rows().stream().map(Row::key).toList().indexOf(key);
      list.getSelectionModel().select(index);
      list.scrollTo(index);
    });
    HeadlessFx.awaitLayout(window.scene);
  }

  Optional<SidebarItem.Key> current() {
    return NoteWindow.fx(() -> window.workbench.sidebar().currentProperty().get());
  }

  static SidebarItem.Key folder(Path path) {
    return new SidebarItem.Directory(path);
  }

  static SidebarItem.Key note(Path path) {
    return new SidebarItem.Note(path);
  }

  TextField field() {
    return NoteWindow.fx(() -> window.workbench.sidebar().renaming().orElseThrow());
  }

  String problem() {
    return NoteWindow.fx(() -> window.workbench.sidebar().renamingProblem());
  }

  boolean isRenaming() {
    return NoteWindow.fx(() -> window.workbench.sidebar().renaming().isPresent());
  }

  void type(TextField field, String text) {
    HeadlessFx.run(() -> field.replaceText(field.getSelection(), text));
    HeadlessFx.type(KeyCode.ENTER);
  }

  <T extends Node> T sheet(Class<T> kind) {
    HeadlessFx.waitUntil(kind.getSimpleName(), () -> find(kind).isPresent());
    HeadlessFx.awaitLayout(window.scene);
    return find(kind).orElseThrow();
  }

  <T extends Node> Optional<T> find(Class<T> kind) {
    return NoteWindow.fx(() ->
        NoteWindow.all(window.scene.getRoot())
            .filter(kind::isInstance)
            .map(kind::cast)
            .findFirst());
  }

  void awaitFile(String name) {
    HeadlessFx.waitUntil(
        name,
        () ->
            NoteWindow.fx(() ->
                window.session.stateProperty().get().content().files().containsKey(path(name))));
    HeadlessFx.awaitLayout(window.scene);
  }

  String reason(CommandId id) {
    return NoteWindow.fx(() -> window.window.commands().get(id).disabledReason().orElse(""));
  }
}
