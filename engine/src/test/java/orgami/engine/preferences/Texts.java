package orgami.engine.preferences;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** The texts the tests read. */
final class Texts {
  /** The complete sample of plan/examples. */
  static final String SAMPLE = "/demo/preferences.toml";

  static final String CONFIG_DOCUMENT = "config-document.toml";
  static final String EVERY_KEY = "every-key.toml";

  private Texts() {}

  static byte[] bytes(String resource) {
    try (InputStream stream = Texts.class.getResourceAsStream(resource)) {
      return stream.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static String text(String resource) {
    return new String(bytes(resource), StandardCharsets.UTF_8);
  }
}
