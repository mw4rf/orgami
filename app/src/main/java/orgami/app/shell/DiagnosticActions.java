package orgami.app.shell;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.animation.PauseTransition;
import javafx.application.ColorScheme;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.util.Duration;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.model.DiagnosticFacts;
import orgami.app.model.DiagnosticReport;
import orgami.app.model.SettingsSummary;
import orgami.app.platform.FileCalendar;
import orgami.app.platform.SystemVersions;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SyncState;
import orgami.app.work.Background;
import orgami.app.write.Incident;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The command that puts what a report for a bug needs on the clipboard. Nothing is sent: the user
 * sees the text where it is pasted. Used on the JavaFX Application Thread.
 */
final class DiagnosticActions {
  private static final Log LOG = Log.of(DiagnosticActions.class);
  private static final int LOG_LINES = 200;
  private static final int LONGEST_WAIT_SECONDS = 5;

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final Supplier<FileCalendar.Report> calendars;
  private final Background.Slot slot;
  private final Label status = new Label();
  private final PauseTransition shown = new PauseTransition(Duration.seconds(10));

  /**
   * @param calendars what was read of the calendar files
   */
  DiagnosticActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      Supplier<FileCalendar.Report> calendars) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.calendars = calendars;
    this.slot = background.slot();
    status.getStyleClass().add("diagnostics-status");
    status.setMinWidth(0);
    status.visibleProperty().bind(status.textProperty().isNotEmpty());
    status.managedProperty().bind(status.visibleProperty());
    shown.setOnFinished(_ -> status.setText(""));
    window.addStatus(status);
    window.commands().on(CommandId.COPY_DIAGNOSTICS, this::copy);
  }

  private void copy() {
    SessionState state = session.stateProperty().get();
    SyncState sync = session.syncProperty().get();
    List<Incident> incidents = session.writer().incidents();
    FileCalendar.Report files = calendars.get();
    boolean dark = window.stage().getScene().getPreferences().getColorScheme() == ColorScheme.DARK;
    slot.submit(
        () ->
            DiagnosticReport.of(
                new DiagnosticFacts(
                    session.clock().instant(),
                    SystemVersions.current(),
                    messages.language(),
                    state.preferences().ui().theme(),
                    dark,
                    SettingsSummary.of(state.preferences()),
                    Stream.concat(
                            DiagnosticFacts.counts(state, sync).stream(),
                            DiagnosticFacts.calendarFiles(
                                files.files(), files.faults().size(), files.events())
                                .stream())
                        .toList(),
                    incidents,
                    sync.records(),
                    // A drive that does not answer must not keep the rest away.
                    Log.tail(LOG_LINES)
                        .completeOnTimeout(List.of(), LONGEST_WAIT_SECONDS, TimeUnit.SECONDS)
                        .join())),
        this::put,
        failure -> {
          LOG.error("The diagnostics could not be made: {0}", LogValue.type(failure));
          say("diagnostics.not-copied");
        });
  }

  private void put(String text) {
    ClipboardContent content = new ClipboardContent();
    content.putString(text);
    say(
        Clipboard.getSystemClipboard().setContent(content)
            ? "diagnostics.copied"
            : "diagnostics.not-copied");
  }

  private void say(String key) {
    status.setText(messages.text(key));
    shown.playFromStart();
  }
}
