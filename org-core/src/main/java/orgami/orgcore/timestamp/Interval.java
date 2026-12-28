package orgami.orgcore.timestamp;

/** A length of time in a repeater or a delay, such as {@code 2w}. The amount may be 0. */
public record Interval(int amount, Unit unit) {
  /** The units and the letters that write them. */
  public enum Unit {
    HOUR('h'),
    DAY('d'),
    WEEK('w'),
    MONTH('m'),
    YEAR('y');

    private final char letter;

    Unit(char letter) {
      this.letter = letter;
    }

    public char letter() {
      return letter;
    }
  }

  /**
   * @throws IllegalArgumentException if the amount is negative or has more than nine digits
   */
  public Interval {
    if (amount < 0 || amount > 999_999_999) {
      throw new IllegalArgumentException("amount out of range: " + amount);
    }
  }

  void appendTo(StringBuilder out) {
    out.append(amount).append(unit.letter());
  }
}
