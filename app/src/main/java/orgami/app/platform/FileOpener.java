package orgami.app.platform;

import java.io.File;
import java.nio.file.Path;
import java.util.function.Consumer;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/** Asks the user for one file that exists. It reads nothing. */
@FunctionalInterface
public interface FileOpener {
  /**
   * Asks, then gives the file on the JavaFX Application Thread; nothing if the user gives up.
   *
   * @param title what the file is for
   */
  void choose(Window owner, String title, Consumer<Path> chosen);

  /** The dialog of the system. No test may use it: it opens a window that nothing can close. */
  FileOpener SYSTEM =
      (owner, title, chosen) -> {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        File file = chooser.showOpenDialog(owner);
        if (file != null) {
          chosen.accept(file.toPath());
        }
      };
}
