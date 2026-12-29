package orgami.orgcore.fuzz;

/**
 * A property that does not hold for an input. The message names the property and an offset, never
 * the input: it may be a mutation of a file whose content must not be printed.
 */
final class PropertyViolation extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final String property;

  PropertyViolation(String property, int offset) {
    super(property + ", offset " + offset);
    this.property = property;
  }

  String property() {
    return property;
  }

  static void require(boolean holds, String property, int offset) {
    if (!holds) {
      throw new PropertyViolation(property, offset);
    }
  }
}
