package orgami.app.platform;

import java.net.URI;
import javafx.application.Application;
import javafx.stage.Stage;

/**
 * Hands an address over to the application that the system has for it, a browser or a mail program.
 * Whoever calls it has checked the scheme: see {@code orgami.app.links.WebAddress}.
 */
@FunctionalInterface
public interface LinkOpener {
  /** Opens an address. */
  void open(URI address);

  /** Opens nothing, as long as the application has set no other one. */
  LinkOpener NONE = _ -> {};

  /**
   * That of the system, the only place that asks it to open something. No test may use it: it
   * starts another program.
   */
  LinkOpener SYSTEM = address -> new Host().getHostServices().showDocument(address.toString());

  /** JavaFX gives its access to the system to an application only; this one never starts. */
  final class Host extends Application {
    @Override
    public void start(Stage stage) {
      throw new UnsupportedOperationException();
    }
  }
}
