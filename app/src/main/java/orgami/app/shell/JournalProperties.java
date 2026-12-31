package orgami.app.shell;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.value.ObservableValue;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalDay;
import orgami.app.journal.JournalLevel;
import orgami.app.journal.JournalNote;
import orgami.app.journal.JournalPage;
import orgami.app.journal.NoteProperties;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.views.WriterChanges;
import orgami.app.work.Background;
import orgami.engine.journal.DayProperties;

/**
 * The properties of the day in the window: the line in the head of the note, how a value of it is
 * written, and the command that goes to it. Used on the JavaFX Application Thread.
 */
final class JournalProperties {
  /**
   * The window around the page.
   *
   * @param leave runs something once the text that is edited may be left
   * @param save has the text that is edited in its file, as {@link NoteActions#saveBefore}
   * @param inSight whether the page of the Journal is
   * @param ready whether the files are read
   * @param level how much of the journal is shown, as {@link JournalLevel#word}
   */
  record Surroundings(
      Consumer<Runnable> leave,
      Consumer<BiConsumer<Boolean, String>> save,
      ObservableValue<Boolean> inSight,
      ObservableValue<Boolean> ready,
      ObservableValue<String> level) {}

  private final JournalPage page;
  private final NoteProperties line;
  private final Messages messages;
  private final NotebookActions notebook;
  private final WriterChanges changes;
  private final ReadOnlyObjectProperty<SessionState> state;
  private final Surroundings around;

  JournalProperties(
      JournalPage page,
      JournalNote note,
      Background background,
      Messages messages,
      Commands commands,
      NotebookActions notebook,
      Session session,
      Surroundings around) {
    this.page = page;
    this.messages = messages;
    this.notebook = notebook;
    this.state = session.stateProperty();
    this.changes = new WriterChanges(session.writer(), state::get, messages);
    this.around = around;
    this.line = new NoteProperties(background, messages, new LineOwner());
    note.setDayProperties(line);
    commands.on(
        CommandId.EDIT_DAY_PROPERTIES,
        this::edit,
        Bindings.createObjectBinding(
            this::obstacle,
            around.inSight(),
            around.ready(),
            around.level(),
            page.dayProperty(),
            state));
  }

  private final class LineOwner implements NoteProperties.Owner {
    @Override
    public List<DayProperties.Value> values(LocalDate day, SessionState now) {
      return notebook.properties(day, now);
    }

    @Override
    public Optional<String> obstacle(LocalDate day, SessionState now) {
      return JournalProperties.this.obstacle(day, now);
    }

    @Override
    public void leave(Runnable then) {
      around.leave().accept(then);
    }

    /** What is typed in the note goes to its file first, else it would be older than the file. */
    @Override
    public void write(LocalDate day, String key, Optional<String> value, Runnable done) {
      around
          .save()
          .accept((saved, why) -> {
            if (saved) {
              notebook.setProperty(day, key, value, done);
            } else {
              // Any other reason is told already.
              notebook.refuseIfTold(
                  why.isEmpty() ? "" : messages.text("journal.property.save-first"));
              done.run();
            }
          });
    }
  }

  /** Why nothing can be written for a day, or for the file that its note would be in. */
  private Optional<String> obstacle(LocalDate day, SessionState now) {
    if (now.preferences().safety().dryRun()) {
      return Optional.of(messages.text("write.blocked.dry-run"));
    }
    return notebook
        .ofDay(day, now)
        .flatMap(note ->
            switch (note) {
              case NotebookActions.OfDay.There there -> changes.obstacle(there.passage().path());
              case NotebookActions.OfDay.Missing(var file) -> changes.obstacle(file);
              case NotebookActions.OfDay.Refused(String reason) -> Optional.of(reason);
            });
  }

  // --- The command -----------------------------------------------------------

  private Optional<String> obstacle() {
    if (!around.ready().getValue()) {
      return Optional.of(messages.text("palette.reason.no-folder"));
    }
    if (!around.inSight().getValue()) {
      return Optional.of(messages.text("palette.reason.no-journal"));
    }
    Optional<LocalDate> day = page.day().map(JournalDay::day);
    if (page.level() != JournalLevel.DAY || day.isEmpty()) {
      return Optional.of(messages.text("palette.reason.no-one-day"));
    }
    SessionState now = state.get();
    if (!notebook.dailyProperty().get()) {
      return Optional.of(messages.text("journal.off"));
    }
    List<String> names = now.preferences().notes().daily().properties();
    if (names.isEmpty()) {
      return Optional.of(messages.text("palette.reason.no-day-properties"));
    }
    if (names.stream().allMatch(name -> NoteProperties.isReadOnly(now.preferences(), name))) {
      return Optional.of(messages.text("palette.reason.fixed-day-properties"));
    }
    return obstacle(day.get(), now);
  }

  /** The head is that of the note: the page of an entry in its place is left first. */
  private void edit() {
    if (page.isEntryOpen()) {
      around
          .leave()
          .accept(() -> {
            page.showNote();
            line.focusFirst();
          });
    } else {
      line.focusFirst();
    }
  }
}
