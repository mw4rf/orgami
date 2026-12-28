import io.methvin.watcher.DirectoryWatcher;
import java.nio.file.Path;
import java.util.concurrent.Executors;

/**
 * Mechanism 4: io.methvin:directory-watcher. Compiled only when its jars are given to the run
 * script; see README.md.
 */
final class LibraryDetector implements Detector {
  private final boolean hashing;
  private DirectoryWatcher watcher;

  LibraryDetector(boolean hashing) {
    this.hashing = hashing;
  }

  /** Same command line as {@link Bench}, with the library added to the mechanisms. */
  public static void main(String[] args) throws Exception {
    Bench.LIBRARY.add(() -> new LibraryDetector(true));
    Bench.LIBRARY.add(() -> new LibraryDetector(false));
    Bench.main(args);
  }

  @Override
  public String name() {
    return hashing ? "library" : "library-nohash";
  }

  @Override
  public void start(Path directory, Sink sink) throws Exception {
    watcher =
        DirectoryWatcher.builder()
            .path(directory)
            .fileHashing(hashing)
            .listener(
                event ->
                    sink.event(
                        event.path() == null
                            ? null
                            : directory.relativize(event.path()).toString(),
                        event.eventType().name()))
            .build();
    watcher.watchAsync(
        Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name(name()).factory()));
  }

  @Override
  public void close() throws Exception {
    watcher.close();
  }
}
