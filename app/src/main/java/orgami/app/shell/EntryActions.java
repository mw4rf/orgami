package orgami.app.shell;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.LongProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.NoteSheet;
import orgami.app.history.DeletedNotesSheet;
import orgami.app.history.PastFolder;
import orgami.app.history.PastTarget;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.DateMark;
import orgami.app.model.FileNames;
import orgami.app.model.InspectorModel;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.RowIntent;
import orgami.app.model.SeveralModel;
import orgami.app.note.DrawerSheet;
import orgami.app.note.OrgEditor;
import orgami.app.note.Questions;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState;
import orgami.app.views.BackupSheet;
import orgami.app.views.InspectorPane;
import orgami.app.views.WriteBanners;
import orgami.app.views.WriteTexts;
import orgami.app.work.Background;
import orgami.app.write.Change;
import orgami.app.write.Concern;
import orgami.app.write.DateDraft;
import orgami.app.write.DateEditor;
import orgami.app.write.DatePicker;
import orgami.app.write.EachEntry;
import orgami.app.write.Outcome;
import orgami.app.write.Prompt;
import orgami.app.write.SelectedEntry;
import orgami.app.write.TimeBlock;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.operations.When;
import orgami.engine.preferences.ListPreferences.KeywordClick;
import orgami.engine.settings.KeywordSequence;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.DiarySexp;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.store.BackupComparison;
import orgami.store.BackupList;
import orgami.store.Preview;
import orgami.store.StoredBackup;
import orgami.store.WriteDetails;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * What the user does to entries, from a list, the inspector or the menus, and what the window says
 * of it. It gives every change to the {@link Writer}; what is shown changes only with the state of
 * the session. Used on the JavaFX Application Thread.
 */
final class EntryActions {
  private final MainWindow window;
  private final Writer writer;
  private final Background background;
  private final Messages messages;
  private final WriteBanners banners;
  private final InspectorPane inspector;
  private final EntryDates popover;
  private final Requirements requirements;
  private final SeveralActions several;
  private DateEditor dates;
  private SessionState state;

  /** The commands cut short that the user was told of. */
  private final Set<UUID> stopped = new HashSet<>();

  private BiConsumer<Outcome.Finished, Concern> overriding;
  private Consumer<Concern> onWritten = _ -> {};

  /** The text that has the keyboard, if it has its own steps to undo. */
  private Optional<OrgEditor> text = Optional.empty();

  /** Changes with that text, and with what can be undone in it. */
  private final LongProperty steps = new SimpleLongProperty();

  /** What a dry run has shown and the user has not closed yet, or null. */
  private ChangeSheet rehearsals;

  private final RefusalFollower refusals;

  private final BooleanProperty past = new SimpleBooleanProperty(this, "past");

  EntryActions(
      MainWindow window,
      Writer writer,
      Background background,
      Messages messages,
      SessionState state) {
    this.window = window;
    this.writer = writer;
    this.background = background;
    this.messages = messages;
    this.overriding = writer::submitOverriding;
    this.banners =
        new WriteBanners(
            messages,
            file -> FileNames.of(this.state.content().roots(), file),
            (refused, concern) -> overriding.accept(refused, concern));
    this.inspector =
        new InspectorPane(
            background,
            messages,
            this::submit,
            this::change,
            (entries, target, place) -> dates.edit(entries, target, place));
    this.state = state;
    this.popover =
        new EntryDates(
            window,
            messages,
            () -> this.state,
            this::submit,
            (entry, reason) -> refuse("set-planning-date", entry, reason),
            (entries, command) -> change(entries, command, () -> {}));
    this.refusals = new RefusalFollower(window.banners(), background, state);
    this.dates = popover;
    this.requirements =
        new Requirements(
            messages,
            writer,
            () -> this.state,
            entries -> banners.titles(entries, "\n"),
            this::open);
    this.several =
        new SeveralActions(
            window,
            writer,
            background,
            messages,
            banners,
            this,
            requirements,
            new SeveralActions.Surroundings() {
              @Override
              public SessionState state() {
                return EntryActions.this.state;
              }

              @Override
              public void submit(Change change, Runnable over) {
                EntryActions.this.submit(change, _ -> over.run());
              }

              @Override
              public void told(EachEntry.Done done) {
                done.previews().forEach(EntryActions.this::tell);
              }

              @Override
              public void settled(Concern concern) {
                EntryActions.this.settled(concern);
              }
            });
    writer.setPrompt(
        new Prompt() {
          @Override
          public void askNote(
              Question question, SelectedEntry entry, Consumer<Optional<NoteInput>> answer) {
            EntryActions.this.askNote(question, entry, answer);
          }

          @Override
          public void askAgain(
              Question question,
              SelectedEntry entry,
              NoteInput.Text typed,
              Outcome refused,
              Consumer<Optional<Again>> answer) {
            EntryActions.this.askAgain(question, entry, typed, refused, answer);
          }

          @Override
          public void confirm(Question question, SelectedEntry entry, Consumer<Boolean> answer) {
            open(answer, given -> confirmSheet(question, entry, given));
          }
        });
    writer.setOnOutcome(this::tell);
    window.showInspector(inspector);

    Commands commands = window.commands();
    commands.on(
        CommandId.UNDO,
        () -> text.ifPresentOrElse(OrgEditor::undo, writer::undo),
        step(writer.undoableProperty(), OrgEditor::canUndo),
        messages.text("palette.reason.no-undo"));
    commands.on(
        CommandId.REDO,
        () -> text.ifPresentOrElse(OrgEditor::redo, writer::redo),
        step(writer.redoableProperty(), OrgEditor::canRedo),
        messages.text("palette.reason.no-redo"));
    writer.undoableProperty().subscribe(_ -> nameSteps());
    writer.redoableProperty().subscribe(_ -> nameSteps());
  }

