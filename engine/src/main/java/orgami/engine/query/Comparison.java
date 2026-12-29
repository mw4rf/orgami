package orgami.engine.query;

/** How a filter compares the value of an entry with the one of the query. */
public enum Comparison {
  EQUAL("="),
  NOT_EQUAL("!="),
  LESS("<"),
  AT_MOST("<="),
  GREATER(">"),
  AT_LEAST(">="),
  /** The text of the value has the text of the query in it, whatever the letter case. */
  CONTAINS("~");

  private final String symbol;

  Comparison(String symbol) {
    this.symbol = symbol;
  }

  public String symbol() {
    return symbol;
  }

  /** Returns whether it asks which of two values comes first. */
  public boolean isOrder() {
    return this == LESS || this == AT_MOST || this == GREATER || this == AT_LEAST;
  }

  /**
   * Returns whether a comparison holds.
   *
   * @param order negative, zero or positive as the value of the entry comes before that of the
   *     query, equals it or comes after it
   */
  boolean accepts(int order) {
    return switch (this) {
      case EQUAL -> order == 0;
      case NOT_EQUAL -> order != 0;
      case LESS -> order < 0;
      case AT_MOST -> order <= 0;
      case GREATER -> order > 0;
      case AT_LEAST -> order >= 0;
      case CONTAINS -> throw new IllegalArgumentException("not an order");
    };
  }
}
