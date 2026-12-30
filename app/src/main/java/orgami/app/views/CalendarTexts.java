package orgami.app.views;

import static orgami.store.ExportFile.Reason.FILE_NAME;

import java.nio.file.Path;
import java.util.Locale;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.session.CalendarOutcome;
import orgami.app.session.CalendarOutcome.Exported;
import orgami.app.session.CalendarOutcome.Failed;
import orgami.app.session.CalendarOutcome.InvalidQuery;
import orgami.app.session.CalendarOutcome.NotStarted;
import orgami.app.session.CalendarOutcome.Refused;

/** The words for the exports of the calendar. */
public final class CalendarTexts {
  private final Messages messages;

  public CalendarTexts(Messages messages) {
    this.messages = messages;
  }

  /** Returns one line for the status bar. */
  public String outcome(CalendarOutcome outcome) {
    return switch (outcome) {
      case Exported(Path file, int events, int unevaluated) -> {
        String done =
            messages.text(
                "calendar.exported",
                messages.count("calendar.events", events),
                file.getFileName().toString());
        yield unevaluated == 0
            ? done
            : messages.text(
                "calendar.with-left-out",
                done,
                messages.count("calendar.unevaluated", unevaluated));
      }
      case NotStarted _, InvalidQuery _, Refused _, Failed _ ->
          messages.text("calendar.failed", reason(outcome));
    };
  }

  /** Returns what the user can do about an export that failed. */
  public String help(CalendarOutcome outcome) {
    return switch (outcome) {
      case Exported(Path file, _, _) -> file.toString();
      case NotStarted(CalendarOutcome.Reason reason) ->
          messages.text("calendar.help." + key(reason));
      case InvalidQuery _ -> messages.text("calendar.help.invalid-query");
      case Refused(Path file, var reason) ->
          messages.text("calendar.help." + key(reason), file.toString());
      case Failed(Path file, boolean certain) ->
          messages.text("calendar.help." + failed(certain), file.toString());
    };
  }

  private String reason(CalendarOutcome outcome) {
    return switch (outcome) {
      case Exported _ -> "";
      case NotStarted(CalendarOutcome.Reason reason) ->
          messages.text("calendar.reason." + key(reason));
      case InvalidQuery(var error) ->
          messages.text("calendar.reason.invalid-query", messages.text(error.kind().key()));
      case Refused(Path file, var reason) when reason == FILE_NAME ->
          Phrases.ofName(file, messages)
              .orElseGet(() -> messages.text("calendar.reason.file-name"));
      case Refused(_, var reason) -> messages.text("calendar.reason." + key(reason));
      case Failed(_, boolean certain) -> messages.text("calendar.reason." + failed(certain));
    };
  }

  private static String failed(boolean certain) {
    return certain ? "not-written" : "not-confirmed";
  }

  private static String key(Enum<?> reason) {
    return reason.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}
