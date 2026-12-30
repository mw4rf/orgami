package orgami.app.platform;

import java.net.URI;
import java.nio.file.Path;
import javafx.application.Application;
import javafx.stage.Stage;
import orgami.app.links.AttachedFile;
import orgami.app.links.WebAddress;

/**
 * Hands an address or a file over to the application that the system has for it: a browser, a mail
 * program, or that of the kind of the file.
 */
@FunctionalInterface
public interface LinkOpener {
  /** Opens an address. */
  void open(URI address);

  /** Opens a file, which {@link AttachedFile} has found to be one that starts nothing. */
  default void openFile(Path file) {}

  /** Opens nothing, as long as the application has set no other one. */
  LinkOpener NONE = _ -> {};

  /**
   * That of the system, the only place that asks it to open something. It trusts no caller: see
   * {@link #checked}. No test may use it, as it starts another program.
   */
  LinkOpener SYSTEM =
      checked(address -> new Host().getHostServices().showDocument(address.toString()));

  /**
   * Returns an opener that hands over to another one what {@link WebAddress} makes and what {@link
   * AttachedFile} lets through, and nothing else.
   *
   * @return throws {@link IllegalArgumentException} for any other address: its caller has a defect
   */
  static LinkOpener checked(LinkOpener inner) {
    return new LinkOpener() {
      @Override
      public void open(URI address) {
        if (!WebAddress.isOne(address)) {
          // Without the address: this message reaches the log.
          throw new IllegalArgumentException("not an address of the web or of mail");
        }
        inner.open(address);
      }

      @Override
      public void openFile(Path file) {
        if (!AttachedFile.isDocument(file)) {
          throw new IllegalArgumentException("not a file that may be opened");
        }
        // JavaFX has the same call for both, on every system.
        inner.open(file.toUri());
      }
    };
  }

  /** JavaFX gives its access to the system to an application only; this one never starts. */
  final class Host extends Application {
    @Override
    public void start(Stage stage) {
      throw new UnsupportedOperationException();
    }
  }
}
