package orgami.engine.report;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import orgami.engine.ical.PlainTitle;
import orgami.engine.index.EntryInfo;
import orgami.engine.properties.TypedValue;
import orgami.engine.query.GroupKey;

/**
 * The names of groups outside the application, the same in every language: {@code 2026-12-02},
 * {@code 2026-12}, values as a property is written, files without their folder.
 */
final class ReportNames {
  private ReportNames() {}

  static String of(GroupKey key, ReportLabels labels) {
    return switch (key) {
      case GroupKey.Everything _ -> labels.total();
      case GroupKey.Day(LocalDate date) -> date.toString();
      case GroupKey.Month(YearMonth month) -> month.toString();
      case GroupKey.Value(TypedValue value) -> value.format();
      case GroupKey.Named(String name) -> name;
      case GroupKey.InFile(Path path) -> path.getFileName().toString();
      case GroupKey.Under(EntryInfo parent) -> PlainTitle.of(parent);
      case GroupKey.Missing _ -> labels.missing();
    };
  }

  /** Returns whether the name is a text that somebody wrote in the workspace. */
  static boolean isWritten(GroupKey key) {
    return switch (key) {
      case GroupKey.Named _, GroupKey.InFile _, GroupKey.Under _ -> true;
      case GroupKey.Value(TypedValue value) ->
          switch (value) {
            case TypedValue.Text _, TypedValue.Choice _, TypedValue.Url _ -> true;
            case TypedValue.Whole _,
                TypedValue.Decimal _,
                TypedValue.Duration _,
                TypedValue.Date _,
                TypedValue.Identifier _ ->
                false;
          };
      case GroupKey.Everything _, GroupKey.Day _, GroupKey.Month _, GroupKey.Missing _ -> false;
    };
  }

  /** Returns whether the only group is the whole, which the line of the total already gives. */
  static boolean isWhole(Report.Line line) {
    return line.key() instanceof GroupKey.Everything;
  }
}
