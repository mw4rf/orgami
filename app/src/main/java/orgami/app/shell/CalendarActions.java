package orgami.app.shell;

import java.util.List;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.control.Label;
import orgami.app.command.CommandId;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.session.CalendarOutcome;
import orgami.app.session.Session;
import orgami.app.views.CalendarTexts;

/**
 * The export of the calendar in the window: its command, which exists while {@code ical.enabled} is
 * set, and its result. Used on the JavaFX Application Thread.
 */
final class CalendarActions {
  private final MainWindow window;
  private final Session session;
  private final CalendarTexts texts;
  private final Label status = new Label();
  private final BooleanProperty enabled = new SimpleBooleanProperty();
  private final BooleanProperty running = new SimpleBooleanProperty();

  /**
   * @param ready whether a folder is open
   */
  CalendarActions(
      MainWindow window, Session session, Messages messages, ObservableBooleanValue ready) {
    this.window = window;
    this.session = session;
    this.texts = new CalendarTexts(messages);
    status.getStyleClass().add("calendar-status");
    status.setMinWidth(0);
    status.visibleProperty().bind(enabled.and(status.textProperty().isNotEmpty()));
    status.managedProperty().bind(status.visibleProperty());
    window.addStatus(status);

    window.commands().presentWhile(CommandId.EXPORT_CALENDAR, enabled);
    window
        .commands()
        .on(
            CommandId.EXPORT_CALENDAR,
            this::export,
            Bindings.and(ready, running.not()),
            messages.text("palette.reason.calendar"));
    session.stateProperty().subscribe(state -> enabled.set(state.preferences().ical().enabled()));
  }

  private void export() {
    running.set(true);
    status.setText("");
    window.banners().clear(Banner.Subject.Kind.CALENDAR);
    session.exportCalendar(this::show);
  }

  private void show(CalendarOutcome outcome) {
    running.set(false);
    status.setText(texts.outcome(outcome));
    if (!(outcome instanceof CalendarOutcome.Exported)) {
      window
          .banners()
          .show(
              new Banner(
                  Banner.Tone.REFUSAL,
                  Banner.Subject.of(Banner.Subject.Kind.CALENDAR),
                  texts.outcome(outcome),
                  texts.help(outcome),
                  List.of()));
    }
  }
}
