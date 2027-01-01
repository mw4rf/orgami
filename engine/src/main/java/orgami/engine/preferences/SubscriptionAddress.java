package orgami.engine.preferences;

import orgami.engine.calendars.Address;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;

/**
 * Says what is wrong with the address of a subscription. What is an address, and when two are the
 * same, is for {@link Address} to say. An address is a secret: this class is not given it, so that
 * no phrase can have a part of one.
 */
final class SubscriptionAddress {
  private SubscriptionAddress() {}

  static Phrase problem(Address.Refusal reason) {
    return switch (reason) {
      case NOT_WHOLE, NO_HOST -> Phrase.of(Kind.EXPECTED, Phrase.of(Kind.WHOLE_ADDRESS));
      case OTHER_SCHEME -> Phrase.of(Kind.EXPECTED, Phrase.of(Kind.ADDRESS_SCHEME));
      case HTTP_NOT_ALLOWED -> Phrase.of(Kind.ADDRESS_NOT_ENCRYPTED);
      case USER_INFO -> Phrase.of(Kind.ADDRESS_WITH_USER);
      case FRAGMENT -> Phrase.of(Kind.ADDRESS_WITH_FRAGMENT);
    };
  }
}