  InspectorPane inspector() {
    return inspector;
  }

  /** The popover, for the dates of an entry that does not exist yet. */
  DatePicker datePicker() {
    return popover;
  }

  /** Sets what opens when the user wants to change a date, in a row or in the inspector. */
  void setDateEditor(DateEditor editor) {
    dates = editor;
  }

  /** Sets what writes a change that the policy has refused, when the user decides so. */
  void setOverriding(BiConsumer<Outcome.Finished, Concern> action) {
    overriding = action;
  }

  /**
   * Whether the window can take a change now: not while it asks for something, nor while it shows a
   * version of the past.
   */
  BooleanBinding available() {
    return window
        .sheets()
        .openProperty()
        .not()
        .and(popover.openProperty().not())
        .and(several.busyProperty().not())
        .and(past.not());
  }

  /** Whether a version of the past is shown, over which nothing is changed. */
  BooleanProperty pastProperty() {
    return past;
  }

  void inspect(List<SelectedEntry> entries, SessionState state) {
    this.state = state;
    inspector.show(entries, state);
  }

  /** What the page of the problems has to say is announced when the user is elsewhere. */
  void tellProblems(SessionState state, boolean opening, Runnable show) {
    if (state.phase() instanceof SessionState.Ready && tellStopped(state, show)) {
      return;
    }
    if (!opening && state.phase() instanceof SessionState.Ready && !state.problems().isEmpty()) {
      window
          .banners()
          .show(
              new Banner(
                  Banner.Tone.WARNING,
                  Banner.Subject.of(Banner.Subject.Kind.PROBLEMS),
                  messages.text("banner.problems.title"),
                  messages.text(
                      "session.problem." + state.problems().getLast().kind().key() + ".title"),
                  List.of(new Banner.Action(messages.text("banner.problems.show"), show))));
    }
  }

  /**
   * Tells of the commands that were cut short, each once and until the user closes it. The page has
   * them too, with what else there is.
   *
   * @return whether there was one to tell
   */
  private boolean tellStopped(SessionState state, Runnable show) {
    boolean any = false;
    for (SessionProblem problem : state.problems()) {
      if (problem.stopped().isEmpty() || !stopped.add(problem.stopped().get().command())) {
        continue;
      }
      any = true;
      String text =
          WriteTexts.stopped(
              problem.stopped().get(),
              file -> FileNames.of(state.content().roots(), file),
              messages);
      window
          .banners()
          .show(
              new Banner(
                  Banner.Tone.UNCONFIRMED,
                  new Banner.Subject(Banner.Subject.Kind.PROBLEMS, Optional.empty(), text),
                  messages.text("session.problem.command-stopped.title"),
                  text,
                  List.of(new Banner.Action(messages.text("banner.problems.show"), show, true))));
    }
    return any;
  }

  // --- Intents ---------------------------------------------------------------

