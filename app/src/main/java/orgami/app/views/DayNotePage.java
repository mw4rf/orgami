package orgami.app.views;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import javafx.beans.property.ObjectProperty;
import javafx.scene.Node;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.SideColumn;
import orgami.app.i18n.Messages;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.model.RowIntent;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.preferences.NotePeriod;

/**
 * The page of the note of a day: its text, which is given to it, and beside it the agenda of the
 * day under the links to the notes of its week, its month and its year. In a page without room for
 * both, the agenda is under the text. Used on the JavaFX Application Thread.
 */
public final class DayNotePage {
  private final StackPane text = new StackPane();
  private final DayNotePane periods;
  private final ListPage agenda;
  private final SideColumn page;

  /**
   * @param openPeriod the notes that the links lead to
   * @param handler receives the intents that concern the entries of the agenda
   */
  public DayNotePage(
      Background background, Messages messages, PeriodNotes openPeriod, RowIntent.Handler handler) {
    // It has the links only: the note of the day itself is on the page.
    periods = new DayNotePane(background, messages, _ -> {}, _ -> {}, openPeriod);
    agenda = new ListPage(background, messages, handler);
    VBox side = new VBox(periods, agenda.node());
    side.getStyleClass().add("day-agenda");
    VBox.setVgrow(agenda.node(), Priority.ALWAYS);
    page = new SideColumn(text, side, messages.text("notes.day.agenda-width"), 1);
    page.getStyleClass().add("day-note-page");
  }

  public Node node() {
    return page;
  }

  /** The width that the user has given to the agenda beside the note; empty until then. */
  public ObjectProperty<OptionalDouble> agendaWidthProperty() {
    return page.chosenWidthProperty();
  }

  /** Puts the note, or why there is none, on the page. */
  public void setText(Node node) {
    if (!text.getChildren().equals(List.of(node))) {
      text.getChildren().setAll(node);
    }
  }

  /** Sets where the events of the calendar of the system come from. */
  public void setEvents(EventSource value) {
    agenda.setEvents(value);
  }

  /** Shows what a state of the session has beside the note of a day. */
  public void show(LocalDate day, Filter filter, SessionState state) {
    periods.show(
        new DayNotePane.Wanted(Optional.empty(), List.of(NotePeriod.values()), day), state);
    agenda.show(DayView.request(day, filter, state));
  }

  /** The agenda of the day. */
  public ListPage agenda() {
    return agenda;
  }

  /** The links to the notes of the week, the month and the year. */
  public DayNotePane periods() {
    return periods;
  }
}
