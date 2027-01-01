package orgami.engine.calendars;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.engine.calendars.Address.Reading;
import orgami.engine.calendars.Address.Refusal;
import orgami.store.Fingerprint;

class AddressTest {
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          https://example.org/a.ics            | https://example.org/a.ics
          webcal://example.org/a.ics           | https://example.org/a.ics
          webcals://example.org/a.ics          | https://example.org/a.ics
          WebCal://Example.ORG/A.ics           | https://example.org/A.ics
          '  https://example.org/a.ics  '      | https://example.org/a.ics
          https://example.org                  | https://example.org/
          https://example.org:443/a            | https://example.org/a
          https://example.org:8443/a           | https://example.org:8443/a
          https://example.org:80/a             | https://example.org:80/a
          https://example.org/a%40b/c?k=%20d&e | https://example.org/a%40b/c?k=%20d&e
          https://example.org/été              | https://example.org/%C3%A9t%C3%A9
          http://example.org:80/a              | http://example.org/a
          http://[::1]:8080/a                  | http://[::1]:8080/a
          https://été.example.org/a?b=é        | https://xn--t-9fab.example.org/a?b=%C3%A9
          webcal://ÉTÉ.example.org:8443/a      | https://xn--t-9fab.example.org:8443/a
          https://été.example.org:443          | https://xn--t-9fab.example.org/
          https://été.example.org:/a           | https://xn--t-9fab.example.org/a
          """)
  void readsAndNormalises(String text, String normalised) {
    assertEquals(normalised, accepted(text, true).uri().toString());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          ''                                | NOT_WHOLE
          marked                            | NOT_WHOLE
          example.org/marked.ics            | NOT_WHOLE
          /marked.ics                       | NOT_WHOLE
          //example.org/marked.ics          | NOT_WHOLE
          https://example.org/marked word   | NOT_WHOLE
          https://example.org/marked%zz     | NOT_WHOLE
          https://example.org:99999/marked  | NOT_WHOLE
          ftp://example.org/marked.ics      | OTHER_SCHEME
          file:///marked.ics                | OTHER_SCHEME
          mailto:marked@example.org         | OTHER_SCHEME
          http://example.org/marked.ics     | HTTP_NOT_ALLOWED
          https:marked.ics                  | NO_HOST
          https:///marked.ics               | NO_HOST
          https://a_b/marked.ics            | NO_HOST
          https://été_marked/a              | NO_HOST
          https://été%C3%A9/marked          | NO_HOST
          https://marked℀é.example.org/a    | NO_HOST
          https://[é::1]/marked             | NOT_WHOLE
          https://été.example.org:0/marked  | NOT_WHOLE
          ftp://été.example.org/marked      | OTHER_SCHEME
          http://été.example.org/marked     | HTTP_NOT_ALLOWED
          https://ma^rked:w@example.org/a   | USER_INFO
          https://marked@été.example.org/a  | USER_INFO
          https://été.example.org/a#marked  | FRAGMENT
          https://marked@example.org/a      | USER_INFO
          https://marked:word@example.org/a | USER_INFO
          https://marked:word@a_b/a         | USER_INFO
          webcal://marked:@example.org/a    | USER_INFO
          https://example.org/a#marked      | FRAGMENT
          https://example.org/a#            | FRAGMENT
          """)
  void refuses(String text, Refusal reason) {
    Reading reading = Address.read(text, false);

    assertEquals(new Reading.Refused(reason), reading);
    assertFalse(reading.toString().contains("marked"));
  }

  @Test
  void refusesOnlyTheSchemeOfHttpWhenItIsAllowed() {
    assertEquals(
        new Reading.Refused(Refusal.USER_INFO), Address.read("http://a:b@example.org/", true));
    assertEquals(new Reading.Refused(Refusal.OTHER_SCHEME), Address.read("ftp://a.test/", true));
  }

  @Test
  void isNamedByTheHashOfTheNormalisedAddress() {
    Address address = accepted("webcal://Example.org/marked.ics?key=marked", false);

    String hash = Fingerprint.of("https://example.org/marked.ics?key=marked".getBytes()).sha256();
    assertEquals(hash.substring(0, 12), address.key());
    assertEquals(address.key(), address.toString());
    assertEquals(address.key(), address.forLog().toString());
    assertEquals("example.org", address.host());
    assertFalse(new Reading.Accepted(address).toString().contains("marked"));
  }

  @Test
  void isEqualToTheSameAddressWrittenOtherwise() {
    Address address = accepted("webcal://Example.org:443", false);

    assertEquals(accepted("https://example.org/", false), address);
    assertEquals(accepted("https://example.org/", false).hashCode(), address.hashCode());
    assertNotEquals(accepted("http://example.org/", true), address);
    assertNotEquals(
        accepted("https://example.org/A", false), accepted("https://example.org/a", false));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          https://example.org/a/b | c                       | https://example.org/a/c
          https://example.org/a/b | /c?d=e#f                | https://example.org/c?d=e
          https://example.org/a/b | //other.test/c          | https://other.test/c
          https://example.org/a/b | webcal://other.test/c   | https://other.test/c
          http://example.org/a/b  | http://other.test/c     | http://other.test/c
          http://example.org/a/b  | https://other.test/c    | https://other.test/c
          """)
  void followsARedirect(String from, String location, String to) {
    assertEquals(
        new Reading.Accepted(accepted(to, true)), accepted(from, true).redirected(location));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          https://example.org/a | http://example.org/a      | HTTP_NOT_ALLOWED
          https://example.org/a | HTTP://other.test/        | HTTP_NOT_ALLOWED
          https://example.org/a | ftp://other.test/         | OTHER_SCHEME
          http://example.org/a  | file:///etc/hosts         | OTHER_SCHEME
          https://example.org/a | https://a:b@example.org/  | USER_INFO
          https://example.org/a | /marked word              | NOT_WHOLE
          """)
  void doesNotFollowEveryRedirect(String from, String location, Refusal reason) {
    assertEquals(new Reading.Refused(reason), accepted(from, true).redirected(location));
  }

  static Address accepted(String text, boolean allowHttp) {
    Reading reading = Address.read(text, allowHttp);
    assertTrue(reading instanceof Reading.Accepted, () -> "" + reading);
    return assertInstanceOf(Reading.Accepted.class, reading).address();
  }
}
