package orgami.engine.properties;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

/**
 * The value of a property as its type understands it. Two texts that mean the same give equal
 * values: {@code 0.5} and {@code .50}, {@code 90} and {@code 1:30} for a duration.
 *
 * <p>The descriptions have no content: it never reaches a log (plan/TESTING.md §7).
 */
public sealed interface TypedValue {
  /** Returns the usual spelling, which reads back as an equal value. */
  String format();

  /** Any text. */
  record Text(String text) implements TypedValue {
    @Override
    public String format() {
      return text;
    }

    @Override
    public String toString() {
      return "Text[length=" + text.length() + "]";
    }
  }

  record Whole(long value) implements TypedValue {
    @Override
    public String format() {
      return Long.toString(value);
    }

    @Override
    public String toString() {
      return "Whole";
    }
  }

  /**
   * A decimal number.
   *
   * @param value kept without the zeros that end it
   */
  record Decimal(BigDecimal value) implements TypedValue {
    public Decimal {
      value = value.stripTrailingZeros();
    }

    @Override
    public String format() {
      return value.toPlainString();
    }

    @Override
    public String toString() {
      return "Decimal";
    }
  }

  /** A length of time, zero or more. */
  record Duration(long seconds) implements TypedValue {
    public Duration {
      if (seconds < 0) {
        throw new IllegalArgumentException("a negative duration");
      }
    }

    /**
     * Returns {@code H:MM}, or {@code H:MM:SS} when there are seconds. The hours are not turned
     * into days, unlike what Emacs shows by default; it reads both.
     */
    @Override
    public String format() {
      String minutes = String.format(Locale.ROOT, "%d:%02d", seconds / 3600, seconds / 60 % 60);
      return seconds % 60 == 0
          ? minutes
          : String.format(Locale.ROOT, "%s:%02d", minutes, seconds % 60);
    }

    @Override
    public String toString() {
      return "Duration";
    }
  }

  /** One of the values that the property allows. */
  record Choice(String value) implements TypedValue {
    @Override
    public String format() {
      return value;
    }

    @Override
    public String toString() {
      return "Choice[length=" + value.length() + "]";
    }
  }

  record Date(LocalDate date) implements TypedValue {
    @Override
    public String format() {
      return date.toString();
    }

    @Override
    public String toString() {
      return "Date";
    }
  }

  /** An address with its scheme. */
  record Url(String address) implements TypedValue {
    @Override
    public String format() {
      return address;
    }

    @Override
    public String toString() {
      return "Url[length=" + address.length() + "]";
    }
  }

  record Identifier(UUID uuid) implements TypedValue {
    @Override
    public String format() {
      return uuid.toString();
    }

    @Override
    public String toString() {
      return "Identifier";
    }
  }
}
