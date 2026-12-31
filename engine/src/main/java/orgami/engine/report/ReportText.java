package orgami.engine.report;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A report as plain text for the clipboard: a line of headers, one line per group and the total,
 * each ended by LF. Pure.
 *
 * <p>The columns are the name of the group, the sum as {@link Total#format(DurationStyle)} writes
 * it, the number of entries and that of invalid values. They are aligned with spaces for a font of
 * fixed width. Widths count code points, so a line with wide characters or combining marks is not
 * aligned on a screen. Numbers have no separator of thousands, and a point before the decimals. A
 * report without grouping has the total only.
 */
public final class ReportText {
  private static final String GAP = "  ";

  /** A tab has no fixed width, and a line break would make two lines of one. */
  private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\u2028\\u2029]");

  private ReportText() {}

  /** Returns the text. It holds names of groups, so it never goes to a log. */
  public static String of(Report report, ReportLabels labels, DurationStyle style) {
    List<List<String>> rows = new ArrayList<>();
    rows.add(row(labels.group(), labels.sum(), labels.entries(), labels.invalid()));
    for (Report.Line line : report.lines()) {
      if (!ReportNames.isWhole(line)) {
        rows.add(row(ReportNames.of(line.key(), labels), line.total(), style));
      }
    }
    rows.add(row(labels.total(), report.total(), style));

    int[] widths = new int[rows.getFirst().size()];
    for (List<String> row : rows) {
      for (int i = 0; i < widths.length; i++) {
        widths[i] = Math.max(widths[i], width(row.get(i)));
      }
    }
    StringBuilder text = new StringBuilder();
    for (List<String> row : rows) {
      text.append(row.getFirst()).append(spaces(widths[0] - width(row.getFirst())));
      for (int i = 1; i < widths.length; i++) {
        text.append(GAP).append(spaces(widths[i] - width(row.get(i)))).append(row.get(i));
      }
      text.append('\n');
    }
    return text.toString();
  }

  private static List<String> row(String name, Total total, DurationStyle style) {
    return row(
        name,
        total.format(style),
        Integer.toString(total.entries()),
        Integer.toString(total.invalid().size()));
  }

  private static List<String> row(String... cells) {
    return List.of(cells).stream().map(cell -> CONTROL.matcher(cell).replaceAll(" ")).toList();
  }

  private static int width(String text) {
    return text.codePointCount(0, text.length());
  }

  private static String spaces(int count) {
    return " ".repeat(count);
  }
}
