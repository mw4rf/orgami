package orgami.app.model;

import java.util.regex.Pattern;

/**
 * What is typed to find something by its name, whatever the letter case, the accents and the
 * punctuation. Immutable.
 */
public final class NameMatch {
  /** The rank of a name that does not match. */
  public static final int NONE = -1;

  /** The rank of a name that only has the letters in order, as many do by chance. */
  public static final int LOOSE = 5;

  /** How many ranks there are. */
  public static final int RANKS = 6;

  private static final Pattern BETWEEN_WORDS = Pattern.compile("[^\\p{L}\\p{N}]+");

  private final String wanted;
  private final String inWord;
  private final String[] starts;
  private final String letters;

  public NameMatch(String typed) {
    wanted = plain(typed);
    inWord = " " + wanted;
    starts = wanted.split(" ");
    letters = wanted.replace(" ", "");
  }

  /**
   * Returns a name as {@link #rank} compares it: words between single spaces, as nobody types the
   * apostrophe or the ellipsis of a title.
   */
  public static String plain(String name) {
    return BETWEEN_WORDS.matcher(TypeAhead.folded(name)).replaceAll(" ").strip();
  }

  /** How many letters and digits are typed. */
  public int length() {
    return letters.codePointCount(0, letters.length());
  }

  /**
   * Returns how well a name matches, 0 for the best: it is what is typed, it starts with it, a word
   * of it does, words of it start with each of its words, it contains it, or it has its letters in
   * order.
   *
   * @param name one that {@link #plain} has made
   */
  public int rank(String name) {
    // Whatever matches has them, and most names do not.
    if (!hasInOrder(name)) {
      return NONE;
    }
    if (name.startsWith(wanted)) {
      return name.length() == wanted.length() ? 0 : 1;
    }
    if (name.contains(inWord)) {
      return 2;
    }
    if (hasStartsInOrder(name)) {
      return 3;
    }
    return name.contains(wanted) ? 4 : LOOSE;
  }

  private boolean hasStartsInOrder(String name) {
    int next = 0;
    for (int word = 0; next < starts.length; ) {
      if (name.startsWith(starts[next], word)) {
        next++;
      }
      word = name.indexOf(' ', word) + 1;
      if (word == 0) {
        break;
      }
    }
    return next == starts.length;
  }

  private boolean hasInOrder(String name) {
    int next = 0;
    for (int i = 0; i < name.length() && next < letters.length(); i++) {
      if (name.charAt(i) == letters.charAt(next)) {
        next++;
      }
    }
    return next == letters.length();
  }

  /** Describes the size only: what is typed may be a title (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "NameMatch[length=" + wanted.length() + "]";
  }
}
