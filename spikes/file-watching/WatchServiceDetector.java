import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;

/** Mechanism 2: the JDK WatchService, plain or with the deprecated "high sensitivity" modifier. */
final class WatchServiceDetector implements Detector {
  private final boolean high;
  private WatchService service;

  WatchServiceDetector(boolean high) {
    this.high = high;
  }

  @Override
  public String name() {
    return high ? "watchservice-high" : "watchservice";
  }

  @SuppressWarnings("removal") // The point is to measure what the modifier still does.
  @Override
  public void start(Path directory, Sink sink) throws Exception {
    service = directory.getFileSystem().newWatchService();
    WatchEvent.Kind<?>[] kinds = {
      StandardWatchEventKinds.ENTRY_CREATE,
      StandardWatchEventKinds.ENTRY_MODIFY,
      StandardWatchEventKinds.ENTRY_DELETE
    };
    if (high) {
      directory.register(
          service, kinds, com.sun.nio.file.SensitivityWatchEventModifier.HIGH);
    } else {
      directory.register(service, kinds);
    }
    Thread.ofPlatform().daemon().name(name()).start(() -> loop(sink));
  }

  private void loop(Sink sink) {
    try {
      while (true) {
        WatchKey key = service.take();
        for (WatchEvent<?> event : key.pollEvents()) {
          Object context = event.context();
          sink.event(context == null ? null : context.toString(), event.kind().name());
        }
        if (!key.reset()) {
          sink.event(null, "KEY-INVALID");
        }
      }
    } catch (InterruptedException | ClosedWatchServiceException e) {
      // Closed.
    }
  }

  @Override
  public void close() throws Exception {
    service.close();
  }
}
