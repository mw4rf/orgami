package orgami.app.shell;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Side;
import javafx.scene.Node;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.NoteSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.InspectorModel;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.RowIntent;
import orgami.app.session.SessionState;
import orgami.app.views.InspectorPane;
import orgami.app.views.ListPage;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.Change;
import orgami.app.write.EntryEdits;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.settings.KeywordSequence;
import orgami.engine.settings.TodoKeywords;
import orgami.store.WriteResult;

/**
 * What the user does to entries, from a list, the inspector or the menus, and what the window says
 * of it. It gives every change to the {@link Writer}; what is shown changes only with the state of
 * the session. Used on the JavaFX Application Thread.
 */
final class EntryActions {
  private final MainWindow window;
  private final Writer writer;
  private final Messages messages;
  private final WriteBanners banners;
  private final InspectorPane inspector;

  EntryActions(MainWindow window, Writer writer, Background background, Messages messages) {
    this.window = window;
    this.writer = writer;
    this.messages = messages;
    this.banners = new WriteBanners(messages, writer::submitOverriding);
    this.inspector =
        new InspectorPane(
            background,
            messages,
            EntryEdits.AVAILABLE,
            new InspectorPane.Host() {
              @Override
              public void submit(List<Change> changes, Consumer<List<Outcome>> done) {
                EntryActions.this.submit(changes, done);
              }

              @Override
              public void askNote(SelectedEntry entry, Consumer<String> note) {
                ask(
                    "note.title",
                    entry,
                    false,
                    answer ->
                        answer.ifPresent(given -> {
                          if (given instanceof NoteInput.Text(String text)) {
                            note.accept(text);
                          }
                        }));
              }
            });
    writer.setNotePrompt((question, entry, answer) -> ask(key(question), entry, true, answer));
    writer.setOnOutcome(this::tell);
    window.showInspector(inspector);

    Commands commands = window.commands();
    commands.on(CommandId.UNDO, writer::undo, step(writer.undoableProperty()));
    commands.on(CommandId.REDO, writer::redo, step(writer.redoableProperty()));
    writer
        .undoableProperty()
        .subscribe(step -> commands.rename(CommandId.UNDO, title(CommandId.UNDO, step)));
    writer
        .redoableProperty()
        .subscribe(step -> commands.rename(CommandId.REDO, title(CommandId.REDO, step)));
  }

  InspectorPane inspector() {
    return inspector;
  }

  /** Whether the window can take a change now: not while it asks for something. */
  BooleanBinding available() {
    return window.sheets().openProperty().not();
  }

  void inspect(List<SelectedEntry> entries, SessionState state) {
    inspector.show(entries, state);
  }

  /** What the page of the problems has to say is announced when the user is elsewhere. */
  void tellProblems(SessionState state, boolean opening, Runnable show) {
    if (!opening && state.phase() instanceof SessionState.Ready && !state.problems().isEmpty()) {
      window
          .banners()
          .show(
              new Banner(
                  Banner.Tone.WARNING,
                  messages.text("banner.problems.title"),
                  messages.text(
                      "session.problem." + state.problems().getLast().kind().key() + ".title"),
                  Optional.empty(),
                  List.of(new Banner.Action(messages.text("banner.problems.show"), show))));
    }
  }

  // --- Intents ---------------------------------------------------------------

  void handle(RowIntent intent, ListPage list) {
    switch (intent) {
      case RowIntent.ToggleDone(List<EntryRow> rows) -> toggle(rows);
      case RowIntent.ChooseState(EntryRow row) ->
          list.list().intentSource().ifPresent(place -> chooseState(row.entry(), place));
      // The editor of a date comes with the operations on dates, the page of an entry later.
      case RowIntent.ChangeDate _, RowIntent.Open _, RowIntent.Sort _ -> {}
    }
  }

