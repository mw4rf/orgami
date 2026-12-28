import java.nio.file.Path;

/** Mechanism 1: compares fingerprints on a timer. */
final class PollingDetector implements Detector {
  private final long intervalMillis;
  private volatile boolean closed;
  private Thread thread;

  PollingDetector(long intervalMillis) {
    this.intervalMillis = intervalMillis;
  }

  @Override
  public String name() {
    return "poll-" + intervalMillis;
  }

  @Override
  public void start(Path directory, Sink sink) {
    Scan scan = new Scan(directory);
    thread =
        Thread.ofPlatform()
            .daemon()
            .name(name())
            .start(
                () -> {
                  while (!closed) {
                    try {
                      Thread.sleep(intervalMillis);
                    } catch (InterruptedException e) {
                      return;
                    }
                    scan.compare(sink);
                  }
                });
  }

  @Override
  public void close() {
    closed = true;
    thread.interrupt();
  }
}
