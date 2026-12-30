package orgami.engine.notes;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.preferences.NotePreferences.SlugSeparator;

/** What the name of a note has to do with its title, when one of them changes. */
public final class NoteNames {
  private NoteNames() {}

  /**
   * Returns the title that a note would have with another name, if its name came from its title as
   * {@link NoteWriter} makes it: with a date before it or not, with a number after it or not.
   *
   * @param stem the present name, without its extension
   * @param next the other one
   */
  public static Optional<String> title(
      String title, String stem, String next, SlugSeparator separator) {
    String slug = NoteWriter.name(title.strip(), separator);
    Matcher parts =
        Pattern.compile("([0-9_-]*)" + Pattern.quote(slug) + "([_-][0-9]+)?").matcher(stem);
    if (!parts.matches()) {
      return Optional.empty();
    }
    String date = parts.group(1);
    String rest = next.startsWith(date) ? next.substring(date.length()) : next;
    String words = rest.replace(separator == SlugSeparator.HYPHEN ? '-' : '_', ' ').strip();
    if (words.isEmpty()) {
      return Optional.empty();
    }
    int first = title.strip().codePointAt(0);
    int letter = words.codePointAt(0);
    return Optional.of(
        Character.isUpperCase(first)
            ? Character.toString(Character.toTitleCase(letter))
                + words.substring(Character.charCount(letter))
            : words);
  }
}
