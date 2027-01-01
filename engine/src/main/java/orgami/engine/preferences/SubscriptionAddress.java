package orgami.engine.preferences;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;

/**
 * What is wrong with the address of a subscription. An address is a secret: no phrase of this class
 * has a part of one.
 */
final class SubscriptionAddress {
  private static final Set<String> SCHEMES = Set.of("https", "webcal", "webcals", "http");

  private SubscriptionAddress() {}

  /** Returns why an address is refused, if it is. */
  static Optional<Phrase> problem(String text, boolean allowHttp) {
    // Before the syntax: a password may have characters that an address cannot have.
    if (text.matches("(?s)[^/?#]*//[^/?#]*@.*")) {
      return Optional.of(Phrase.of(Kind.ADDRESS_WITH_USER));
    }
    Optional<URI> address = parse(text);
    if (address.isEmpty() || address.get().getScheme() == null) {
      return Optional.of(Phrase.of(Kind.EXPECTED, Phrase.of(Kind.WHOLE_ADDRESS)));
    }
    String scheme = scheme(address.get());
    if (!SCHEMES.contains(scheme)) {
      return Optional.of(Phrase.of(Kind.EXPECTED, Phrase.of(Kind.ADDRESS_SCHEME)));
    }
    if (address.get().getHost() == null) {
      return Optional.of(Phrase.of(Kind.EXPECTED, Phrase.of(Kind.WHOLE_ADDRESS)));
    }
    return scheme.equals("http") && !allowHttp
        ? Optional.of(Phrase.of(Kind.ADDRESS_NOT_ENCRYPTED))
        : Optional.empty();
  }

  /**
   * Returns an address that has no problem in the form in which two that lead to the same place are
   * equal: the schemes of calendars are {@code https}, and a scheme and a host have no letter case.
   */
  static String comparable(String text) {
    URI address = parse(text).orElseThrow(IllegalArgumentException::new);
    String scheme = scheme(address);
    String path = address.getRawPath();
    return (scheme.equals("http") ? scheme : "https")
        + "://"
        + address.getHost().toLowerCase(Locale.ROOT)
        + (address.getPort() < 0 ? "" : ":" + address.getPort())
        + (path.isEmpty() ? "/" : path)
        + (address.getRawQuery() == null ? "" : "?" + address.getRawQuery());
  }

  private static String scheme(URI address) {
    return address.getScheme().toLowerCase(Locale.ROOT);
  }

  private static Optional<URI> parse(String text) {
    try {
      return Optional.of(new URI(text));
    } catch (URISyntaxException e) {
      // Its message quotes the address.
      return Optional.empty();
    }
  }
}
