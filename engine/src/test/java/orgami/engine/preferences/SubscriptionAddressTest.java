package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import orgami.engine.calendars.Address;
import orgami.engine.calendars.Address.Reading;
import orgami.engine.calendars.Address.Refusal;

/**
 * The preferences and the fetch have one rule for what an address is, and when two are the same.
 */
class SubscriptionAddressTest {
  /** The phrase of each refusal, as its first words. */
  private static final Map<Refusal, String> TOLD =
      Map.of(
          Refusal.NOT_WHOLE, "expected a whole address",
          Refusal.NO_HOST, "expected a whole address",
          Refusal.OTHER_SCHEME, "expected an address that starts with",
          Refusal.HTTP_NOT_ALLOWED, "an http address is read only if",
          Refusal.USER_INFO, "the address has a user name or a password",
          Refusal.FRAGMENT, "the address has a # and a part after it");

  private static final List<String> TEXTS =
      List.of(
          "https://example.org/a",
          "  https://example.org/a ",
          "HTTPS://EXAMPLE.org/a",
          "webcal://example.org/a",
          "WebCals://example.org:443/a",
          "https://example.org:8443/a",
          "https://example.org:80/a",
          "https://example.org:/a",
          "https://example.org:0/a",
          "https://example.org:65536/a",
          "https://example.org:99999999999/a",
          "https://example.org",
          "https://example.org/",
          "https://example.org?key=Zqx",
          "https://example.org/?key=Zqx",
          "http://example.org/a",
          "http://example.org:80/a",
          "http://example.org:443/a",
          "https://example.org/a#Zqx",
          "https://example.org/a#",
          "https://été.example.org/a#Zqx",
          "https://ann:Zqx@example.org/a",
          "https://ann:Z^qx@example.org/a",
          "https://été@example.org/a",
          "http://Zqx@example.org/a",
          "https://été.example.org/a",
          "https://ÉTÉ.example.org:443/a",
          "https://e\u0301te\u0301.example.org/a",
          "https://xn--t-9fab.example.org/a",
          "https://xn--9caa9a.example.org/a",
          "https://été_.example.org/a",
          "https://Zqx_/a",
          "https://été example.org/a",
          "https://example.org/été",
          "https://example.org/%C3%A9t%C3%A9",
          "https:///a",
          "ftp://example.org/Zqx",
          "example.org/Zqx",
          "Zqx",
          "");

  private static List<String> told(String rows) {
    return new PreferencesReader()
        .read(rows).errors().stream().map(PreferenceProblem::toString).toList();
  }

  private static String row(String url, boolean allowHttp) {
    return "[[calendar.subscription]]\nallow_http = " + allowHttp + "\nurl = \"" + url + "\"\n";
  }

  private static Optional<Address> address(String url, boolean allowHttp) {
    return Address.read(url, allowHttp) instanceof Reading.Accepted(Address address)
        ? Optional.of(address)
        : Optional.empty();
  }

  @Test
  void aProblemIsToldExactlyWhenTheAddressIsRefused() {
    Set<Refusal> seen = EnumSet.noneOf(Refusal.class);
    for (boolean allowHttp : new boolean[] {false, true}) {
      for (String text : TEXTS) {
        List<String> told = told(row(text, allowHttp));
        // By its rank: a failure of this test tells no address, as nothing else does.
        String which = "text " + TEXTS.indexOf(text);
        switch (Address.read(text, allowHttp)) {
          case Reading.Accepted _ -> assertEquals(List.of(), told, which);
          case Reading.Refused(Refusal reason) -> {
            seen.add(reason);
            assertEquals(1, told.size(), which);
            assertTrue(told.getFirst().contains("url: " + TOLD.get(reason)), which);
            assertFalse(told.getFirst().contains("Zqx"), which);
          }
        }
      }
    }
    assertEquals(EnumSet.allOf(Refusal.class), seen);
  }

  @Test
  void twoAreTheSameExactlyWhenTheirAddressesAreEqual() {
    List<String> good = TEXTS.stream().filter(text -> address(text, true).isPresent()).toList();
    int same = 0;
    for (String one : good) {
      for (String other : good) {
        boolean equal = address(one, true).equals(address(other, true));
        List<String> told = told(row(one, true) + row(other, true));
        assertEquals(equal ? 1 : 0, told.size(), good.indexOf(one) + ", " + good.indexOf(other));
        same += equal ? 1 : 0;
      }
    }
    assertTrue(same > good.size() && same < good.size() * good.size());
  }
}
