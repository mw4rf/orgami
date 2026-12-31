package orgami.engine.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import orgami.engine.preferences.ReportPreferences;
import orgami.engine.preferences.ReportPreferences.Separator;
import orgami.engine.preferences.TypedProperty.Type;

/**
 * A report as CSV (RFC 4180): a line of headers, one line per group and the total, each ended by CR
 * LF. The preferences choose the separator, a comma if they say nothing. Pure; the caller writes
 * the file.
 *
 * <p>The columns are the name of the group, the sum as {@link Total#format(DurationStyle)} writes
 * it, for a duration the same sum as a number of minutes, which a spreadsheet can add up, then the
 * number of entries and that of invalid values. Numbers have no separator of thousands, and a point
 * before the decimals. A report without grouping has the total only.
 *
 * <p><b>Formulas.</b> A spreadsheet takes a field that starts with {@code =}, {@code +}, {@code -}
 * or {@code @} for a formula, even between quotes, so that a text of a file could make it run
 * something. Such a name gets an apostrophe in front if it is a text of the workspace: a category,
 * a tag, a title, a value of a property that is no number. Another program that reads the file sees
 * the apostrophe. Numbers and labels are left as they are.
 */
public final class ReportCsv {
  private static final String BYTE_ORDER_MARK = "\ufeff";
  private static final BigDecimal MINUTE = BigDecimal.valueOf(60);

  /** Of the minutes: seconds have no exact decimal. */
  private static final int DECIMALS = 4;

  private ReportCsv() {}

  /**
   * Returns the content of the file, in UTF-8. It starts with a byte order mark, {@code EF BB BF},
   * only if the preferences ask for the one by which some spreadsheets recognise the encoding.
   */
  public static byte[] bytes(
      Report report, ReportLabels labels, ReportPreferences preferences, DurationStyle style) {
    String text = text(report, labels, preferences.csvSeparator(), style);
    return (preferences.csvByteOrderMark() ? BYTE_ORDER_MARK + text : text)
        .getBytes(StandardCharsets.UTF_8);
  }

  /** Returns the same as text. It holds names of groups, so it never goes to a log. */
  public static String text(
      Report report, ReportLabels labels, Separator separator, DurationStyle style) {
    char between = separator.character();
    boolean duration = report.total().type() == Type.DURATION;
    List<String> headers = new ArrayList<>(List.of(labels.group(), labels.sum()));
    if (duration) {
      headers.add(labels.minutes());
    }
    headers.add(labels.entries());
    headers.add(labels.invalid());

    StringBuilder text = new StringBuilder(record(headers, between));
    for (Report.Line line : report.lines()) {
      if (!ReportNames.isWhole(line)) {
        String name = ReportNames.of(line.key(), labels);
        text.append(
            record(
                fields(
                    ReportNames.isWritten(line.key()) ? harmless(name) : name, line.total(), style),
                between));
      }
    }
    return text.append(record(fields(labels.total(), report.total(), style), between)).toString();
  }

  private static List<String> fields(String name, Total total, DurationStyle style) {
    List<String> fields = new ArrayList<>(List.of(name, total.format(style)));
    if (total.type() == Type.DURATION) {
      fields.add(
          total
              .sum()
              .divide(MINUTE, DECIMALS, RoundingMode.HALF_UP)
              .stripTrailingZeros()
              .toPlainString());
    }
    fields.add(Integer.toString(total.entries()));
    fields.add(Integer.toString(total.invalid().size()));
    return fields;
  }

  private static String harmless(String text) {
    return !text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0 ? "'" + text : text;
  }

  private static String record(List<String> fields, char separator) {
    return fields.stream()
        .map(field -> field(field, separator))
        .collect(Collectors.joining(String.valueOf(separator), "", "\r\n"));
  }

  private static String field(String text, char separator) {
    boolean quoted =
        text.chars().anyMatch(c -> c == separator || c == '"' || c == '\r' || c == '\n');
    return quoted ? '"' + text.replace("\"", "\"\"") + '"' : text;
  }
}
