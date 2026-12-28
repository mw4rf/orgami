import java.nio.file.Path;

/** One candidate mechanism. It reports to the sink from whatever thread it uses. */
interface Detector extends AutoCloseable {

  String name();

  /** Returns once changes made from now on can be noticed. */
  void start(Path directory, Sink sink) throws Exception;

  @Override
  void close() throws Exception;

  interface Sink {
    /**
     * @param name path relative to the watched directory, or null when the mechanism does not say
     *     which file changed
     */
    void event(String name, String kind);
  }
}
