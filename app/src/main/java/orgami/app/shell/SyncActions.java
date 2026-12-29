package orgami.app.shell;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.SyncIndicator;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.session.Session;
import orgami.app.session.SyncRecord;
import orgami.app.session.SyncState;
import orgami.app.views.SyncLogSheet;
import orgami.app.views.SyncTexts;

/**
 * The synchronisation in the window: its two commands, which exist while {@code git.enabled} is
 * set, its state in the status bar, its log, and what to do about a failure. Used on the JavaFX
 * Application Thread.
 */
final class SyncActions {
  /** What the banners of failures are about, so that the next synchronisation takes them away. */
  private static final Path ABOUT = Path.of("git");

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final SyncTexts texts;
  private final SyncIndicator indicator;
  private final BooleanProperty enabled = new SimpleBooleanProperty();

  /** Null while it is closed. */
  private SyncLogSheet log;

  /**
   * @param ready whether a folder is open
   */
  SyncActions(MainWindow window, Session session, Messages messages, ObservableBooleanValue ready) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.texts = new SyncTexts(messages);
    Commands commands = window.commands();
    this.indicator =
        new SyncIndicator(
            messages.text(CommandId.SHOW_SYNC_LOG.messageKey()),
            commands.get(CommandId.SHOW_SYNC_LOG)::run);
    window.addStatus(indicator);

    commands.presentWhile(CommandId.SYNC, enabled);
    commands.presentWhile(CommandId.SHOW_SYNC_LOG, enabled);
    BooleanBinding idle =
        Bindings.createBooleanBinding(() -> state().running().isEmpty(), session.syncProperty());
    commands.on(
        CommandId.SYNC,
        session::synchronise,
        Bindings.and(ready, idle),
        messages.text("palette.reason.sync"));
    commands.on(
        CommandId.SHOW_SYNC_LOG,
        this::openLog,
        window.sheets().openProperty().not(),
        messages.text("palette.reason.sheet"));

    session.stateProperty().subscribe(_ -> show());
    session.syncProperty().addListener((_, before, after) -> follow(before, after));
  }

  private SyncState state() {
    return session.syncProperty().get();
  }

  private void follow(SyncState before, SyncState after) {
    if (before.running().isEmpty() && after.running().isPresent()) {
      window.banners().clearRefusals(ABOUT);
    }
    if (!before.records().equals(after.records())) {
      SyncRecord last = after.records().getFirst();
      if (!last.isGood()) {
        window
            .banners()
            .show(
                new Banner(
                    Banner.Tone.REFUSAL,
                    texts.outcome(last),
                    texts.help(last),
                    Optional.of(ABOUT),
                    List.of(
                        new Banner.Action(
                            messages.text(CommandId.SHOW_SYNC_LOG.messageKey()),
                            window.commands().get(CommandId.SHOW_SYNC_LOG)::run))));
      }
    }
    show();
  }

  private void show() {
    SyncState state = state();
    enabled.set(session.stateProperty().get().preferences().git().enabled());
    // One that runs is shown to its end, whatever the preferences say by then.
    if (enabled.get() || state.running().isPresent()) {
      indicator.show(
          texts.status(state, today(), zone()),
          state.running().isPresent(),
          state.running().isEmpty()
              && !state.records().isEmpty()
              && !state.records().getFirst().isGood());
    } else {
      indicator.hide();
    }
    if (log != null) {
      log.show(state, today(), zone());
    }
  }

  private void openLog() {
    SyncLogSheet sheet = new SyncLogSheet(messages, this::closeLog);
    log = sheet;
    sheet.show(state(), today(), zone());
    window.sheets().open(sheet);
  }

  private void closeLog() {
    SyncLogSheet sheet = log;
    log = null;
    if (sheet != null) {
      window.sheets().close(sheet);
    }
  }

  private LocalDate today() {
    return session.stateProperty().get().today();
  }

  private ZoneId zone() {
    return session.clock().getZone();
  }
}
