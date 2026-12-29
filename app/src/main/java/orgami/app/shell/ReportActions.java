package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import javafx.animation.PauseTransition;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.util.Duration;
import orgami.app.command.CommandId;
import orgami.app.controls.DaysSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.BlockReport;
import orgami.app.model.PeriodMark;
import orgami.app.platform.FileSaver;
import orgami.app.session.ReportOutcome;
import orgami.app.session.Session;
import orgami.app.views.ListPage;
import orgami.app.views.ReportTexts;
import orgami.engine.view.Views;

/**
 * The totals of the view that is shown: copied, exported, and for the days that the user chooses.
 * The commands exist while a view of the preferences adds something up. Used on the JavaFX
 * Application Thread.
 */
final class ReportActions {
  /** What the banners of failures are about, so that the next export takes them away. */
  private static final Path ABOUT = Path.of("report");

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final ListPage list;
  private final ReportTexts texts;
  private final Label status = new Label();
  private final PauseTransition said = new PauseTransition(Duration.seconds(10));
  private final BooleanProperty running = new SimpleBooleanProperty();
  private FileSaver saver = (_, _, _, _) -> {};

  /**
   * @param listed whether the window shows the list
   */
  ReportActions(
      MainWindow window,
      Session session,
      Messages messages,
      ListPage list,
      ObservableBooleanValue listed) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.list = list;
    this.texts = new ReportTexts(messages);
    status.getStyleClass().add("report-status");
    status.setMinWidth(0);
    status.visibleProperty().bind(status.textProperty().isNotEmpty());
    status.managedProperty().bind(status.visibleProperty());
    said.setOnFinished(_ -> status.setText(""));
    window.addStatus(status);

    BooleanProperty wanted = new SimpleBooleanProperty();
    session
        .stateProperty()
        .subscribe(state ->
            wanted.set(
                Views.of(state.preferences()).stream()
                    .flatMap(view -> view.blocks().stream())
                    .anyMatch(block -> block.sum().isPresent())));
    var any =
        Bindings.createBooleanBinding(
            () -> listed.get() && !list.reportsProperty().get().isEmpty(),
            listed,
            list.reportsProperty());
    String reason = messages.text("palette.reason.report");
    window.commands().presentWhile(CommandId.COPY_REPORT, wanted);
    window.commands().presentWhile(CommandId.EXPORT_REPORT, wanted);
    window.commands().on(CommandId.COPY_REPORT, this::copy, any, reason);
    window
        .commands()
        .on(CommandId.EXPORT_REPORT, this::export, Bindings.and(any, running.not()), reason);
    list.setOnChooseDays(this::chooseDays);
  }

  /** Sets what asks where a report goes. Until then nothing asks, and nothing is exported. */
  void setFileSaver(FileSaver value) {
    saver = value;
  }

  private void copy() {
    list.report()
        .ifPresent(report -> {
          ClipboardContent content = new ClipboardContent();
          content.putString(report.text());
          boolean done = Clipboard.getSystemClipboard().setContent(content);
          say(
              !done
                  ? messages.text("report.not-copied")
                  : isOneOfSeveral(report)
                      ? messages.text("report.copied.one", report.title())
                      : messages.text("report.copied"));
        });
  }

  /** Whether the user must be told which of the reports of the view it is. */
  private boolean isOneOfSeveral(BlockReport report) {
    return list.reportsProperty().get().size() > 1 && !report.title().isEmpty();
  }

  private void export() {
    window.banners().clearRefusals(ABOUT);
    if (session.stateProperty().get().preferences().safety().dryRun()) {
      // Before the user looks for a place in vain. The session asks again.
      show(new ReportOutcome.NotStarted(ReportOutcome.Reason.DRY_RUN));
      return;
    }
    list.report()
        .ifPresent(report -> {
          // What is in sight now, whatever changes while the dialog is open.
          byte[] content = report.csv();
          String title =
              isOneOfSeveral(report)
                  ? messages.text("report.save.one", report.title())
                  : messages.text("report.save");
          saver.choose(
              window.stage(),
              title,
              messages.text("report.file"),
              chosen -> {
                running.set(true);
                session.exportReport(chosen.file(), chosen.replaces(), content, this::show);
              });
        });
  }

  private void show(ReportOutcome outcome) {
    running.set(false);
    say(texts.outcome(outcome));
    if (!(outcome instanceof ReportOutcome.Exported)) {
      window
          .banners()
          .show(
              new Banner(
                  Banner.Tone.REFUSAL,
                  texts.outcome(outcome),
                  texts.help(outcome),
                  Optional.of(ABOUT),
                  List.of()));
    }
  }

  private void say(String text) {
    status.setText(text);
    said.playFromStart();
  }

  private void chooseDays(int block, PeriodMark shown) {
    DaysSheet[] sheet = new DaysSheet[1];
    sheet[0] =
        new DaysSheet(
            messages,
            session.stateProperty().get().today(),
            shown.days(),
            days -> {
              window.sheets().close(sheet[0]);
              days.ifPresent(
                  some -> list.changePeriod(block, PeriodMark.range(some.first(), some.last())));
            });
    window.sheets().open(sheet[0]);
  }
}
