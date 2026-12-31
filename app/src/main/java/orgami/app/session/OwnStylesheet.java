package orgami.app.session;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Function;

/** The stylesheet of the user, and what its file holds. For one thread. */
final class OwnStylesheet {
  /**
   * What the file has at one moment.
   *
   * @param written how the preferences name it; empty if they name none
   * @param css empty if there is no file, or none that can be read
   */
  record Seen(Optional<String> written, Optional<String> css) {
    /** Describes the size only: the text is the user's. */
    @Override
    public String toString() {
      return "Seen[" + css.map(String::length) + "]";
    }
  }

  private final Function<String, Optional<Path>> places;
  private Seen seen = new Seen(Optional.empty(), Optional.empty());

  /**
   * @param places gives the place of a file that the preferences name
   */
  OwnStylesheet(Function<String, Optional<Path>> places) {
    this.places = places;
  }

  /** What was last read. */
  Seen known() {
    return seen;
  }

  /** Whether the preferences name a stylesheet that nothing is read from. */
  boolean isMissing() {
    return seen.written().isPresent() && seen.css().isEmpty();
  }

  /** Returns what the same file has now, without taking note of it. */
  Seen look() {
    return look(seen.written());
  }

  /** Reads the file that the preferences name. */
  void read(Optional<String> written) {
    seen = look(written);
  }

  private Seen look(Optional<String> written) {
    return new Seen(written, written.flatMap(places).flatMap(OwnStylesheet::css));
  }

  private static Optional<String> css(Path file) {
    if (!Files.isRegularFile(file)) {
      return Optional.empty();
    }
    try {
      return Optional.of(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    } catch (IOException e) {
      return Optional.empty();
    }
  }
}
