package orgami.engine.editing.lists;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The first line of an item, taken apart as {@code org-list-full-item-re} does. The offsets are
 * those of the line.
 *
 * @param bulletStart the column of the bullet in characters
 * @param bullet the bullet with the blanks after it
 * @param counter what {@code [@…]} says, or {@code null}
 * @param counterEnd the place before the closing bracket of the counter, or -1
 * @param boxStart the place of the checkbox, or -1
 * @param box the character in the checkbox, or {@link #NO_BOX}
 * @param termStart the start of the term, or -1
 * @param termEnd the end of the term and of the blanks after it, or -1
 * @param end where the text of the item starts
 */
record ItemLine(
    int bulletStart,
    String bullet,
    String counter,
    int counterEnd,
    int boxStart,
    char box,
    int termStart,
    int termEnd,
    int end) {
  static final char NO_BOX = 0;

  private static final String BEFORE_TERM =
      "[ \\t]*((?:[-+*]|(?:[0-9]+|[A-Za-z])[.)])(?:[ \\t]+|\\z))"
          + "(?:\\[@(?:start:)?([0-9]+|[A-Za-z])\\][ \\t]*)?"
          + "(?:(\\[[ Xx-]\\])(?:[ \\t]+|\\z))?";

  /** Where letter case does not matter, a small {@code x} is in a box too. */
  private static final Pattern ITEM =
      Pattern.compile(
          BEFORE_TERM + "(?:([^\\n]*)([ \\t]+)::(?:[ \\t]+|\\z))?", Pattern.CASE_INSENSITIVE);

  /** The same for a line without {@code ::}, in which a term is looked for in vain. */
  private static final Pattern ITEM_WITHOUT_TERM =
      Pattern.compile(BEFORE_TERM, Pattern.CASE_INSENSITIVE);

  private static final Pattern NUMBER_COUNTER =
      Pattern.compile("\\[@(?:start:)?[0-9]+\\][ \\t]*", Pattern.CASE_INSENSITIVE);

  private static final Pattern DESCRIPTION =
      Pattern.compile("[^ \\t][^\\n]+[ \\t]+::(?:[ \\t]+|\\z)");

  private static final Pattern TIMER = Pattern.compile("[0-9]+:[0-9]+:[0-9]+[ \\t]+::[ \\t]+");

  /**
   * @throws IllegalArgumentException if the line does not start an item
   */
  static ItemLine of(String line) {
    boolean term = line.contains("::");
    Matcher item = (term ? ITEM : ITEM_WITHOUT_TERM).matcher(line);
    if (!item.lookingAt()) {
      throw new IllegalArgumentException("not an item");
    }
    boolean box = item.group(3) != null;
    return new ItemLine(
        item.start(1),
        item.group(1),
        item.group(2),
        item.group(2) == null ? -1 : item.end(2),
        box ? item.start(3) : -1,
        box ? line.charAt(item.start(3) + 1) : NO_BOX,
        term ? item.start(4) : -1,
        term ? item.end(5) : -1,
        item.end());
  }

  static boolean isItem(String line) {
    return ITEM_WITHOUT_TERM.matcher(line).lookingAt();
  }

  int bulletEnd() {
    return bulletStart + bullet.length();
  }

  /** Returns whether the item has a term: one with a number has none. */
  boolean hasTerm() {
    return termStart >= 0 && !isOrdered();
  }

  boolean isOrdered() {
    return bullet.indexOf('.') >= 0 || bullet.indexOf(')') >= 0;
  }

  /** {@code org-at-item-description-p}, which also an ordered item can be. */
  boolean isDescription(String line) {
    return DESCRIPTION.matcher(line).region(afterNumber(line), line.length()).lookingAt();
  }

  /** {@code org-at-item-timer-p}. */
  boolean isTimer(String line) {
    return TIMER.matcher(line).region(afterNumber(line), line.length()).lookingAt();
  }

  private int afterNumber(String line) {
    Matcher counter = NUMBER_COUNTER.matcher(line).region(bulletEnd(), line.length());
    return counter.lookingAt() ? counter.end() : bulletEnd();
  }
}
