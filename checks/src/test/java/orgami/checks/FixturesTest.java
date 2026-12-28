package orgami.checks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The fixtures keep their exact bytes. Failures show paths and hashes, never content. */
class FixturesTest {
  @ParameterizedTest
  @ValueSource(strings = {"demo.org", "preferences.toml"})
  void demoFileIsIdenticalToItsSource(String name) throws IOException {
    String source = "plan/examples/" + name;
    String copy = "fixtures/demo/" + name;

    assertEquals(sha256(read(source)), sha256(read(copy)), copy + " differs from " + source);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "demo/demo.org",
        "demo/preferences.toml",
        "synthetic/byte-order-mark.org",
        "synthetic/crlf-line-endings.org",
        "synthetic/no-final-newline.org",
      })
  void classPathResourceIsIdenticalToFixture(String path) throws IOException {
    try (InputStream resource = getClass().getResourceAsStream("/" + path)) {
      assertNotNull(resource, "not on the class path: /" + path);
      assertEquals(sha256(read("fixtures/" + path)), sha256(resource.readAllBytes()), path);
    }
  }

  // The three tests below catch a conversion made by git or an editor on the fixture itself, which
  // comparing the fixture with its copy cannot see.

  @Test
  void byteOrderMarkIsPresent() throws IOException {
    byte[] bytes = read("fixtures/synthetic/byte-order-mark.org");

    assertEquals("efbbbf", HexFormat.of().formatHex(bytes, 0, 3));
  }

  @Test
  void everyLineEndsWithCrLf() throws IOException {
    String text = latin1("fixtures/synthetic/crlf-line-endings.org");

    assertTrue(text.endsWith("\r\n"), "no final CR LF");
    String rest = text.replace("\r\n", "");
    assertTrue(rest.indexOf('\r') < 0 && rest.indexOf('\n') < 0, "lone CR or LF");
  }

  @Test
  void finalNewlineIsMissing() throws IOException {
    String text = latin1("fixtures/synthetic/no-final-newline.org");

    assertTrue(text.indexOf('\n') >= 0, "no line break at all");
    assertTrue(text.indexOf('\r') < 0, "unexpected CR");
    assertTrue(!text.endsWith("\n"), "unexpected final newline");
  }

  private static byte[] read(String path) throws IOException {
    return Files.readAllBytes(Repository.root().resolve(Path.of(path)));
  }

  /** One character per byte, so that no byte is lost or merged by decoding. */
  private static String latin1(String path) throws IOException {
    return new String(read(path), StandardCharsets.ISO_8859_1);
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