  /**
   * @param list where it comes from
   */
  void handle(RowIntent intent, AgendaListView list) {
    switch (intent) {
      case RowIntent.ToggleDone(List<EntryRow> rows) ->
          toggle(rows.stream().map(EntryRow::entry).toList());
      case RowIntent.ChooseState(EntryRow row)
          when state.preferences().lists().keywordClick() == KeywordClick.NEXT ->
          goOn(row.entry());
      case RowIntent.ChooseState(EntryRow row) ->
          list.intentSource()
              .ifPresent(place -> stateMenu(List.of(row.entry())).show(place, Side.BOTTOM, 0, 0));
      case RowIntent.ShowMenu(EntryRow row) ->
          list.intentSource().ifPresent(place -> showMenu(selection(row, list), place));
      case RowIntent.ChangeDate(EntryRow row, DateMark.Kind kind) -> {
        Node place = list.intentSource().orElse(list);
        target(row, kind).ifPresent(target -> editDate(List.of(row.entry()), target, place));
      }
      // The window opens an entry, and a list sorts itself.
      case RowIntent.Open _,
          RowIntent.Sort _,
          RowIntent.ChangePeriod _,
          RowIntent.ChooseDays _,
          RowIntent.ShowEvent _,
          RowIntent.ShowReminder _,
          RowIntent.FoldReminders _ -> {}
    }
  }

  /** Returns what a date of a row stands for; nothing if it is only a record. */
  private static Optional<DateEditor.Target> target(EntryRow row, DateMark.Kind kind) {
    return switch (kind) {
      case SCHEDULED -> Optional.of(new DateEditor.Planned(PlanningKeyword.SCHEDULED));
      case DEADLINE -> Optional.of(new DateEditor.Planned(PlanningKeyword.DEADLINE));
      case CLOSED -> Optional.empty();
      case OTHER ->
          row.date(kind)
              .flatMap(DateMark::stamp)
              .map(stamp -> {
                EntryInfo entry = row.entry();
                int start = entry.entry().span().start();
                Span place = new Span(start + stamp.start(), start + stamp.end());
                return new DateEditor.Timestamp(
                    stamp.start(), entry.file().document().source().text(place));
              });
    };
  }

  /**
   * Opens the editor of a date of some entries. A single one that is in the inspector may have a
   * change on its way, or a title that is typed and not committed.
   */
  void editDate(List<EntryInfo> entries, DateEditor.Target target, Node place) {
    if (entries.size() == 1 && inspector.isShowing(entries.getFirst())) {
      inspector.whenSettled(entry -> dates.edit(List.of(entry), target, place));
    } else {
      dates.edit(entries.stream().map(SelectedEntry::new).toList(), target, place);
    }
  }

  /**
   * Opens the editor of a planned date in the inspector, else where the entries are shown.
   *
   * @param shown the row where the keyboard is, or the entry in a calendar
   */
  void editDate(List<EntryInfo> entries, PlanningKeyword which, Node shown) {
    Node place =
        Optional.of(entries)
            .filter(one -> one.size() == 1 && inspector.isShowing(one.getFirst()))
            .flatMap(_ -> inspector.dateField(which))
            .orElse(shown);
    editDate(entries, new DateEditor.Planned(which), place);
  }

  /** Schedules entries at the place of a calendar where they were dropped. */
  void drop(List<EntryInfo> entries, TimeBlock block) {
    if (!available().get()) {
      return;
    }
    if (entries.size() == 1 && inspector.isShowing(entries.getFirst())) {
      inspector.whenSettled(entry -> popover.drop(List.of(entry), block));
    } else {
      popover.drop(entries.stream().map(SelectedEntry::new).toList(), block);
    }
  }

  /** Removes a planned date from the entries that have it. */
  void removeDate(List<EntryInfo> entries, PlanningKeyword which) {
    if (entries.size() == 1 && inspector.isShowing(entries.getFirst())) {
      inspector.whenSettled(entry -> popover.remove(List.of(entry), which));
    } else {
      popover.remove(entries.stream().map(SelectedEntry::new).toList(), which);
    }
  }