  /** Finishes the open tasks; reopens the finished ones if there is no open one. */
  private void toggle(List<EntryRow> rows) {
    if (!available().get()) {
      return;
    }
    List<EntryInfo> tasks =
        rows.stream().map(EntryRow::entry).filter(entry -> entry.keyword().isPresent()).toList();
    List<EntryInfo> open =
        tasks.stream()
            .filter(entry -> entry.state().filter(EntryInfo.State.ACTIVE::equals).isPresent())
            .toList();
    if (tasks.size() == 1 && inspector.isShowing(tasks.getFirst())) {
      // It may hold a title that is typed and not committed.
      inspector.whenSettled(entry -> submit(List.of(Change.state(entry, toggled(entry.info())))));
      return;
    }
    submit(
        (open.isEmpty() ? tasks : open)
            .stream()
                .map(entry -> Change.state(new SelectedEntry(entry), toggled(entry)))
                .toList());
  }

  /** Returns the first done state of the sequence of an open task, the first open one of a done. */
  static Optional<String> toggled(EntryInfo entry) {
    TodoKeywords keywords = entry.file().settings().keywords();
    String word = entry.keyword().orElseThrow();
    if (!keywords.isDone(word)) {
      return keywords.finished(Optional.of(word));
    }
    return keywords.sequences().stream()
        .filter(sequence -> sequence.words().contains(word))
        .map(KeywordSequence::words)
        .flatMap(words -> words.stream().filter(other -> !keywords.isDone(other)).limit(1))
        .findFirst()
        .or(() -> keywords.active().stream().findFirst());
  }

  private void chooseState(EntryInfo entry, Node place) {
    Map<String, Optional<String>> states = new LinkedHashMap<>();
    InspectorModel.states(entry).stream()
        .map(KeywordMark::word)
        .forEach(word -> states.put(word, Optional.of(word)));
    states.put(messages.text("inspector.state.none"), Optional.empty());
    ChoiceButton.menu(
            states.entrySet().stream()
                .map(state ->
                    new ChoiceButton.Choice(
                        state.getKey(),
                        entry.keyword().equals(state.getValue()),
                        () ->
                            submit(
                                List.of(Change.state(new SelectedEntry(entry), state.getValue())))))
                .toList())
        .show(place, Side.BOTTOM, 0, 0);
  }

  private void submit(List<Change> changes) {
    submit(changes, _ -> {});
  }

  private void submit(List<Change> changes, Consumer<List<Outcome>> done) {
    writer.submit(
        changes,
        outcomes -> {
          long made = outcomes.stream().filter(Outcome::goesOn).count();
          if (changes.size() > 1 && made < changes.size()) {
            window
                .banners()
                .show(
                    new Banner(
                        Banner.Tone.WARNING,
                        messages.text(
                            "write.stopped.title",
                            messages.whole(made),
                            messages.whole(changes.size())),
                        messages.text("write.stopped.text"),
                        Optional.empty(),
                        List.of()));
          }
          done.accept(outcomes);
        });
  }

  // --- Undo ------------------------------------------------------------------

  private BooleanBinding step(ObservableValue<Optional<String>> step) {
    return Bindings.createBooleanBinding(() -> step.getValue().isPresent(), step).and(available());
  }

  /** The name of an operation that the bundle does not know is not shown. */
  private String title(CommandId id, Optional<String> operation) {
    String plain = messages.text(id.messageKey());
    return operation
        .flatMap(name -> messages.find("operation.name." + name))
        .map(name ->
            messages.text(id == CommandId.UNDO ? "write.undo.named" : "write.redo.named", name))
        .orElse(plain);
  }

  // --- What the window says --------------------------------------------------

  private void tell(Outcome outcome) {
    if (outcome instanceof Outcome.Finished finished
        && finished.result() instanceof WriteResult.Written) {
      window.banners().clearRefusals(finished.file());
    }
    banners.of(outcome).ifPresent(window.banners()::show);
  }

  private static String key(Question question) {
    return switch (question) {
      case STATE_NOTE -> "note.state.title";
      case CLOSING_NOTE -> "note.closing.title";
    };
  }

  private void ask(
      String title, SelectedEntry entry, boolean optional, Consumer<Optional<NoteInput>> answer) {
    NoteSheet[] sheet = new NoteSheet[1];
    sheet[0] =
        new NoteSheet(
            messages,
            messages.text(title),
            entry.info().title(),
            optional,
            given -> {
              window.sheets().close(sheet[0]);
              answer.accept(given);
            });
    window.sheets().open(sheet[0]);
  }
}
