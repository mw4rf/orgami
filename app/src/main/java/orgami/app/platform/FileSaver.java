package orgami.app.platform;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.function.Consumer;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/** Asks the user where a new file goes. It writes nothing. */
@FunctionalInterface
public interface FileSaver {
  /**
   * The answer.
   *
   * @param replaces whether a file is there, which the user has agreed to lose
   */
  record Chosen(Path file, boolean replaces) {}

  /**
   * Asks, then gives the answer on the JavaFX Application Thread; nothing if the user gives up.
   *
   * @param title what the file is for
   * @param name what the file is called unless the user changes it
   */
  void choose(Window owner, String title, String name, Consumer<Chosen> chosen);

  /**
   * The dialog of the system, which asks by itself before it returns a file that exists. The path
   * is never changed here, not even to add an extension: the question was about that one. No test
   * may use it: it opens a window that nothing can close.
   */
  FileSaver SYSTEM =
      (owner, title, name, chosen) -> {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.setInitialFileName(name);
        File file = chooser.showSaveDialog(owner);
        if (file != null) {
          Path path = file.toPath();
          chosen.accept(new Chosen(path, Files.exists(path, LinkOption.NOFOLLOW_LINKS)));
        }
      };
}