  /** Finishes the open tasks; reopens the finished ones if there is no open one. */
  void toggle(List<EntryInfo> entries) {
    if (!available().get()) {
      return;
    }
    List<EntryInfo> tasks = entries.stream().filter(entry -> entry.keyword().isPresent()).toList();
    List<EntryInfo> open =
        tasks.stream()
            .filter(entry -> entry.state().filter(EntryInfo.State.ACTIVE::equals).isPresent())
            .toList();
    if (tasks.size() == 1 && inspector.isShowing(tasks.getFirst())) {
      // It may hold a title that is typed and not committed.
      inspector.whenSettled(entry -> submit(Change.state(entry, toggled(entry.info()))));
      return;
    }
    change(
        (open.isEmpty() ? tasks : open).stream().map(SelectedEntry::new).toList(),
        // One that was changed meanwhile may not be a task any more.
        state(entry -> entry.keyword().flatMap(_ -> toggled(entry))),
        () -> {});
  }

  /** Gives an entry the state after its own, as Org does. */
  private void goOn(EntryInfo shown) {
    if (!available().get()) {
      return;
    }
    if (inspector.isShowing(shown)) {
      inspector.whenSettled(entry -> submit(Change.state(entry, next(entry.info()))));
    } else {
      submit(Change.state(new SelectedEntry(shown), next(shown)));
    }
  }

