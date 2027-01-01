package orgami.app.views;

import java.time.LocalDate;
import java.time.temporal.IsoFields;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.preferences.NotePeriod;

/**
 * What a view says of the notes of the week, the month and the year of a day. It reads a state of
 * the session and nothing else, on any thread.
 */
public final class PeriodNotes {
  /**
   * The note of a period, for a link or a header.
   *
   * @param start the first day of the period
   * @param title such as {@code Week 53}, {@code December} or {@code 2026}
   * @param exists whether there is one
   * @param open opens it, and creates it first, after the question for its folder, if there is
   *     none; for the JavaFX Application Thread
   */
  public record PeriodNote(
      NotePeriod period, LocalDate start, String title, boolean exists, Runnable open) {}

  private final Messages messages;
  private final BiConsumer<NotePeriod, LocalDate> open;
  private BooleanSupplier inJournal = () -> false;

  /**
   * @param open opens the note of the period that a day is in, and creates it first if there is
   *     none
   */
  public PeriodNotes(Messages messages, BiConsumer<NotePeriod, LocalDate> open) {
    this.messages = Objects.requireNonNull(messages);
    this.open = Objects.requireNonNull(open);
  }

  /**
   * Sets what says whether the notes are opened at their level of the Journal, where nothing is
   * created by going there: what the links are called follows.
   */
  public void setInJournal(BooleanSupplier value) {
    inJournal = Objects.requireNonNull(value);
  }

  /** Says what a link to a note does. On the JavaFX Application Thread. */
  String said(PeriodNote note) {
    return inJournal.getAsBoolean()
        ? messages.text(
            "notes.period.show",
            note.title(),
            messages.text("journal.period.open." + note.period().word()))
        : messages.text(note.exists() ? "notes.period.open" : "notes.period.create", note.title());
  }

  /** Returns the note of the ISO week of a day; nothing if the preferences want none. */
  public Optional<PeriodNote> week(LocalDate day, SessionState state) {
    return of(NotePeriod.WEEK, day, state);
  }

  /** Returns the note of the month of a day; nothing if the preferences want none. */
  public Optional<PeriodNote> month(LocalDate day, SessionState state) {
    return of(NotePeriod.MONTH, day, state);
  }

  /** Returns the note of the year of a day; nothing if the preferences want none. */
  public Optional<PeriodNote> year(LocalDate day, SessionState state) {
    return of(NotePeriod.YEAR, day, state);
  }

  /** Returns the notes of some periods, those that the preferences want. */
  Stream<PeriodNote> of(List<NotePeriod> periods, LocalDate day, SessionState state) {
    return periods.stream().flatMap(period -> of(period, day, state).stream());
  }

  private Optional<PeriodNote> of(NotePeriod period, LocalDate day, SessionState state) {
    if (!(state.phase() instanceof Ready) || state.content().roots().isEmpty()) {
      return Optional.empty();
    }
    // Nothing is made of this plan, so its identifier is never seen.
    return new NoteWriter(state.preferences(), () -> "none")
        .periodic(period, state.content().index(), state.content().roots(), day)
        .map(note ->
            new PeriodNote(
                period,
                period.start(day),
                title(period, day),
                note instanceof DailyNote.InFile || note instanceof DailyNote.AtHeading,
                () -> open.accept(period, day)));
  }

  private String title(NotePeriod period, LocalDate day) {
    return switch (period) {
      case WEEK ->
          messages.text("months.week", String.valueOf(day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)));
      case MONTH -> new DateWords(messages, day).monthName(day);
      case YEAR -> String.valueOf(day.getYear());
    };
  }
}
