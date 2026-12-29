package orgami.app.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import java.util.Locale;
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

  @ParameterizedTest
  @ValueSource(
      strings = {
        "file", "shell", "elisp", "docview", "help", "info", "news", "ftp", "tel", "sms",
        "javascript", "data", "doi", "attachment", "id", "man", "vbscript", "nobody", "", "https:"
      })
  void onlyTheWebAndMailAreHandedOver(String type) {
    for (String one : List.of(type, type.toUpperCase(Locale.ROOT), capital(type))) {
      assertFalse(WebAddress.isOpened(one), one);
      for (String path : List.of("//host/path", "///path", "/path", "a@example.org")) {
        assertEquals(Optional.empty(), WebAddress.of(one, path), one);
      }
    }
  }

  @ParameterizedTest
  @CsvSource({
    "a@example.org?subject=x&body=y%0Az, a@example.org?subject=x&body=y%0Az",
    "'a@example.org,b@example.org?cc=c@example.org&bcc=d@example.org',"
        + "'a@example.org,b@example.org?cc=c@example.org&bcc=d@example.org'",
    "?to=a@example.org, ?to=a@example.org",
    "a@example.org?subject=attach the file, a@example.org?subject=attach%20the%20file",
    "attach=x@example.org, attach=x@example.org",
    "a@example.org?subject=50%&body=%C3%A9, a@example.org?subject=50%25&body=%C3%A9",
  })
  void aMailKeepsItsRecipientsAndItsQuery(String path, String address) {
    assertFalse(WebAddress.attaches("mailto", path));
    assertEquals(Optional.of(URI.create("mailto:" + address)), WebAddress.of("mailto", path));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "a@example.org?attach=/etc/hosts",
        "a@example.org?ATTACH=/etc/hosts",
        "a@example.org?subject=x&Attach=/etc/hosts",
        "a@example.org?subject=x&amp;attach=/etc/hosts",
        "a@example.org?subject=x;attach=/etc/hosts",
        "a@example.org?subject=x?attach=/etc/hosts",
        "a@example.org?attachment=/etc/hosts",
        "a@example.org?%61ttach=/etc/hosts",
        "a@example.org?%41%54%54%41%43%48=/etc/hosts",
        "a@example.org?%2561ttach=/etc/hosts",
        "a@example.org?att%61ch%3D/etc/hosts",
        "a@example.org%3Fattach=/etc/hosts",
        "a@example.org?subject=x%26attach=/etc/hosts",
        "a@example.org? attach =/etc/hosts",
        "a@example.org?%0Aattach=/etc/hosts",
        "a@example.org?att\u200bach=/etc/hosts",
        "?attach=/etc/hosts"
      })
  void aMailThatAttachesAFileIsNoAddress(String path) {
    assertTrue(WebAddress.attaches("MAILTO", path));
    assertEquals(Optional.empty(), WebAddress.of("mailto", path));
    assertFalse(WebAddress.attaches("https", path));
  }

  private static String capital(String type) {
    return type.isEmpty()
        ? type
        : type.substring(0, 1).toUpperCase(Locale.ROOT) + type.substring(1);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "//",
        "///path",
        "//:80/",
        "//@/",
        "//?q",
        "//#f",
        "//./",
        "//.../",
        "// /",
        "//\u00a0/",
        "//a b/",
        "//a\\b/",
        "//good.example\\.evil.example/",
        "//a\tb/",
        "//a\u0000b/",
        "//a\nb/",
        "//a%2eb/",
        "//a:b/",
        "//a_b/",
        "//-a/",
        // The last part of a name starts with a letter.
        "//example.123/",
        "//1.2.3/",
        // A letter that stands for a/c: the host would be another one.
        "//a\u2100.example/",
        "//good.example@evil.example/",
        "//a:b@evil.example/",
        "//@evil.example/",
        "//a@b@evil.example/",
        "//good.example\\@evil.example/",
        "//good.example%2f@evil.example/"
      })
  void whatHasNoClearHostIsNoAddress(String path) {
    assertEquals(Optional.empty(), WebAddress.of("http", path));
    assertEquals(Optional.empty(), WebAddress.of("https", path));
  }

  @Test
  void theHostBehindANameIsTold() {
    assertEquals(
        Optional.of("evil.example"),
        WebAddress.hostAfterName("https", "//good.example:80@evil.example:80/a@b"));
    assertEquals(Optional.empty(), WebAddress.hostAfterName("https", "//good.example/a@b"));
    assertEquals(Optional.empty(), WebAddress.hostAfterName("mailto", "a@example.org"));
    assertEquals(Optional.empty(), WebAddress.hostAfterName("https", "//a@/"));
  }

  @Test
  void aVeryLongAddressIsWhole() {
    String path = "//example.org/" + "a".repeat(100_000);
    assertEquals("https:" + path, WebAddress.of("https", path).orElseThrow().toString());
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
