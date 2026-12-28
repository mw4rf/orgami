package orgami.checks.samples;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reading files and resources: allowed everywhere but in {@code org-core}. Never executed: the
 * tests read the class file.
 */
final class ReadingSample {
  private ReadingSample() {}

  static long read(Path file) throws IOException {
    try (InputStream stream = Files.newInputStream(file)) {
      return stream.read() + Files.size(file) + Files.readAllBytes(file).length;
    }
  }

  static InputStream resource() {
    return ReadingSample.class.getResourceAsStream("/messages.properties");
  }

  static PrintWriter print(Writer writer) {
    return new PrintWriter(writer);
  }
}
