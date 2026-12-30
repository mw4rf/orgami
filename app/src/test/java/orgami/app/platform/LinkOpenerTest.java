package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.links.AttachedFile;
import orgami.app.links.WebAddress;
import orgami.app.testing.Systems;
import orgami.engine.preferences.AttachPreferences;

/** What the last check before the system lets through. Nothing is started here. */
class LinkOpenerTest {
  @TempDir private Path directory;
  private final List<URI> opened = new ArrayList<>();
  private final LinkOpener opener =
      LinkOpener.checked(
          opened::add,
          () ->
              new AttachedFile(List.of(directory), new AttachPreferences("data", List.of("html"))));

  static List<URI> refused() {
    return List.of(
        URI.create("file:///etc/hosts"),
        URI.create("mailto:a@example.org?%61ttach=/etc/hosts"),
        URI.create("file://host/etc/hosts"),
        URI.create("shell:ls"),
        URI.create("elisp:(ding)"),
        URI.create("javascript:alert(1)"),
        URI.create("ftp://example.org/"),
        URI.create("tel:123"),
        URI.create("x-apple.systempreferences:x"),
        URI.create("httpx://example.org/"),
        URI.create("example.org/a"),
        URI.create("//example.org/a"),
        URI.create(""),
        // No host.
        URI.create("http:example.org"),
        URI.create("http:/a"),
        URI.create("https:///a"),
        URI.create("http://a_b@c@d/"),
        URI.create("http://example.123/"),
        URI.create("http://good.example@evil.example/"),
        // Not as WebAddress writes them.
        URI.create("HTTP://example.org/"),
        URI.create("http://example.org/\u00e9"),
        URI.create("http://\u00e9.example.org/"),
        URI.create("mailto:\u00e9@example.org"));
  }

  @ParameterizedTest
  @MethodSource("refused")
  void whatWebAddressDoesNotMakeIsRefusedWhoeverAsks(URI address) {
    IllegalArgumentException refusal =
        assertThrows(IllegalArgumentException.class, () -> opener.open(address));
    assertEquals("not an address of the web or of mail", refusal.getMessage());
    assertEquals(List.of(), opened);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://example.org",
        "https://example.org:8080/a%20b?c=d&e=100%#f#g",
        "https://\u00e9.example.org/\u00e9 \t\n(x)|\"<>\\^`{}",
        "HTTPS://Example.org/",
        "http://[::1]/a",
        "mailto:a.b@example.org?subject=A b\u2028c"
      })
  void whateverWebAddressMakesIsHandedOverAsItIs(String text) {
    int colon = text.indexOf(':');
    URI address = WebAddress.of(text.substring(0, colon), text.substring(colon + 1)).orElseThrow();
    opener.open(address);
    assertEquals(List.of(address), opened);
  }

  /** The preferences of this test add an extension. */
  @ParameterizedTest
  @ValueSource(strings = {"\u00e9t\u00e9 100% #1.pdf", "X.PDF", "a.html"})
  void anAllowedFileIsHandedOver(String name) throws IOException {
    Path file = Files.createFile(directory.resolve(name));
    opener.openFile(file);
    assertEquals(List.of(file.toRealPath().toUri()), opened);
  }

  @ParameterizedTest
  @ValueSource(strings = {"a.exe", "a.pdf.exe", "a.fileloc", "a.zip", "a.svg", "a", ".pdf"})
  void anyOtherFileIsRefusedWhoeverAsks(String name) throws IOException {
    assertRefused(Files.createFile(directory.resolve(name)));
  }

  @Test
  void whatIsNoFileOfTheFoldersIsRefusedWhoeverAsks(@TempDir Path elsewhere) throws IOException {
    assertRefused(Files.createDirectory(directory.resolve("a.pdf")));
    assertRefused(directory.resolve("b.pdf"));
    Path outside = Files.createFile(elsewhere.resolve("c.pdf"));
    assertRefused(outside);
    assertRefused(Systems.link(directory.resolve("d.pdf"), outside));
  }

  private void assertRefused(Path file) {
    IllegalArgumentException refusal =
        assertThrows(IllegalArgumentException.class, () -> opener.openFile(file));
    assertEquals("not a file that may be opened", refusal.getMessage());
    assertEquals(List.of(), opened);
  }

  /** An address of Java never holds one as it is; this is what the check relies on. */
  @Test
  void whatIsHandedOverHasNoBlankAndNoControlCharacter() {
    StringBuilder all = new StringBuilder();
    for (int c = 1; c < 0x3100; c++) {
      all.appendCodePoint(c);
    }
    for (String type : List.of("http", "mailto")) {
      String path = type.equals("http") ? "//example.org/" + all : "a" + all;
      URI address = WebAddress.of(type, path).orElseThrow();
      opener.open(address);
      assertFalse(address.toString().chars().anyMatch(c -> c <= ' ' || c >= 0x7f), "a character");
    }
    assertEquals(2, opened.size());
  }
}
