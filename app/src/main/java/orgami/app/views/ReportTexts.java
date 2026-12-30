package orgami.app.views;

import static orgami.store.ExportFile.Reason.FILE_NAME;

import java.util.Locale;
import java.util.Optional;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.session.ReportOutcome;
import orgami.app.session.ReportOutcome.Exported;
import orgami.app.session.ReportOutcome.Failed;
import orgami.app.session.ReportOutcome.NotStarted;
import orgami.app.session.ReportOutcome.Refused;

/** The words for the exports of reports. */
public final class ReportTexts {
  private final Messages messages;

  public ReportTexts(Messages messages) {
    this.messages = messages;
  }

  /** Returns one line for the status bar. */
  public String outcome(ReportOutcome outcome) {
    return outcome instanceof Exported(var file)
        ? messages.text("report.exported", file.getFileName().toString())
        : messages.text("report.failed", reason(outcome));
  }

  private String reason(ReportOutcome outcome) {
    Optional<String> ofName =
        outcome instanceof Refused(var file, var why) && why == FILE_NAME
            ? Phrases.ofName(file, messages)
            : Optional.empty();
    return ofName.orElseGet(() -> messages.text("report.reason." + key(outcome)));
  }

  /** Returns what the user can do about an export that failed. */
  public String help(ReportOutcome outcome) {
    String file =
        switch (outcome) {
          case Exported(var path) -> path.toString();
          case Refused(var path, _) -> path.toString();
          case Failed(var path, _) -> path.toString();
          case NotStarted _ -> "";
        };
    return outcome instanceof Exported ? file : messages.text("report.help." + key(outcome), file);
  }

  private static String key(ReportOutcome outcome) {
    return switch (outcome) {
      case Exported _ -> throw new IllegalArgumentException("no failure");
      case NotStarted(var reason) -> key(reason);
      case Refused(_, var reason) -> key(reason);
      case Failed(_, boolean certain) -> certain ? "not-written" : "not-confirmed";
    };
  }

  private static String key(Enum<?> reason) {
    return reason.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
