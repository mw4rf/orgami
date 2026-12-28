package orgami.orgcore.timestamp;

/**
 * A date given by an expression of the Emacs diary. It is kept as text and never evaluated.
 *
 * @param text what is between {@code <%%} and {@code >}: the expression, and a time if there is one
 */
public record DiarySexp(String text) implements OrgTimestamp {
  /**
   * @throws IllegalArgumentException if the text does not make a diary timestamp
   */
  public DiarySexp {
    if (!TimestampParser.isDiaryText(text)) {
      throw new IllegalArgumentException("not a diary expression");
    }
  }

  @Override
  public boolean active() {
    return true;
  }

  @Override
  public String format() {
    return "<%%" + text + ">";
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "DiarySexp[length=" + text.length() + "]";
  }
}
