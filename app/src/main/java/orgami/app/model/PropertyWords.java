package orgami.app.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.regex.Pattern;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.CellText;
import orgami.app.model.ListItem.Column;
import orgami.engine.preferences.TypedProperty;
import orgami.engine.properties.TypedValue;
import orgami.engine.report.DurationStyle;
import orgami.engine.report.Total;
import orgami.engine.view.ViewResult;

/** The words for the values of properties in lists, by their type. Immutable. */
final class PropertyWords {
  private static final Pattern WEB = Pattern.compile("(?i)https?://(?:www\\.)?(?=.)");

  private final Messages messages;
  private final DateWords dates;
  private final DurationStyle durations;

  PropertyWords(Messages messages, DateWords dates, DurationStyle durations) {
    this.messages = messages;
    this.durations = durations;
    this.dates = dates;
  }

  /** Returns what stands in a column for the value that an entry has, or does not have. */
  CellText cell(ViewResult.Column property, Column column, ViewResult.Cell cell) {
    String written = cell.text().orElse("");
    if (cell.value().isEmpty() && written.isBlank()) {
      return CellText.none(column.number());
    }
    // A text that does not match the type is shown as it is (plan/CONFIG.md §6).
    String text = cell.value().map(this::text).orElse(written);
    String full = cell.value().map(this::full).orElse(written);
    if (cell.isInvalid()) {
      String remark = mismatch(messages, property.type().word());
      return new CellText(
          text,
          full + "\n" + remark,
          messages.text("cell.described.invalid", column.label(), full, remark),
          column.number(),
          true,
          false);
    }
    return new CellText(
        text,
        full,
        messages.text("cell.described", column.label(), full),
        column.number(),
        false,
        cell.value().orElseThrow() instanceof TypedValue.Url);
  }

  /** Returns what is said of a value that does not match its type. */
  static String mismatch(Messages messages, String type) {
    return messages.text("property.mismatch", messages.text("property.invalid." + type));
  }

  /** Returns the short words for a value. */
  String text(TypedValue value) {
    return switch (value) {
      case TypedValue.Decimal decimal -> number(decimal.format());
      case TypedValue.Date(LocalDate date) -> dates.relative(date);
      case TypedValue.Url(String address) -> label(address);
      default -> value.format();
    };
  }

  /**
   * Returns the words for a total: those that a cell has for the same value, but for a duration,
   * which has the form that the preferences want for totals.
   */
  String text(Total total) {
    return total.type() == TypedProperty.Type.DURATION
        ? DurationWords.of(messages, durations, total.sum())
        : number(total.format());
  }

  /** Returns the words for the mean of a total, in the form of the total itself. */
  Optional<String> mean(Total total) {
    return total
        .mean()
        .map(value ->
            value instanceof TypedValue.Duration(long seconds)
                ? DurationWords.of(messages, durations, BigDecimal.valueOf(seconds))
                : text(value));
  }

  private String number(String plain) {
    return messages.decimal(plain);
  }

  private String full(TypedValue value) {
    return switch (value) {
      case TypedValue.Date(LocalDate date) -> dates.full(date);
      case TypedValue.Url(String address) -> address;
      default -> text(value);
    };
  }

  /** What tells one address of the web from another, without what they all have. */
  private static String label(String address) {
    String rest = WEB.matcher(address).replaceFirst("");
    return rest.length() > 1 && !rest.equals(address) && rest.endsWith("/")
        ? rest.substring(0, rest.length() - 1)
        : rest;
  }
}
