package orgami.orgcore;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;

/** Access to the shared fixtures. Tests report names, offsets and counts, never their content. */
public final class Fixtures {
  public static final String DEMO = "/demo/demo.org";

  private Fixtures() {}

  /** Returns the demo file and every synthetic file, as paths for {@link #bytes}. */
  public static List<String> all() {
    URL directory = Objects.requireNonNull(Fixtures.class.getResource("/synthetic"));
    try (Stream<Path> files = Files.list(Path.of(directory.toURI()))) {
      List<String> synthetic =
          files
              .map(file -> file.getFileName().toString())
              .filter(name -> name.endsWith(".org"))
              .sorted()
              .map(name -> "/synthetic/" + name)
              .toList();
      if (synthetic.isEmpty()) {
        throw new IllegalStateException("no synthetic fixture found");
      }
      return Stream.concat(Stream.of(DEMO), synthetic.stream()).toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  public static byte[] bytes(String path) {
    try (InputStream in = Objects.requireNonNull(Fixtures.class.getResourceAsStream(path), path)) {
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static SourceText source(String path) {
    return switch (Utf8.decode(bytes(path))) {
      case Utf8.Decoded.Valid(SourceText source) -> source;
      case Utf8.Decoded.Invalid(int offset) ->
          throw new IllegalStateException(path + ": invalid UTF-8 at byte " + offset);
    };
  }
}
