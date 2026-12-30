package orgami.engine.query;

/**
 * Why a text is not a query, and where.
 *
 * @param offset in UTF-16 units from the start of the text
 * @param length of the part concerned; 0 when something is missing at the offset
 */
public record QueryError(Kind kind, int offset, int length) {
  /** What is wrong. */
  public enum Kind {
    EMPTY("query.error.empty"),
    /** A filter, a text or a parenthesis should be here. */
    EXPECTED_CONDITION("query.error.expected-condition"),
    UNCLOSED_QUOTE("query.error.unclosed-quote"),
    UNCLOSED_PARENTHESIS("query.error.unclosed-parenthesis"),
    UNEXPECTED_PARENTHESIS("query.error.unexpected-parenthesis"),
    /** A word before a colon that names no filter. A text with a colon is put between quotes. */
    UNKNOWN_FILTER("query.error.unknown-filter"),
    MISSING_VALUE("query.error.missing-value"),
    INVALID_DATE("query.error.invalid-date"),
    INVALID_PRIORITY("query.error.invalid-priority"),
    INVALID_LEVEL("query.error.invalid-level"),
    /** What follows the name of a property is no comparison. */
    INVALID_COMPARISON("query.error.invalid-comparison"),
    /** The value does not match the type of the property. */
    INVALID_PROPERTY_VALUE("query.error.invalid-property-value"),
    /** Only numbers, durations and dates come one before the other. */
    PROPERTY_WITHOUT_ORDER("query.error.property-without-order"),
    /** What a project is cannot be said with the word that stands for it. */
    PROJECT_IN_ITSELF("query.error.project-in-itself"),
    TOO_DEEP("query.error.too-deep");

    private final String key;

    Kind(String key) {
      this.key = key;
    }

    /** Returns the key of the message that explains it. */
    public String key() {
      return key;
    }
  }
}
