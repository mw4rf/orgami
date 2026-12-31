package orgami.app.model;

import java.util.ArrayList;
import java.util.List;
import orgami.app.i18n.Messages;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ReportPreferences;
import orgami.engine.report.DurationStyle;
import orgami.engine.report.Report;
import orgami.engine.report.ReportCsv;
import orgami.engine.report.ReportLabels;
import orgami.engine.report.ReportText;
import orgami.engine.view.ViewResult;

/**
 * The totals of a block of a view, ready to be copied or exported. Immutable.
 *
 * @param block its number in the view
 * @param title may be empty
 * @param style how durations are written
 * @param preferences how a file is written
 */
public record BlockReport(
    int block,
    String title,
    Report report,
    ReportLabels labels,
    DurationStyle style,
    ReportPreferences preferences) {
  /** Returns the reports of a view, one for each block that adds something up. */
  public static List<BlockReport> of(
      ViewResult result, Preferences preferences, Messages messages) {
    List<BlockReport> reports = new ArrayList<>();
    for (int i = 0; i < result.blocks().size(); i++) {
      ViewResult.Block block = result.blocks().get(i);
      if (block.report().isPresent()) {
        reports.add(
            new BlockReport(
                i,
                block.title(),
                block.report().get(),
                new ReportLabels(
                    messages.text("report.group"),
                    label(block.sum().orElseThrow(), messages),
                    messages.text("report.minutes"),
                    messages.text("report.entries"),
                    messages.text("report.invalid"),
                    messages.text("report.total"),
                    messages.text(ViewRows.missing(block))),
                DurationStyle.of(preferences),
                preferences.report()));
      }
    }
    return List.copyOf(reports);
  }

  /** Returns the name of what is added up. */
  static String label(ViewResult.Sum sum, Messages messages) {
    return sum.isClockedTime() ? messages.text("report.clocked") : sum.property().label();
  }

  /** Returns the text for the clipboard. */
  public String text() {
    return ReportText.of(report, labels, style);
  }

  /** Returns the content of a CSV file. */
  public byte[] csv() {
    return ReportCsv.bytes(report, labels, preferences, style);
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "BlockReport[" + block + ", lines=" + report.lines().size() + "]";
  }
}
