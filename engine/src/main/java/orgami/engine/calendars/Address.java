package orgami.engine.calendars;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.store.Fingerprint;
import orgami.store.LogValue;

/**
 * Where a calendar is published.
 *
 * <p>An address often carries a key that opens the calendar to whoever has it, so it is a secret.
 * Nothing public here gives it back: {@link #key()} and {@link #toString()} are digits of its hash,
 * {@link #host()} is its server alone, and a text that is no address is refused with a {@link
 * Refusal}, never with an exception that quotes it.
 *
 * <p>Invariants: the address is absolute, its scheme is {@code https}, or {@code http} where that
 * was allowed, it has a host, and it has neither a user name, nor a password, nor a fragment. Two
 * addresses are equal if they are the same once normalised: {@code webcal} and {@code webcals} are
 * {@code https}, the scheme and the host are in lower case, the usual port is left out, an empty
 * path is {@code /}, and what is not ASCII is encoded, in the host as the names of servers are.
 */
public final class Address {
  /** Why a text is not taken for an address. */
  public enum Refusal {
    /** It is not a whole address, from its scheme on, or not one at all. */
    NOT_WHOLE,
    /** Neither {@code https}, {@code webcal}, {@code webcals} nor {@code http}. */
    OTHER_SCHEME,
    /** It is {@code http}, which was not allowed. */
    HTTP_NOT_ALLOWED,
    /** There is no host, or its name has signs that the name of a host cannot have. */
    NO_HOST,
    /** It holds a user name or a password. */
    USER_INFO,
    /** It has a part after a number sign. */
    FRAGMENT
  }

  /** What a text was read as. */
  public sealed interface Reading {
    /** An address that may be fetched. */
    record Accepted(Address address) implements Reading {}

    /** No address. Does not hold the text. */
    record Refused(Refusal reason) implements Reading {}
  }

  /** A password may have signs that an address cannot have, so it is looked for before the rest. */
  private static final Pattern WITH_USER = Pattern.compile("(?s)[^/?#]*//[^/?#]*@.*");

  /** The host of an authority without a user, and what follows it. */
  private static final Pattern HOST = Pattern.compile("([^:]*)((?::[0-9]*)?)");

  private static final int KEY_DIGITS = 12;
  private static final int HTTP_PORT = 80;
  private static final int HTTPS_PORT = 443;
  private static final int MAX_PORT = 65_535;

  private final URI uri;
  private final String key;

  private Address(URI uri) {
    this.uri = uri;
    this.key =
        Fingerprint.of(uri.toString().getBytes(StandardCharsets.UTF_8))
            .sha256()
            .substring(0, KEY_DIGITS);
  }

  /**
   * Reads an address. Blanks around it do not count.
   *
   * @param text as the preferences hold it
   * @param allowHttp whether the user accepts that this calendar is sent in the clear
   */
  public static Reading read(String text, boolean allowHttp) {
    if (WITH_USER.matcher(text).matches()) {
      return new Reading.Refused(Refusal.USER_INFO);
    }
    try {
      return read(new URI(text.strip()), allowHttp);
    } catch (URISyntaxException e) {
      // Its message quotes the text.
      return new Reading.Refused(Refusal.NOT_WHOLE);
    }
  }

  private static Reading read(URI given, boolean allowHttp) throws URISyntaxException {
    if (given.getScheme() == null) {
      return new Reading.Refused(Refusal.NOT_WHOLE);
    }
    String scheme =
        switch (given.getScheme().toLowerCase(Locale.ROOT)) {
          case "https", "webcal", "webcals" -> "https";
          case "http" -> "http";
          default -> "";
        };
    if (scheme.isEmpty()) {
      return new Reading.Refused(Refusal.OTHER_SCHEME);
    }
    if (scheme.equals("http") && !allowHttp) {
      return new Reading.Refused(Refusal.HTTP_NOT_ALLOWED);
    }
    // Not getUserInfo(): it is null if the host cannot be read.
    if (given.getRawAuthority() != null && given.getRawAuthority().contains("@")) {
      return new Reading.Refused(Refusal.USER_INFO);
    }
    if (given.getHost() == null) {
      Optional<URI> encoded = withHostInAscii(given);
      return encoded.isPresent()
          ? read(encoded.get(), allowHttp)
          : new Reading.Refused(Refusal.NO_HOST);
    }
    if (given.getRawFragment() != null) {
      return new Reading.Refused(Refusal.FRAGMENT);
    }
    int port = given.getPort();
    if (port == 0 || port > MAX_PORT) {
      return new Reading.Refused(Refusal.NOT_WHOLE);
    }
    boolean usualPort = port < 0 || port == (scheme.equals("https") ? HTTPS_PORT : HTTP_PORT);
    URI normalised =
        new URI(
            scheme
                + "://"
                + given.getHost().toLowerCase(Locale.ROOT)
                + (usualPort ? "" : ":" + port)
                + (given.getRawPath().isEmpty() ? "/" : given.getRawPath())
                + (given.getRawQuery() == null ? "" : "?" + given.getRawQuery()));
    return new Reading.Accepted(new Address(new URI(normalised.toASCIIString())));
  }

  /**
   * Java finds no host in an address where it has letters that are not ASCII.
   *
   * @return the same address with its host as the servers of names know it; nothing if the host is
   *     in ASCII already or cannot be that of a server. What is returned has a host
   */
  private static Optional<URI> withHostInAscii(URI given) throws URISyntaxException {
    String authority = given.getRawAuthority();
    if (authority == null || authority.chars().allMatch(sign -> sign < 128)) {
      return Optional.empty();
    }
    Matcher parts = HOST.matcher(authority);
    if (!parts.matches()) {
      return Optional.empty();
    }
    String host;
    try {
      host = IDN.toASCII(parts.group(1), IDN.USE_STD3_ASCII_RULES);
    } catch (IllegalArgumentException e) {
      // Its message may quote the host.
      return Optional.empty();
    }
    URI encoded =
        new URI(
            given.getScheme()
                + "://"
                + host
                + parts.group(2)
                + given.getRawPath()
                + (given.getRawQuery() == null ? "" : "?" + given.getRawQuery())
                + (given.getRawFragment() == null ? "" : "#" + given.getRawFragment()));
    return Optional.of(encoded).filter(uri -> uri.getHost() != null);
  }

  /**
   * Where a server sends the reader of this address. {@link Refusal#HTTP_NOT_ALLOWED} if that
   * leaves {@code https}; an address that is {@code http} itself may lead to either scheme. A
   * fragment means nothing to a server and is left out.
   *
   * @param location whole, or relative to this address
   */
  Reading redirected(String location) {
    int fragment = location.indexOf('#');
    String target = fragment < 0 ? location : location.substring(0, fragment);
    try {
      return read(uri.resolve(new URI(target.strip())), uri.getScheme().equals("http"));
    } catch (URISyntaxException e) {
      return new Reading.Refused(Refusal.NOT_WHOLE);
    }
  }

  /** The address itself, for the request and for nothing else. */
  URI uri() {
    return uri;
  }

  /**
   * Names the address where it may not be told: the first 12 hexadecimal digits of the SHA-256 of
   * the normalised address, in lower case.
   */
  public String key() {
    return key;
  }

  /** The same for a line of the log. */
  public LogValue forLog() {
    return LogValue.key(key);
  }

  /** The name of the server, to be shown to the user; not for a log. */
  public String host() {
    return uri.getHost();
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof Address address && address.uri.equals(uri);
  }

  @Override
  public int hashCode() {
    return uri.hashCode();
  }

  /** The {@link #key()}. */
  @Override
  public String toString() {
    return key;
  }
}
