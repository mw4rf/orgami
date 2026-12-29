package orgami.engine.query;

import java.math.BigDecimal;
import java.util.Optional;
import orgami.engine.properties.TypedValue;

/** The number in a value that can be compared or added up. */
public final class Quantity {
  private Quantity() {}

  /** Returns a number as it is and a duration in seconds; nothing for any other value. */
  public static Optional<BigDecimal> of(TypedValue value) {
    return switch (value) {
      case TypedValue.Whole(long number) -> Optional.of(BigDecimal.valueOf(number));
      case TypedValue.Decimal(BigDecimal number) -> Optional.of(number);
      case TypedValue.Duration(long seconds) -> Optional.of(BigDecimal.valueOf(seconds));
      default -> Optional.empty();
    };
  }

  static int compare(TypedValue value, TypedValue other) {
    return of(value).orElseThrow().compareTo(of(other).orElseThrow());
  }
}
