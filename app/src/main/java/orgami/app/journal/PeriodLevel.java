package orgami.app.journal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.calendar.DayMarker;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalPage.Note;
import orgami.app.journal.JournalPage.Periods;
import orgami.app.model.Filter;
import orgami.app.model.PropertyTotal;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.journal.DayJournal.EarlierTask;
import orgami.engine.journal.JournalPeriod;
import orgami.engine.journal.PeriodJournal;
import orgami.engine.journal.PeriodJournal.DayCell;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.JournalPreferences.StreamOrder;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences.PeriodMode;
import orgami.engine.preferences.Preferences;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The levels Week, Month and Year of the {@link JournalPage} (plan/UI.md §3): the {@link
 * PeriodColumn} at the left, the note of the period in the pane that the page has for the note of a
 * day, and under it the days of the period that have a note, one under another.
 *
 * <p>The figures are those of a {@link PeriodJournal}, made in the background; one that is not
 * wanted any more is dropped. Used on the JavaFX Application Thread.
 */
final class PeriodLevel {
  private static final Log LOG = Log.of(PeriodLevel.class);

  private record Asked(JournalPeriod period, Filter filter, SessionState state) {
    @Override
    public String toString() {
      return "Asked[" + period + "]";
    }
  }

  /** What was made in the background. */
  private record Made(PeriodJournal journal, List<PropertyTotal> properties) {
    @Override
    public String toString() {
      return "Made[" + journal + "]";
    }
  }

  private final Messages messages;
  private final Supplier<LocalDateTime> clock;
  private final Periods owner;
  private final PagePane pane;
  private final Runnable changed;
  private final Background.Slot slot;
  private final DayMarker marker;
  private final PeriodColumn column;
  private final DayStream stream;
  private final Label title = new Label();
  private final VBox days;
  private final ReadOnlyObjectWrapper<Optional<PeriodJournal>> shown =
      new ReadOnlyObjectWrapper<>(this, "journal", Optional.empty());
  private BiFunction<LocalDate, SessionState, List<EarlierTask>> earlier = (_, _) -> List.of();
  private Asked asked;

  /** The day by which the period was asked for. */
  private LocalDate day = LocalDate.MIN;

  /** The same as long as its row, which is to have the keys, is not there. */
  private Optional<LocalDate> awaited = Optional.empty();

  /** Grows with each question, so that one whose answer is not wanted any more ends early. */
  private volatile long questions;

  private boolean busy;
  private boolean failed;

  /**
   * @param changed is told when there are days to show, or none any more
   */
  PeriodLevel(
      Background background,
      Messages messages,
      Supplier<LocalDateTime> clock,
      PagePane pane,
      DayStream.Owner ofDays,
      Periods owner,
      Runnable changed) {
    this.messages = messages;
    this.clock = clock;
    this.pane = pane;
    this.owner = owner;
    this.changed = changed;
    this.slot = background.slot();
    column = new PeriodColumn(messages, this::open);
    marker =
        new DayMarker(
            background,
            column::setMarks,
            failure -> {
              failed = true;
              LOG.error("The marks of a period could not be found: {0}", LogValue.type(failure));
            });
    stream = new DayStream(background, messages, clock, ofDays);
    title.getStyleClass().addAll("page-links-title", "period-days-title");
    title.setMaxWidth(Double.MAX_VALUE);
    title.setText(messages.text("journal.period.days-title"));
    days = new VBox(title, stream);
    days.getStyleClass().add("period-days");
    VBox.setVgrow(stream, Priority.ALWAYS);
    days.setVisible(false);
  }

  // --- The parts of the page ------------------------------------------------------------------

  PeriodColumn column() {
    return column;
  }

  /** The days under the note; there is something in it if {@link #hasDays}. */
  VBox days() {
    return days;
  }

  boolean hasDays() {
    return shown.get().stream()
        .flatMap(journal -> journal.days().stream())
        .anyMatch(day -> day.inPeriod() && day.hasNote());
  }

  DayStream stream() {
    return stream;
  }

  /** The period that is in sight, once it is made; nothing while another one is awaited. */
  ReadOnlyObjectProperty<Optional<PeriodJournal>> journalProperty() {
    return shown.getReadOnlyProperty();
  }

  /** Has the title of the days start where the text of the page over them does. */
  void align(double width) {
    double side = pane.page().sideOf(width);
    VBox.setMargin(title, new Insets(0, side, 0, side));
  }

  void setEarlier(BiFunction<LocalDate, SessionState, List<EarlierTask>> value) {
    earlier = value;
    stream.setEarlier(value);
    if (asked != null) {
      load();
    }
  }

  // --- What is shown --------------------------------------------------------------------------

  /**
   * Shows a period in a state of the session.
   *
   * @param day the day by which it is asked for
   * @param closed whether an entry marks the day it was closed too
   */
  void show(
      JournalPeriod period, LocalDate day, Filter filter, SessionState state, boolean closed) {
    Asked wanted = new Asked(period, filter, state);
    boolean other = asked == null || !asked.period().equals(period);
    if (other || !day.equals(this.day)) {
      this.day = day;
      awaited = Optional.of(day);
      if (!other) {
        column.goTo(day);
      }
    }
    if (wanted.equals(asked)) {
      return;
    }
    asked = wanted;
    column.showPeriod(
        period,
        state.today(),
        filter.names(messages),
        state.preferences().notes().of(period.kind()).mode() != PeriodMode.OFF);
    if (other) {
      column.clear();
      shown.set(Optional.empty());
    }
    if (period.kind() != NotePeriod.YEAR) {
      marker.mark(
          period.firstShown(),
          period.lastShown(),
          new DayMarker.Source(state, filter, closed, DayMarker.ALL));
    }
    load();
  }

