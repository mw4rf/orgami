package orgami.engine.links;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts what the lines {@code #+LINK:} of a file say in place of an abbreviation, as {@code
 * org-link-expand-abbrev} does (oracle {@code links/abbreviations}). It runs no function.
 */
final class Abbreviations {
  /** The word before the first colon, and what follows it and at most one more. */
  private static final Pattern LINK = Pattern.compile("([^:]*)(?:::?(.*))?", Pattern.DOTALL);

  private static final Pattern FUNCTION = Pattern.compile("%\\([^)]+\\)");
  private static final Pattern PLACE = Pattern.compile("%s", Pattern.CASE_INSENSITIVE);
  private static final Pattern ENCODED = Pattern.compile("%h", Pattern.CASE_INSENSITIVE);

  /** What stands for itself in an address, besides letters and digits. */
  private static final String UNRESERVED = "-_.~";

  private Abbreviations() {}

  /** What an abbreviation stands for. */
  sealed interface Expansion {
    /** The target of the link, in full. */
    record Target(String text) implements Expansion {
      /** Without the text: file content never reaches a log (plan/TESTING.md §7). */
      @Override
      public String toString() {
        return "Target[length=" + text.length() + "]";
      }
    }

    /** Emacs would run a function to find it. */
    record Computed() implements Expansion {}
  }

  /**
   * Returns what the target of a link between brackets stands for; nothing if it has no
   * abbreviation. The result is not expanded again.
   *
   * @param target without the backslashes that protect brackets, on one line
   */
  static Optional<Expansion> expand(String target, Map<String, String> abbreviations) {
    Matcher link = LINK.matcher(target);
    if (abbreviations.isEmpty() || !link.matches()) {
      return Optional.empty();
    }
    String full = abbreviations.get(link.group(1));
    if (full == null) {
      return Optional.empty();
    }
    if (FUNCTION.matcher(full).find()) {
      return Optional.of(new Expansion.Computed());
    }
    String rest = link.group(2) == null ? "" : link.group(2);
    // Only the first placeholder counts, and one of the first kind before the other.
    Matcher place = PLACE.matcher(full);
    if (place.find()) {
      return Optional.of(replaced(full, place, rest));
    }
    Matcher encoded = ENCODED.matcher(full);
    return Optional.of(
        encoded.find()
            ? replaced(full, encoded, encoded(rest))
            : new Expansion.Target(full + rest));
  }

  private static Expansion replaced(String full, Matcher place, String text) {
    return new Expansion.Target(
        full.substring(0, place.start()) + text + full.substring(place.end()));
  }

  private static String encoded(String text) {
    StringBuilder encoded = new StringBuilder();
    for (byte one : text.getBytes(StandardCharsets.UTF_8)) {
      char c = (char) (one & 0xFF);
      if (c >= 'a' && c <= 'z'
          || c >= 'A' && c <= 'Z'
          || c >= '0' && c <= '9'
          || UNRESERVED.indexOf(c) >= 0) {
        encoded.append(c);
      } else {
        encoded.append(String.format(Locale.ROOT, "%%%02X", (int) c));
      }
    }
    return encoded.toString();
  }
}
