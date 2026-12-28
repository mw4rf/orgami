package orgami.engine.preferences;

/**
 * Section {@code priorities}: the range of the priority cookie. All three are letters or all three
 * are numbers, and {@code highest} comes before {@code lowest}.
 *
 * @param standard the priority of an entry without cookie; the key {@code default}
 */
public record PriorityPreferences(Priority highest, Priority lowest, Priority standard) {
  public static final PriorityPreferences DEFAULTS =
      new PriorityPreferences(new Priority('A'), new Priority('C'), new Priority('B'));

  /**
   * One priority.
   *
   * @param value as in Org: the character code of a capital letter, or a number from 0 to 64. A
   *     smaller value is a higher priority.
   */
  public record Priority(int value) {
    public Priority {
      if (value < 0 || value > 'Z') {
        throw new IllegalArgumentException("not a priority: " + value);
      }
    }

    public boolean isLetter() {
      return value >= 'A';
    }

    /** Returns the priority as the cookie shows it. */
    @Override
    public String toString() {
      return isLetter() ? Character.toString(value) : Integer.toString(value);
    }
  }
}