  /** Another level is shown: what is awaited is not wanted any more. */
  void leave() {
    if (busy) {
      questions++;
      slot.cancel();
      busy = false;
      asked = null;
    }
  }

  private void load() {
    Asked wanted = asked;
    if (wanted.state().content().roots().isEmpty()) {
      busy = false;
      return;
    }
    busy = true;
    long question = ++questions;
    PeriodJournal.Request request =
        request(wanted.period(), wanted.filter(), wanted.state(), clock.get(), earlier);
    slot.submit(
        () ->
            PeriodJournal.of(request, () -> question != questions)
                .map(journal ->
                    new Made(
                        journal,
                        PropertyTotal.of(
                            journal.properties(),
                            wanted.state().preferences(),
                            messages,
                            wanted.state().today()))),
        made ->
            made.ifPresent(one -> {
              busy = false;
              failed = false;
              show(one, wanted);
            }),
        failure -> {
          busy = false;
          failed = true;
          // The message of an exception may hold a text of a file.
          LOG.error("The figures of a period could not be made: {0}", LogValue.type(failure));
          shown.set(Optional.empty());
          column.clear();
          changed.run();
        });
  }

  /** What a period is made from, wherever it is shown. Its notes are only looked for. */
  static PeriodJournal.Request request(
      JournalPeriod period,
      Filter filter,
      SessionState state,
      LocalDateTime now,
      BiFunction<LocalDate, SessionState, List<EarlierTask>> earlier) {
    WorkspaceContent content = state.content();
    Preferences preferences = state.preferences();
    return new PeriodJournal.Request(
        period,
        content.listedFiles(),
        content.agenda(),
        preferences,
        content.index(),
        content.roots(),
        new NoteWriter(preferences, () -> "none"),
        state.today(),
        JournalDay.minute(now.toLocalTime()),
        filter.among(content.listedFiles(), preferences, state.today()),
        () -> earlier.apply(state.today(), state));
  }

  private void show(Made made, Asked wanted) {
    boolean first = shown.get().isEmpty();
    PeriodJournal journal = made.journal();
    column.show(
        journal, made.properties(), wanted.state().preferences(), wanted.state().today(), awaited);
    awaited = Optional.empty();
    shown.set(Optional.of(journal));
    LocalDate today = wanted.state().today();
    boolean written = hasDays();
    if (written) {
      // As in the days one under another: today is there without a note too.
      List<LocalDate> some =
          journal.days().stream()
              .filter(DayCell::inPeriod)
              .filter(day -> day.hasNote() || day.date().equals(today))
              .map(DayCell::date)
              .toList();
      stream.show(wanted.state(), wanted.filter(), some);
      if (first) {
        boolean newest =
            wanted.state().preferences().ui().journal().streamOrder() == StreamOrder.NEWEST_FIRST;
        stream.scrollTo(newest ? some.getLast() : some.getFirst());
      }
    }
    changed.run();
  }

  /** What a draft is of. */
  private record Draft(NotePeriod kind, LocalDate day) {}

  /**
   * Shows the note of the period in the place of the note of a day, pale as long as there is none,
   * or why there cannot be one.
   *
   * @param editor what it is written in, if it is written
   */
  void showNote(Optional<Node> editor) {
    JournalPeriod period = asked.period();
    NotePeriod kind = period.kind();
    SessionState state = asked.state();
    LocalDate day = period.dayOfNote();
    Note note = owner.note(kind, day, state);
    if (editor.isPresent()) {
      if (note instanceof Note.There(PageSubject subject)) {
        pane.showEditor(subject, editor.get(), state);
      } else {
        pane.showEditor(editor.get(), state);
      }
      return;
    }
    switch (note) {
      case Note.There(PageSubject subject) -> pane.show(subject, state);
      case Note.Missing() ->
          pane.showDraft(new Draft(kind, day), () -> owner.draft(kind, day, state), state);
      case Note.Refused(String reason) -> say(period, reason, "");
      case Note.None() -> {
        Button setting = new Button(messages.text("journal.off.open"));
        setting.getStyleClass().add("primary-button");
        setting.setAccessibleHelp(messages.text("journal.off.help"));
        setting.setOnAction(_ -> owner.showSetting(kind));
        say(
            period,
            messages.text("journal.period.off." + kind.word()),
            messages.text("journal.period.off"),
            setting);
      }
    }
  }

  /** The words that are there already stay, with the focus of their button. */
  private void say(JournalPeriod period, String text, String more, Node... actions) {
    String key = period.kind() + " " + period.first() + "\n" + text;
    if (pane.instead().filter(node -> key.equals(node.getUserData())).isPresent()) {
      return;
    }
    MessagePane message = new MessagePane(text, more, actions);
    message.setUserData(key);
    pane.showInstead(message);
  }

  /** Goes one level down, to the day, the week or the month of a row. */
  private void open(LocalDate day) {
    owner.open(
        switch (asked.period().kind()) {
          case WEEK -> JournalLevel.DAY;
          case MONTH -> JournalLevel.WEEK;
          case YEAR -> JournalLevel.MONTH;
        },
        day);
  }

  boolean isReady() {
    return !busy && asked != null && marker.isReady() && (!hasDays() || stream.isReady());
  }

  boolean hasFailed() {
    return failed || stream.hasFailed();
  }
}
