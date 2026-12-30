package orgami.app.model;

import java.text.Normalizer;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.function.IntFunction;
import java.util.regex.Pattern;
import orgami.app.model.ListItem.EntryRow;

/** Finds the row whose title starts with what is typed. Letter case and accents do not matter. */
public final class TypeAhead {
  /** After that long without a key, the next one starts another word. */
  private static final long PAUSE_NANOS = 1_000_000_000;

  private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

  private String typed = "";
  private long last;

  /** Returns whether a word is being typed, so that a space belongs to it. */
  public boolean isActive(long nanos) {
    return !typed.isEmpty() && nanos - last <= PAUSE_NANOS;
  }

  /** Forgets what was typed. */
  public void reset() {
    typed = "";
  }

  /**
   * Adds a character and returns the row to go to, if there is one. The search starts at the row
   * that has the focus and goes on from the top. The same letter again goes to the next row.
   *
   * @param lead the row that has the focus, or -1
   * @param nanos the time, as {@link System#nanoTime}
   */
  public OptionalInt type(String character, AgendaList list, int lead, long nanos) {
    return type(
        character,
        list.size(),
        index -> list.items().get(index) instanceof EntryRow row ? row.plainTitle() : "",
        lead,
        nanos);
  }

  /**
   * Does the same for any names.
   *
   * @param names gives that of a row; one that is empty is never found
   */
  public OptionalInt type(
      String character, int size, IntFunction<String> names, int lead, long nanos) {
    String letter = folded(character);
    boolean repeated = isActive(nanos) && !letter.isEmpty() && typed.equals(letter);
    typed = !isActive(nanos) || repeated ? letter : typed + letter;
    last = nanos;
    if (typed.isEmpty() || size == 0) {
      return OptionalInt.empty();
    }
    // The first letter looks further than the row that is there; the next ones may keep it.
    int from = Math.max(lead, 0) + (typed.equals(letter) && lead >= 0 ? 1 : 0);
    for (int i = 0; i < size; i++) {
      int index = (from + i) % size;
      if (folded(start(names.apply(index))).startsWith(typed)) {
        return OptionalInt.of(index);
      }
    }
    return OptionalInt.empty();
  }

  /** Folding a whole title of each row would take too long in a list of 50,000. */
  private String start(String title) {
    String text = title.stripLeading();
    return text.substring(0, Math.min(text.length(), 2 * typed.length() + 2));
  }

  /** Returns a text without its accents and in lower case. */
  public static String folded(String text) {
    boolean plain = text.chars().allMatch(c -> c < 0x80);
    String letters =
        plain
            ? text
            : ACCENTS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
    return letters.toLowerCase(Locale.ROOT);
  }
}
