package orgami.app.links;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The addresses that orgami hands over to the system: those of the web and of mail, and no other.
 * Any other type of link may run something, or open a file that nobody has looked at.
 */
public final class WebAddress {
  private static final Set<String> SCHEMES = Set.of("http", "https", "mailto");
  private static final String MAIL = "mailto";

  /** An address that is alone in a text: one word, with something after its scheme. */
  private static final Pattern ALONE =
      Pattern.compile(
          "(https?://[^\\s\\p{Cntrl}/?#][^\\s\\p{Cntrl}]*|mailto:[^\\s\\p{Cntrl}]+)",
          Pattern.CASE_INSENSITIVE);

  private static final Pattern WEB =
      Pattern.compile("//([^/?#]*@)?([^/?#@]+?)(:\\d*)?([/?#].*)?", Pattern.DOTALL);

  /** A part of a query that names a file, whatever separates it from the one before. */
  private static final Pattern ATTACHES =
      Pattern.compile("[?&;]attach(ment)?s?=", Pattern.CASE_INSENSITIVE);

  private static final Pattern ESCAPE = Pattern.compile("%([0-7][0-9A-Fa-f])");
  private static final Pattern UNSEEN = Pattern.compile("[\\s\\p{Cntrl}\\p{Cf}]+");

  /** What stands for itself in an address, besides letters and digits. */
  private static final String PLAIN = "-._~:/?@!$&'()*+,;=";

  private WebAddress() {}

  /** Whether links of a type may be handed over. */
  public static boolean isOpened(String type) {
    return SCHEMES.contains(type.toLowerCase(Locale.ROOT));
  }

  /**
   * Returns the address of a link, with what an address cannot have written as percent signs and
   * numbers; nothing for another type, or for what is no address. A name for the site before the
   * host is refused: {@code good.example@other.example} leads to the second one. The host is in
   * ASCII, so that letters that look like others are seen.
   *
   * @param path what follows the type and its colon
   */
  public static Optional<URI> of(String type, String path) {
    String scheme = type.toLowerCase(Locale.ROOT);
    if (!isOpened(scheme) || path.isBlank()) {
      return Optional.empty();
    }
    try {
      if (scheme.equals(MAIL)) {
        return attaches(scheme, path)
            ? Optional.empty()
            : Optional.of(new URI(scheme + ":" + encoded(path.strip())));
      }
      Matcher web = WEB.matcher(path.strip());
      if (!web.matches() || web.group(1) != null) {
        return Optional.empty();
      }
      URI address =
          new URI(
              scheme
                  + "://"
                  + host(web.group(2))
                  + given(web.group(3))
                  + encoded(given(web.group(4))));
      return Optional.of(address).filter(one -> one.getHost() != null);
    } catch (URISyntaxException | IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  /**
   * Whether an address of mail asks for a file to be attached, which some mail programs do. Where
   * its parts begin is judged as by a program that decodes too early, or more than once.
   */
  public static boolean attaches(String type, String path) {
    if (!type.equalsIgnoreCase(MAIL)) {
      return false;
    }
    String text = path;
    for (String next = decoded(text); !next.equals(text); next = decoded(text)) {
      text = next;
    }
    return ATTACHES.matcher(UNSEEN.matcher(text).replaceAll("")).find();
  }

  /** Decodes what stands for a character of ASCII: the name of a part has no other. */
  private static String decoded(String text) {
    return ESCAPE
        .matcher(text)
        .replaceAll(one ->
            Matcher.quoteReplacement(Character.toString(Integer.parseInt(one.group(1), 16))));
  }

  /** Returns the host that a name for the site comes before, if this is why it is no address. */
  public static Optional<String> hostAfterName(String type, String path) {
    Matcher web = WEB.matcher(path.strip());
    if (type.equalsIgnoreCase(MAIL) || !web.matches() || web.group(1) == null) {
      return Optional.empty();
    }
    return of(type, "//" + web.group(2)).map(URI::getHost);
  }

  /** Another form of a letter may stand for a mark of an address: this throws then. */
  private static String host(String written) {
    // An address in numbers is between brackets.
    return written.startsWith("[") ? written : IDN.toASCII(written, IDN.USE_STD3_ASCII_RULES);
  }

  /** Whether an address is one that {@link #of} returns, as it is. */
  public static boolean isOne(URI address) {
    String text = address.toString();
    int colon = text.indexOf(':');
    return colon > 0
        && of(text.substring(0, colon), text.substring(colon + 1))
            .filter(made -> made.toString().equals(text))
            .isPresent();
  }

  private static String given(String group) {
    return group == null ? "" : group;
  }

  private static String encoded(String text) {
    StringBuilder encoded = new StringBuilder();
    boolean fragment = false;
    int length;
    for (int i = 0; i < text.length(); i += length) {
      int c = text.codePointAt(i);
      length = Character.charCount(c);
      boolean escape = c == '%' && i + 2 < text.length() && isHex(text, i + 1);
      boolean mark = c == '#' && !fragment;
      fragment |= mark;
      if (escape || mark || isPlain(c)) {
        encoded.appendCodePoint(c);
      } else {
        for (byte one : Character.toString(c).getBytes(StandardCharsets.UTF_8)) {
          encoded.append('%').append(String.format(Locale.ROOT, "%02X", one));
        }
      }
    }
    return encoded.toString();
  }

  private static boolean isHex(String text, int at) {
    return Character.digit(text.charAt(at), 16) >= 0
        && Character.digit(text.charAt(at + 1), 16) >= 0;
  }

  private static boolean isPlain(int c) {
    return c >= 'a' && c <= 'z'
        || c >= 'A' && c <= 'Z'
        || c >= '0' && c <= '9'
        || PLAIN.indexOf(c) >= 0;
  }

  /** Returns the address that a text is, if it is one and nothing else but blanks around it. */
  public static Optional<String> alone(String text) {
    return Optional.of(text.strip()).filter(ALONE.asMatchPredicate());
  }
}
