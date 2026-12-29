package orgami.app.platform;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

/** Asks the user for a folder. */
@FunctionalInterface
public interface FolderChooser {
  /**
   * Asks, then gives the answer on the JavaFX Application Thread; nothing if the user gives up.
   *
   * @param title what the folder is for
   * @param start where to begin, if it exists
   */
  void choose(Window owner, String title, Optional<Path> start, Consumer<Path> chosen);

  /** The dialog of the system. No test may use it: it opens a window that nothing can close. */
  FolderChooser SYSTEM =
      (owner, title, start, chosen) -> {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(title);
        start.filter(Files::isDirectory).map(Path::toFile).ifPresent(chooser::setInitialDirectory);
        File folder = chooser.showDialog(owner);
        if (folder != null) {
          chosen.accept(folder.toPath());
        }
      };
}
