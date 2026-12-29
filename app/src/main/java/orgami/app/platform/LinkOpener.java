package orgami.app.platform;

import java.net.URI;
import javafx.application.Application;
import javafx.stage.Stage;
import orgami.app.links.WebAddress;

/**
 * Hands an address over to the application that the system has for it, a browser or a mail program.
 */
@FunctionalInterface
public interface LinkOpener {
  /** Opens an address. */
  void open(URI address);

  /** Opens nothing, as long as the application has set no other one. */
  LinkOpener NONE = _ -> {};

  /**
   * That of the system, the only place that asks it to open something. It trusts no caller: see
   * {@link #checked}. No test may use it, as it starts another program.
   */
  LinkOpener SYSTEM =
      checked(address -> new Host().getHostServices().showDocument(address.toString()));

  /**
   * Returns an opener that hands over to another one what {@link WebAddress} makes, and nothing
   * else.
   *
   * @return throws {@link IllegalArgumentException} for any other address: its caller has a defect
   */
  static LinkOpener checked(LinkOpener inner) {
    return address -> {
      if (!WebAddress.isOne(address)) {
        // Without the address: this message reaches the log.
        throw new IllegalArgumentException("not an address of the web or of mail");
      }
      inner.open(address);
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