  private static Optional<String> next(EntryInfo entry) {
    return entry.file().settings().keywords().next(entry.keyword());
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

  /** Asks for a note and adds it to an entry. */
  void addNote(EntryInfo shown) {
    if (inspector.isShowing(shown)) {
      inspector.whenSettled(entry -> submit(Change.note(entry)));
    } else {
      submit(Change.note(new SelectedEntry(shown)));
    }
  }

  /** Hands an entry on as it is once what is typed in the inspector is written. */
  void whenSettled(EntryInfo shown, Consumer<SelectedEntry> work) {
    if (inspector.isShowing(shown)) {
      inspector.whenSettled(work);
    } else {
      work.accept(new SelectedEntry(shown));
    }
  }

  /** Finishes a task and ends its repetition; one that is finished keeps its state. */
  void finishForGood(EntryInfo shown) {
    if (inspector.isShowing(shown)) {
      inspector.whenSettled(this::finishForGood);
    } else {
      finishForGood(new SelectedEntry(shown));
    }
  }

  private void finishForGood(SelectedEntry entry) {
    EntryInfo info = entry.info();
    TodoKeywords keywords = info.file().settings().keywords();
    submit(
        Change.lastState(
            entry,
            info.keyword().filter(keywords::isDone).or(() -> keywords.finished(info.keyword()))));
  }

  /** Whether the scheduled date or the deadline of an entry repeats. */
  static boolean repeats(EntryInfo entry) {
    return entry.entry().planning().stream()
        .flatMap(
            line -> Stream.of(PlanningKeyword.SCHEDULED, PlanningKeyword.DEADLINE).map(line::pair))
        .flatMap(Optional::stream)
        .flatMap(pair -> pair.timestamp().stream())
        .flatMap(node ->
            switch (node.value()) {
              case DateStamp date -> date.repeater().stream();
              case DateRange range ->
                  Stream.of(range.start(), range.end()).flatMap(date -> date.repeater().stream());
              case DiarySexp _ -> Stream.empty();
            })
        .anyMatch(repeater -> repeater.interval().amount() > 0);
  }

  /** What can be done with an entry, which is the only one that is selected. */
  void showMenu(EntryInfo entry, Node place) {
    showMenu(List.of(entry), place);
  }

  /**
   * What can be done with an entry, or with all those that are selected with it: the commands are
   * for the same ones.
   */
  private void showMenu(List<EntryInfo> selected, Node place) {
    ContextMenu menu = stateMenu(selected);
    for (List<CommandId> section :
        List.of(
            StructureActions.FIELDS,
            StructureActions.DATES,
            StructureActions.FILING,
            StructureActions.PLACE,
            StructureActions.REMOVAL)) {
      menu.getItems().add(new SeparatorMenuItem());
      for (CommandId id : section) {
        Command command = window.commands().get(id);
        MenuItem item = new MenuItem(command.title());
        item.setDisable(command.disabled().get());
        item.setOnAction(_ -> command.run());
        List<ChoiceButton.Choice> tags =
            id == CommandId.TAGS && !command.disabled().get() ? tags(selected) : List.of();
        if (tags.isEmpty()) {
          menu.getItems().add(item);
        } else {
          Menu choices = ChoiceButton.submenu(messages.text("inspector.tags"), tags);
          choices.getItems().addAll(new SeparatorMenuItem(), item);
          menu.getItems().add(choices);
        }
      }
    }
    Command history = window.commands().get(CommandId.SHOW_ENTRY_HISTORY);
    MenuItem showHistory = new MenuItem(history.title());
    showHistory.setDisable(history.disabled().get());
    showHistory.setOnAction(_ -> history.run());
    menu.getItems().addAll(new SeparatorMenuItem(), showHistory);
    menu.show(place, Side.BOTTOM, 0, 0);
  }

  private static List<EntryInfo> selection(EntryRow row, AgendaListView list) {
    List<EntryInfo> selected = list.selectedRows().stream().map(EntryRow::entry).toList();
    return selected.contains(row.entry()) ? selected : List.of(row.entry());
  }

  /** The tags that the files offer: one that all the entries have goes, another one comes. */
  private List<ChoiceButton.Choice> tags(List<EntryInfo> entries) {
    return SeveralModel.offeredTags(entries).stream()
        .map(tag -> {
          String name = tag.tag();
          boolean all = entries.stream().allMatch(entry -> entry.ownTags().contains(name));
          return new ChoiceButton.Choice(
              messages,
              name,
              tag.key(),
              all,
              () -> {
                if (entries.size() == 1) {
                  submit(tags(new SelectedEntry(entries.getFirst()), name, all));
                } else {
                  change(
                      entries.stream().map(SelectedEntry::new).toList(),
                      new EachEntry.Command(
                          "set-tags",
                          entry ->
                              entry.info().ownTags().contains(name) == all
                                  ? new EachEntry.Do(tags(entry, name, all))
                                  : new EachEntry.Same()),
                      () -> {});
                }
              });
        })
        .toList();
  }

  private static Change tags(SelectedEntry entry, String name, boolean remove) {
    List<String> own = entry.info().ownTags();
    return Change.tags(
        entry,
        remove
            ? own.stream().filter(tag -> !tag.equals(name)).toList()
            : entry.file().settings().tags().added(own, List.of(name)));
  }

  /** Has the user choose a state for an entry, beside a node. */
  void showStates(EntryInfo entry, Node place) {
    if (available().get()) {
      stateMenu(List.of(entry)).show(place, Side.BOTTOM, 0, 0);
    }
  }

  /** The states that one of the entries can have; where a file does not have it, that is said. */
  private ContextMenu stateMenu(List<EntryInfo> entries) {
    Map<String, KeywordMark> states = new LinkedHashMap<>();
    entries.stream()
        .map(EntryInfo::file)
        .distinct()
        .map(file -> entries.stream().filter(entry -> entry.file() == file).findFirst())
        .flatMap(Optional::stream)
        .flatMap(entry -> InspectorModel.states(entry).stream())
        .forEach(state -> states.putIfAbsent(state.word(), state));
    return ChoiceButton.menu(
        Stream.concat(
                states.values().stream()
                    .map(state ->
                        choice(entries, state.word(), state.key(), Optional.of(state.word()))),
                Stream.of(
                    choice(
                        entries,
                        messages.text("inspector.state.none"),
                        Optional.empty(),
                        Optional.empty())))
            .toList());
  }

  private ChoiceButton.Choice choice(
      List<EntryInfo> entries, String name, Optional<String> key, Optional<String> state) {
    return new ChoiceButton.Choice(
        messages,
        name,
        key,
        entries.stream().allMatch(entry -> entry.keyword().equals(state)),
        () -> give(entries, state));
  }

  private void give(List<EntryInfo> entries, Optional<String> state) {
    if (entries.size() == 1) {
      submit(Change.state(new SelectedEntry(entries.getFirst()), state));
    } else {
      change(entries.stream().map(SelectedEntry::new).toList(), state(_ -> state), () -> {});
    }
  }

  void submit(Change change) {
    submit(change, _ -> {});
  }

  /** Changes one entry; several are for {@link #change}. */
  void submit(Change change, Consumer<Outcome> done) {
    requirements.complete(
        change,
        complete ->
            complete.ifPresentOrElse(
                ready -> writer.submit(ready, done), () -> done.accept(new Outcome.GivenUp(true))));
  }

  /**
   * Changes entries with one command, however many they are.
   *
   * @param over runs once the state of the session has what was done, or if nothing was
   */
  void change(List<SelectedEntry> entries, EachEntry.Command command, Runnable over) {
    several.change(entries, command, over);
  }

  /** Gives a state to entries; one that has it already is not told of. */
  static EachEntry.Command state(Function<EntryInfo, Optional<String>> state) {
    return new EachEntry.Command(
        "set-state",
        entry -> {
          Optional<String> wanted = state.apply(entry.info());
          return entry.info().keyword().equals(wanted)
              ? new EachEntry.Same()
              : new EachEntry.Do(Change.state(entry, wanted));
        });
  }

  /**
   * @param rows the list or the outline in sight, if there is one
   * @param notices opens the list of what is worth knowing
   */
  void setSurroundings(Supplier<Optional<AgendaListView>> rows, Runnable notices) {
    several.setSurroundings(rows, notices);
  }

  // --- Undo ------------------------------------------------------------------

  /**
   * Has undo and redo act on a text while it has the keyboard, and never on the files then: a key
   * pressed once too often must not undo another change. To be called again when what can be undone
   * in it changes.
   */
  void setTextInUse(Optional<OrgEditor> editor) {
    text = editor;
    steps.set(steps.get() + 1);
    nameSteps();
  }

  private BooleanBinding step(ObservableValue<Optional<String>> step, Predicate<OrgEditor> inText) {
    return Bindings.createBooleanBinding(
            () -> text.map(inText::test).orElseGet(() -> step.getValue().isPresent()), step, steps)
        .and(available());
  }

  private void nameSteps() {
    Commands commands = window.commands();
    commands.rename(CommandId.UNDO, title(CommandId.UNDO, writer.undoableProperty().get()));
    commands.rename(CommandId.REDO, title(CommandId.REDO, writer.redoableProperty().get()));
  }

  /** The name of an operation that the bundle does not know is not shown. */
  private String title(CommandId id, Optional<String> operation) {
    String plain = messages.text(id.messageKey());
    return operation
        .filter(_ -> text.isEmpty())
        .flatMap(name -> messages.find("operation.name." + name))
        .map(name ->
            messages.text(id == CommandId.UNDO ? "write.undo.named" : "write.redo.named", name))
        .orElse(plain);
  }

  // --- What the window says --------------------------------------------------

  /** Has the refusals in sight follow their entries, and an open sheet what it would write. */
  void follow(SessionState now) {
    state = now;
    requirements.follow(now);
    refusals.follow(now);
  }

  /** Sets what is told of each change that was written, and gets what it was for. */
  void setOnWritten(Consumer<Concern> listener) {
    onWritten = listener;
  }

  /** Takes away the refusals that a write has settled. */
  void wrote(Outcome.Finished finished, Concern concern) {
    if (finished.result() instanceof WriteResult.Written) {
      onWritten.accept(concern);
    }
    refusals.wrote(finished, concern);
  }

  /** Does the same for all that a command has written. */
  void settled(Concern concern) {
    refusals.settled(concern, Optional.empty());
  }

  /** Says why a change of an entry was not even asked for. */
  void refuse(String operation, SelectedEntry entry, String reason) {
    writer.concerning(
        operation,
        List.of(entry),
        concern -> window.banners().show(banners.refused(entry.path(), reason, concern)));
  }

  /** Says what became of a change of a file that was for no entry of it. */
  void tell(Outcome outcome) {
    tell(
        outcome,
        Concern.ofFile(outcome instanceof Outcome.Finished finished ? finished.operation() : ""));
  }

  /**
   * Says what became of a change, if it is not simply what was asked for.
   *
   * @param concern what it was for
   */
  void tell(Outcome outcome, Concern concern) {
    requirements.told(outcome, concern);
    if (outcome instanceof Outcome.Finished finished) {
      wrote(finished, concern);
    }
    if (outcome instanceof Outcome.Rehearsed(String name, Path file, Preview.Change change)) {
      showRehearsal(name, file, change);
    }
    banners
        .of(outcome, concern)
        .map(banner ->
            outcome instanceof Outcome.Finished(_, _, WriteResult.ReplacedNotConfirmed open, _)
                ? banner.offering(window.toProblem(open.undo().transaction()))
                : banner)
        .ifPresent(window.banners()::show);
  }

  /** What says why something was not done. */
  WriteBanners banners() {
    return banners;
  }

  /** Returns why something was not done, in words. */
  String reason(Outcome outcome) {
    return banners.of(outcome).map(Banner::text).orElse("");
  }

  // --- What a change does ----------------------------------------------------

  /** Shows what a change would do; the changes of several entries are in one sheet. */
  private void showRehearsal(String name, Path file, Preview.Change change) {
    ChangeSheet.Page page =
        new ChangeSheet.Page(
            messages.text(
                "change.about",
                file.getFileName().toString(),
                WriteTexts.operation(name, messages)),
            List.of(banners.lines(file, change)),
            banners.judgement(change),
            Optional.of(change.diff()));
    if (rehearsals != null) {
      rehearsals.add(page);
      return;
    }
    rehearsals =
        new ChangeSheet(
            messages,
            messages.text("write.dry-run.title"),
            "",
            page,
            () -> {
              ChangeSheet closed = rehearsals;
              rehearsals = null;
              window.sheets().close(closed);
            });
    window.sheets().open(rehearsals);
  }

  /** Whether {@link #showLast} has something to show. */
  BooleanBinding lastAvailable() {
    return available().and(writer.writtenProperty());
  }

  /** Shows what the last write changed; those that were asked for together are in one sheet. */
  void showLast() {
    writer.describeLast(found -> {
      List<ChangeSheet.Page> pages =
          found.isEmpty()
              ? List.of(
                  new ChangeSheet.Page(
                      messages.text("change.not-on-record"), List.of(), "", Optional.empty()))
              : found.stream().map(this::page).toList();
      ChangeSheet[] sheet = new ChangeSheet[1];
      sheet[0] =
          new ChangeSheet(
              messages,
              messages.text("change.last.title"),
              found.isEmpty() ? "" : messages.text("change.no-diff"),
              pages.getFirst(),
              () -> window.sheets().close(sheet[0]));
      pages.stream().skip(1).forEach(sheet[0]::add);
      window.sheets().open(sheet[0]);
    });
  }

  private ChangeSheet.Page page(WriteDetails details) {
    return new ChangeSheet.Page(
        messages.text(
            "change.about",
            details.file().getFileName().toString(),
            WriteTexts.operation(details.operation(), messages)),
        WriteTexts.facts(details, details.time().atZone(ZoneId.systemDefault()), messages),
        "",
        details.diff());
  }

  /** Shows the backups of a file, one of which may be restored. */
  void showBackups(Path file) {
    BackupSheet.Source source =
        new BackupSheet.Source() {
          @Override
          public void list(Consumer<BackupList> answer, Consumer<Outcome.Obstacle> blocked) {
            writer.backups(file, answer, blocked);
          }

          @Override
          public void compare(
              StoredBackup backup,
              Consumer<BackupComparison> answer,
              Consumer<Outcome.Obstacle> blocked) {
            writer.compare(file, backup, answer, blocked);
          }

          @Override
          public void restore(WriteRequest request, Consumer<Outcome> done) {
            writer.restore(file, request, done);
          }
        };
    this.<Optional<Outcome>>open(
        written -> written.ifPresent(this::tell),
        close -> new BackupSheet(file, messages, banners, source, close));
  }

  /**
   * Shows the notes that were deleted, one of which may be made again.
   *
   * @param found a version in a note that is gone, to be shown first
   * @param opens opens the note that was made
   */
  void showDeleted(
      PastFolder folder,
      Path home,
      Clock clock,
      Optional<PastTarget.Gone> found,
      Consumer<Path> opens) {
    DeletedNotesSheet.Host host =
        new DeletedNotesSheet.Host() {
          @Override
          public SessionState state() {
            return state;
          }

          @Override
          public String name(Path file) {
            String name = FileNames.of(state.content().roots(), file);
            return name.isEmpty() ? file.getFileName().toString() : name;
          }

          @Override
          public void restore(Path file, WriteRequest request, Consumer<Outcome> done) {
            writer.restore(file, request, done);
          }
        };
    this.<Optional<DeletedNotesSheet.Restored>>open(
        restored ->
            restored.ifPresent(note -> {
              tell(note.outcome());
              opens.accept(note.file());
            }),
        close ->
            new DeletedNotesSheet(
                folder, background, home, messages, banners, clock, host, found, close));
  }

  /** Returns the key of the title of what asks a question. */
  static String key(Question question) {
    return switch (question) {
      case NOTE -> "note.add.title";
      case STATE_NOTE -> "note.state.title";
      case CLOSING_NOTE -> "note.closing.title";
      case SCHEDULE_NOTE -> "note.schedule.title";
      case DEADLINE_NOTE -> "note.deadline.title";
      case REFILE_NOTE -> "note.refile.title";
      case CLOCK_NOTE -> "note.clock.title";
      case RUNNING_CLOCK -> "clock.running.title";
      case MANY_REPETITIONS -> "repetition.many.title";
    };
  }

  /** Asks for a note that a change can do without. */
  void askNote(Question question, SelectedEntry entry, Consumer<Optional<NoteInput>> answer) {
    askNote(question, entry.info().title(), answer);
  }

  /** Asks for a note again, with what was typed, after its change was refused. */
  void askAgain(
      Question question,
      SelectedEntry entry,
      NoteInput.Text typed,
      Outcome refused,
      Consumer<Optional<Prompt.Again>> answer) {
    askAgain(question, entry.info().title(), typed, refused, answer);
  }

  /**
   * @param about what the note is for
   */
  void askAgain(
      Question question,
      String about,
      NoteInput.Text typed,
      Outcome refused,
      Consumer<Optional<Prompt.Again>> answer) {
    open(answer, given -> refusedNote(question, about, typed, refused, given));
  }

  /**
   * @param about what the note is for
   */
  void askNote(Question question, String about, Consumer<Optional<NoteInput>> answer) {
    open(answer, given -> noteSheet(question, about, given));
  }

  private NoteSheet noteSheet(
      Question question, String about, Consumer<Optional<NoteInput>> answer) {
    return new NoteSheet(
        messages, messages.text(key(question)), about, question != Question.NOTE, answer);
  }

  private Node refusedNote(
      Question question,
      String about,
      NoteInput.Text typed,
      Outcome refused,
      Consumer<Optional<Prompt.Again>> answer) {
    NoteSheet sheet =
        noteSheet(
            question,
            about,
            note -> answer.accept(note.map(given -> new Prompt.Again(given, false))));
    sheet.showRefused(typed.text(), banners.of(refused).map(Banner::text).orElse(""));
    if (refused instanceof Outcome.Finished finished && finished.overriding().isPresent()) {
      sheet.setOnAnyway(
          messages.text("write.anyway"),
          note -> answer.accept(Optional.of(new Prompt.Again(note, true))));
    }
    return sheet;
  }

  private Node confirmSheet(Question question, SelectedEntry entry, Consumer<Boolean> answer) {
    return confirmSheet(question, entry.info().title(), answer);
  }

  private Node confirmSheet(Question question, String about, Consumer<Boolean> answer) {
    return new ConfirmSheet(
        messages.text(key(question)),
        about,
        messages.text("repetition.many.text"),
        messages.text("repetition.many.yes"),
        messages.text("note.cancel"),
        answer);
  }

  /** What the commands ask in a text that is edited. */
  Questions questions(Clock clock) {
    return new Questions() {
      @Override
      public LocalDateTime now() {
        return LocalDateTime.now(clock);
      }

      @Override
      public void askNote(Question question, String about, Consumer<NoteInput> answer) {
        EntryActions.this.<Optional<NoteInput>>open(
            given -> given.ifPresent(answer), given -> noteSheet(question, about, given));
      }

      @Override
      public void confirm(Question question, String about, Runnable yes) {
        EntryActions.this.<Boolean>open(
            given -> {
              if (given) {
                yes.run();
              }
            },
            given -> confirmSheet(question, about, given));
      }

      @Override
      public void askDate(
          String about, Optional<DateDraft> old, Node place, Consumer<When> answer) {
        popover.pickTimestamp(about, old, place, answer);
      }

      @Override
      public void askDrawer(Consumer<String> answer) {
        EntryActions.this.<Optional<String>>open(
            given -> given.ifPresent(answer), given -> new DrawerSheet(messages, given));
      }
    };
  }

  /** Shows a sheet, which closes with its answer. */
  <T> void open(Consumer<T> answer, Function<Consumer<T>, Node> maker) {
    Node[] sheet = new Node[1];
    sheet[0] =
        maker.apply(given -> {
          window.sheets().close(sheet[0]);
          answer.accept(given);
        });
    window.sheets().open(sheet[0]);
  }
}
