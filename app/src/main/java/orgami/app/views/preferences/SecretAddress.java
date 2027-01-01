package orgami.app.views.preferences;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.calendars.Address;
import orgami.engine.calendars.Address.Reading;

/**
 * What is seen of the address of a calendar while nobody writes in it. The part after the host
 * often is a key that opens the calendar, so that no more than the host is shown, or said.
 */
final class SecretAddress {
  private static final Pattern SCHEME = Pattern.compile("(?s)\\s*([A-Za-z][A-Za-z0-9+.-]*://).*");
  private static final String REST = "…";

  private SecretAddress() {}

  /**
   * Returns the scheme as it is written and the host, such as {@code webcal://example.org/…}. Of a
   * text that is no address nobody knows where the secret begins: it has the scheme only, if any.
   */
  static String masked(String text) {
    if (text.isBlank()) {
      return "";
    }
    Matcher scheme = SCHEME.matcher(text);
    return (scheme.matches() ? scheme.group(1) : "")
        + (Address.read(text, true) instanceof Reading.Accepted(Address address)
            ? address.host() + "/"
            : "")
        + REST;
  }

  /** Returns the host of an address; nothing for what is none. */
  static String host(String text) {
    return Address.read(text, true) instanceof Reading.Accepted(Address address)
        ? address.host()
        : "";
  }

  /** Returns the key by which a subscription is known; nothing for what is no address. */
  static String key(String text) {
    return Address.read(text, true) instanceof Reading.Accepted(Address address)
        ? address.key()
        : "";
  }
}
