package orgami.app.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import javafx.application.Platform;
import orgami.engine.sync.SyncResult.Arrival;

/**
 * What the exchanges of a session brought, from the thread of git to the window. Each is given
 * once: to the window, or to whoever asks for the rest when there is no window any more.
 */
final class Arrivals {
  private final Queue<Arrival> waiting = new ConcurrentLinkedQueue<>();

  /** For the JavaFX Application Thread; null as long as nobody wants them. */
  private Consumer<Arrival> receiver;

  /** Keeps some until they are given. From any thread. */
  void add(List<Arrival> more) {
    waiting.addAll(more);
  }

  /** Has the window told of those that wait. From any thread. */
  void tell() {
    if (!waiting.isEmpty()) {
      Platform.runLater(this::give);
    }
  }

  /** Gives them to someone from now on, those that wait included. On the JavaFX thread. */
  void to(Consumer<Arrival> now) {
    receiver = now;
    give();
  }

  private void give() {
    if (receiver != null) {
      take().forEach(receiver);
    }
  }

  /** Those that were not given, in order; they are given by that. From any thread. */
  List<Arrival> take() {
    List<Arrival> all = new ArrayList<>();
    for (Arrival next = waiting.poll(); next != null; next = waiting.poll()) {
      all.add(next);
    }
    return all;
  }
}
