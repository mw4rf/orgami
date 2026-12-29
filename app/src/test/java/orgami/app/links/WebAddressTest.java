package orgami.app.links;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class WebAddressTest {
  @ParameterizedTest
  @CsvSource({
    "https, //example.org, https://example.org",
    "HTTP, //example.org:8080/a?b=c, http://example.org:8080/a?b=c",
    "https, //me@example.org/, https://me@example.org/",
    "https, //[::1]:80/x, https://[::1]:80/x",
    "https, //café.example/é#a#b, https://xn--caf-dma.example/%C3%A9#a%23b",
    "https, //example.org/%41%zz[1], https://example.org/%41%25zz%5B1%5D",
    "mailto, a@example.org?subject=x y, mailto:a@example.org?subject=x%20y",
  })
  void anAddressIsWrittenAsTheSystemReadsIt(String type, String path, String address) {
    assertEquals(Optional.of(URI.create(address)), WebAddress.of(type, path));
  }

  @ParameterizedTest
  @CsvSource({
    "file, ///etc/hosts",
    "shell, ls",
    "javascript, alert(1)",
    "https, example.org",
    "https, ///x",
    "https, ''",
    "mailto, ' '",
    "ftp, //example.org",
  })
  void nothingElseIsAnAddress(String type, String path) {
    assertEquals(Optional.empty(), WebAddress.of(type, path));
  }

  @Test
  void anAddressIsAloneInAText() {
    assertEquals(Optional.of("https://a.org/x"), WebAddress.alone(" https://a.org/x\n"));
    assertEquals(Optional.of("mailto:a@b.org"), WebAddress.alone("mailto:a@b.org"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "https://", "https://a.org b", "a.org", "file:///x", "see https://a.org"})
  void anyOtherTextIsNotOne(String text) {
    assertEquals(Optional.empty(), WebAddress.alone(text));
  }
}
