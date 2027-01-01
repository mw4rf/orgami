package orgami.app.shell;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import javafx.util.Duration;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.DateTimePopover;
import orgami.app.editor.EditorControl;
import orgami.app.history.AgeMargin;
import orgami.app.history.ChangeMarks;
import orgami.app.history.PastView;
import orgami.app.history.RestoreGestures;
import orgami.app.history.VersionSource;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.FileNames;
import orgami.app.note.AddedLines;
import orgami.app.note.CopyBelow;
import orgami.app.note.DiscardSheet;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.note.TextCommand;
import orgami.app.session.HistoryAccess;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.session.SyncState;
import orgami.app.work.Background;
import orgami.app.write.Concern;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.links.FileMove;
import orgami.engine.operations.ReplaceBody.Problem;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.store.EntryRef;
import orgami.store.FileSnapshot;
import orgami.store.OrgText;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * The note editor in the window: what it has open, how it is saved, and what must happen before it
 * is left. Every text goes through the {@link Writer}; none is written over one that has changed in
 * the file, or in a place that is not certain. Used on the JavaFX Application Thread.
 */
final class NoteActions {
  /** The name of the operation that saves. */
  private static final String EDIT = "edit-body";

  /** How long to wait for the state of a file that a save has found changed. */
  private static final Duration FOR_THE_FILE = Duration.seconds(5);

  /** How long nothing is typed on a page before it is saved. */
  private static final Duration QUIET = Duration.seconds(2);

  /** Who has asked for a save. */
  private enum Asked {
    USER,
    /** The window was left, or something else takes the place of the editor. */
    LEAVING
  }

  /** A note that is not in the files, until the user wants it. */
  interface Future {
    /** Returns its text once it is there. */
    Optional<Passage> in(SessionState state);

    /**
     * Creates it. Whatever goes wrong is told to the user.
     *
     * @param done runs once, whether there is a note then or not
     */
    void create(Runnable done);
  }

  /** How the file has the passage, as far as it matters to what is typed. */
  private sealed interface Disk {}

  /** As it was when it was opened or saved last. */
  private record Known() implements Disk {}

  /**
   * With another text, while something is typed that it does not have.
   *
   * @param undone whether what is typed is older than the file because the user has undone what was
   *     taken from there
   */
  private record Changed(Passage inFile, boolean undone) implements Disk {}

  /** Not any more, or not with certainty. */
  private record Gone() implements Disk {}

  /** Not yet. */
  private record Missing(Future note) implements Disk {}

  /**
   * A save that waits for the state of the file.
   *
   * @param passage with the state in which it was tried
   */
  private record Retry(Passage passage, Runnable run) {}

  /** Runs something later, once; to start it again puts it off. */
  interface Delay {
    void start(Duration time, Runnable then);

    void stop();
  }

  private static final class Pause implements Delay {
    private final PauseTransition pause = new PauseTransition();

    @Override
    public void start(Duration time, Runnable then) {
      pause.stop();
      pause.setDuration(time);
      pause.setOnFinished(_ -> then.run());
      pause.playFromStart();
    }

    @Override
    public void stop() {
      pause.stop();
    }
  }

  private final MainWindow window;
  private final Writer writer;
  private final ReadOnlyObjectProperty<SyncState> sync;
  private final Messages messages;
  private final EntryActions actions;
  private final OrgEditor editor;

  /** The earlier versions of the note, which stand where the editor does. */
  private final PastView past;

  private final ChangeMarks marks;

  /** What brings something back from a version. */
  private final RestoreGestures restoring;

  private final AgeMargin ages;

  /** After the named versions, at the end of the bar of time. */
  private static final int AGE_IN_BAR = 40;

  private final Runnable close;
  private SessionState state;

  /** What the last save was for. */
  private Concern concern = Concern.ofFile(EDIT);

  private Disk disk = new Known();

  /** How the file got another path since the last state; null if it did not. */
  private FileMove move;

  /**
   * The last text that was given to the writer, until the file has it or another one: if the file
   * has it then, nobody else's is lost. Later it may come back from a backup.
   */
  private Optional<String> submitted = Optional.empty();

  /** The last text that was refused when nobody had asked for a save: once is enough. */
  private Optional<String> refused = Optional.empty();

  /**
   * Whether a save that nobody had asked for was refused because git ran. It is made again after
   * the run, as nothing is wrong with the text.
   */
  private boolean waitsForSync;

  /** Whether a save is on its way. */
  private boolean saving;

  /** Whether the note that was missing is being created. */
  private boolean creating;

  /** Whether that was tried without a request of the user: once is enough. */
  private boolean tried;

  /** Changes with what is open: what was started for another text ends without it. */
  private int opening;

  /** What wants to know whether everything is saved, once this save has ended. */
  private final Deque<Runnable> afterwards = new ArrayDeque<>();

  /** A save that found another file than the one that is shown; it is tried again once. */
  private Optional<Retry> retry = Optional.empty();

  /** What takes the place of the editor as soon as it may be left; null if nothing does. */
  private Runnable next;

  /** Whether the note stays open for that, and only what is typed must be saved or given up. */
  private boolean stays;

  private final PauseTransition quiet = new PauseTransition(QUIET);
  private final PauseTransition patience = new PauseTransition(FOR_THE_FILE);

  /** Runs the save that follows the last change, if the preferences ask for one. */
  private Delay typing = new Pause();

  /** Why the text was not saved the last time. */
  private String reason = "";

  private final ReadOnlyObjectWrapper<TextState> text =
      new ReadOnlyObjectWrapper<>(this, "text", TextState.NONE);

  private final OrgEditor.Choices choices =
      new OrgEditor.Choices() {
        @Override
        public void keepBoth() {
          if (disk instanceof Changed(Passage inFile, _)) {
            NoteActions.this.keepBoth(inFile);
          }
        }

        @Override
        public void discard() {
          if (disk instanceof Changed(Passage inFile, _)) {
            setDisk(new Known());
            editor.clearNotice();
            editor.take(inFile, inFile.text());
            editor.requestFocus();
          }
        }
      };

  /**
   * @param versions finds the versions of a note
   * @param changes what the marks of its changes need of the window
   * @param access what the versions are read with
   * @param edit opens a note in the editor, then does something if it is there
   * @param close shows again what was shown before the editor
   */
  NoteActions(
      MainWindow window,
      Writer writer,
      ReadOnlyObjectProperty<SyncState> sync,
      Messages messages,
      EntryActions actions,
      SessionState state,
      Clock clock,
      Background background,
      Path home,
      VersionSource.Finder versions,
      ChangeMarks.Host changes,
      Supplier<Optional<HistoryAccess>> access,
      BiConsumer<Path, Runnable> edit,
      Runnable close) {
    this.window = window;
    this.writer = writer;
    this.sync = sync;
    this.messages = messages;
    this.actions = actions;
    this.state = state;
    this.close = close;
    this.editor = new OrgEditor(messages);
    editor.setImages(background, home);
    editor.setOnSave(this::save);
    editor.setSaving(
        new OrgEditor.Saving() {
          @Override
          public boolean isPossible() {
            return isOpen() && maySaveByItself() && editor.isWritable();
          }

          @Override
          public void save(BiConsumer<Boolean, String> done) {
            saveFor(done);
          }
        });
    editor.setOnClose(close);
    editor.setOnEdit(this::edited);
    editor.setOnReloadCrossed(this::reloadCrossed);
    editor.setQuestions(actions.questions(clock));
    this.past =
        new PastView(
            editor,
            versions,
            background,
            messages,
            clock,
            new PastView.Host() {
              @Override
              public void edit(Path note, Runnable then) {
                edit.accept(note, then);
              }

              @Override
              public SessionState state() {
                return NoteActions.this.state;
              }
            });
    past.reader().setImages(background, home);
    this.marks = new ChangeMarks(past, editor, versions, background, messages, clock, changes);
    this.restoring =
        new RestoreGestures(
            past, marks, editor, messages, actions.banners(), background, clock, new RestoreHost());
    editor.control().setOuterSteps(new Restorations());
    this.ages =
        new AgeMargin(
            editor,
            past,
            window.textAgeProperty(),
            background,
            messages,
            clock,
            new AgeMargin.Host() {
              @Override
              public SessionState state() {
                return NoteActions.this.state;
              }

              @Override
              public Optional<HistoryAccess> access() {
                return access.get();
              }
            });
    keepThePast();
    implementAges();
    implementTextCommands();
    implementRestoring();
    editor
        .focusedProperty()
        .addListener((_, _, focused) -> {
          showSteps();
          if (!focused) {
            // Something of the window may be about to take the place of the text, or give it back.
            Platform.runLater(this::leaveText);
          }
        });
    past.node()
        .focusWithinProperty()
        .addListener((_, _, within) -> {
          if (!within) {
            // From the bar, which the text was left for without being saved.
            Platform.runLater(this::leaveText);
          }
        });
    window
        .stage()
        .showingProperty()
        .addListener((_, _, showing) -> {
          if (!showing) {
            // Nothing goes on reading for a window that is not there.
            past.forget();
            marks.forget();
            ages.forget();
          }
        });
    quiet.setOnFinished(_ -> saveByItself());
    editor.modifiedProperty().addListener((_, _, _) -> tellText());
    window
        .commands()
        .on(
            CommandId.SAVE,
            this::save,
            editor.modifiedProperty().and(window.sheets().openProperty().not()),
            messages.text("palette.reason.nothing-to-save"));
    // The state that has what git left comes before the end of the run.
    sync.addListener((_, before, after) -> {
      saveAfterSync();
      if (before.running().isPresent() && after.running().isEmpty()) {
        // There may be a new version, or the names of others.
        past.refresh();
        marks.refresh();
        ages.lookAgain();
      }
    });
    // The answer of a sheet comes after its end, and may be to give up the text.
    window.sheets().openProperty().addListener((_, _, _) -> Platform.runLater(this::saveAfterSync));
    // Another window has the keyboard, of this application or of another one. A menu, a popover or
    // a sheet does not take it from this one.
    window
        .stage()
        .focusedProperty()
        .addListener((_, _, focused) -> {
          if (!focused) {
            loseFocus();
          } else {
            cameToTheFront();
          }
        });
  }

  /** Another window takes the keyboard: the text is saved, unless the preferences keep that off. */
  void loseFocus() {
    if (state.preferences().editor().saveOnFocusLoss()) {
      leaveWindow();
    }
  }

  /** While a version of the past is shown, no command changes anything, and nothing is saved. */
  private void keepThePast() {
    ObservableBooleanValue shown = past.pastProperty();
    for (CommandId id : CommandId.values()) {
      if (id.mayWrite() && !id.isFromThePast()) {
        window.commands().refuseWhile(id, shown, () -> past.readOnlyReason().orElse(""));
      }
    }
    past.pastProperty()
        .subscribe(isPast -> {
          actions.pastProperty().set(isPast);
          if (isPast) {
            typing.stop();
            quiet.stop();
          } else if (isOpen() && editor.isModified()) {
            // As after the last change: the visit is no reason to save at once, nor never.
            saveLater();
          }
        });
  }

  /** The earlier versions of the note that is open. */
  PastView past() {
    return past;
  }

  /** What changed, marked in the text in sight. */
  ChangeMarks marks() {
    return marks;
  }

  /** What brings something back from the version that is shown. */
  RestoreGestures restoring() {
    return restoring;
  }

  private void implementRestoring() {
    String asked = messages.text("palette.reason.sheet");
    restore(
        CommandId.RESTORE_VERSION,
        restoring::restoreVersion,
        restoring.versionObstacleProperty(),
        asked);
    restore(
        CommandId.RESTORE_ENTRY, restoring::restoreEntry, restoring.entryObstacleProperty(), asked);
    restore(
        CommandId.TAKE_BACK_PASSAGE,
        restoring::takeBack,
        restoring.passageObstacleProperty(),
        asked);
  }

  private void restore(
      CommandId id,
      Runnable action,
      ReadOnlyObjectProperty<Optional<String>> obstacle,
      String asked) {
    ReadOnlyBooleanProperty sheet = window.sheets().openProperty();
    window
        .commands()
        .on(
            id,
            action,
            Bindings.createObjectBinding(
                () -> sheet.get() ? Optional.of(asked) : obstacle.get(), sheet, obstacle));
  }

  /** What the gestures of the past need of this editor and of the window. */
  private final class RestoreHost implements RestoreGestures.Host {
    @Override
    public Optional<Outcome.Obstacle> obstacle() {
      return state.hasInvalidPreferences()
          ? Optional.of(Outcome.Obstacle.INVALID_PREFERENCES)
          : sync.get().running().isPresent()
              ? Optional.of(Outcome.Obstacle.SYNCHRONISING)
              : Optional.empty();
    }

    @Override
    public void settle(Runnable then) {
      NoteActions.this.settle(then);
    }

    @Override
    public <T> void open(Consumer<T> answer, Function<Consumer<T>, Node> maker) {
      actions.open(answer, maker);
    }

    @Override
    public void restore(Path file, WriteRequest request, Consumer<Outcome> done) {
      writer.restore(file, request, done);
    }

    @Override
    public void rehearse(Passage passage, String text) {
      writer.save(
          passage.path(),
          requests -> passage.request(requests, text),
          (outcome, _) -> actions.tell(outcome));
    }

    @Override
    public void tell(Outcome outcome) {
      actions.tell(outcome);
    }

    @Override
    public void tell(Banner banner) {
      window.banners().show(banner);
    }

    @Override
    public String name(Path file) {
      String name = FileNames.of(state.content().roots(), file);
      return name.isEmpty() ? file.getFileName().toString() : name;
    }
  }

  /**
   * A version or an entry that was restored in the note that is open is undone in the file, as long
   * as nothing was written or typed since: the text has it from there, as from another program.
   */
  private final class Restorations implements EditorControl.OuterSteps {
    private static final Set<String> NAMES = Set.of("restore-version", "restore-entry");

    private boolean isOfNote(Optional<String> operation, Optional<Path> file) {
      return operation.filter(NAMES::contains).isPresent()
          && isOpen()
          && !editor.isModified()
          && !past.pastProperty().get()
          && file.equals(file());
    }

    @Override
    public boolean canUndo() {
      return isOfNote(writer.undoableProperty().get(), writer.fileToUndo());
    }

    @Override
    public boolean canRedo() {
      return isOfNote(writer.redoableProperty().get(), writer.fileToRedo());
    }

    @Override
    public boolean undo() {
      boolean can = canUndo();
      if (can) {
        writer.undo();
      }
      return can;
    }

    @Override
    public boolean redo() {
      boolean can = canRedo();
      if (can) {
        writer.redo();
      }
      return can;
    }
  }

  /** Another program may have made a commit meanwhile, which changes no file. */
  void cameToTheFront() {
    ages.lookAgain();
  }

  private void implementAges() {
    Commands commands = window.commands();
    BooleanProperty shown = window.textAgeProperty();
    commands.on(CommandId.TOGGLE_TEXT_AGE, () -> shown.set(!shown.get()), ages.obstacleProperty());
    commands.checkedWhile(CommandId.TOGGLE_TEXT_AGE, shown);
    Command command = commands.get(CommandId.TOGGLE_TEXT_AGE);
    ToggleButton button =
        past.addToggle(
            AGE_IN_BAR,
            command.title(),
            command::run,
            Bindings.not(command.disabled()),
            command.checked());
    button
        .accessibleHelpProperty()
        .bind(
            Bindings.createStringBinding(
                () -> command.disabledReason().orElse(null),
                command.disabled(),
                ages.obstacleProperty()));
  }

  /** The commands of the menu that change the text, while it has the keyboard. */
  private void implementTextCommands() {
    Map<CommandId, Runnable> commands = new EnumMap<>(CommandId.class);
    commands.put(CommandId.CYCLE_STATE, editor::cycleState);
    commands.put(CommandId.MAKE_TASK, editor::makeTask);
    commands.put(CommandId.INSERT_TIMESTAMP, () -> editor.insertTimestamp(true));
    commands.put(CommandId.INSERT_TIME, editor::insertTime);
    commands.put(CommandId.INSERT_DRAWER, editor::insertDrawer);
    Map.of(
            CommandId.TOGGLE_CHECKBOX, TextCommand.TOGGLE_CHECKBOX,
            CommandId.TOGGLE_HEADING, TextCommand.TOGGLE_HEADING,
            CommandId.TOGGLE_ITEM, TextCommand.TOGGLE_ITEM,
            CommandId.INSERT_PROPERTIES, TextCommand.INSERT_PROPERTY_DRAWER,
            CommandId.INSERT_ROW, TextCommand.INSERT_ROW,
            CommandId.DELETE_ROW, TextCommand.DELETE_ROW,
            CommandId.INSERT_COLUMN, TextCommand.INSERT_COLUMN,
            CommandId.DELETE_COLUMN, TextCommand.DELETE_COLUMN,
            CommandId.INSERT_RULE, TextCommand.INSERT_RULE)
        .forEach((id, command) -> commands.put(id, () -> editor.run(command)));
    commands.put(CommandId.MAKE_CHECKBOX, () -> editor.run(TextCommand.MAKE_CHECKBOX));
    commands.put(CommandId.INSERT_LINK, editor::insertLink);
    ObservableBooleanValue available = editor.takesCommands();
    String reason = messages.text("palette.reason.no-text");
    // A link can be followed in a file that must not be written too, and in an earlier version.
    OrgEditor reader = past.reader();
    BooleanBinding inText = editor.focusedProperty().or(reader.focusedProperty());
    window.commands().on(CommandId.FOLLOW_LINK, () -> past.inSight().followLink(), inText, reason);
    window
        .commands()
        .on(CommandId.TOGGLE_IMAGES, () -> past.inSight().toggleImages(), inText, reason);
    window
        .commands()
        .checkedWhile(
            CommandId.TOGGLE_IMAGES,
            Bindings.when(past.pastProperty())
                .then(reader.imagesShownProperty())
                .otherwise(editor.imagesShownProperty()));
    commands.forEach((id, action) -> window.commands().on(id, action, available, reason));
  }

  /** What became of the text that is open. */
  ReadOnlyObjectProperty<TextState> textProperty() {
    return text.getReadOnlyProperty();
  }

  private void setDisk(Disk value) {
    disk = value;
    tellText();
  }

  private void setReason(String value) {
    reason = value;
    tellText();
  }

  private void tellText() {
    text.set(
        switch (disk) {
          case Changed _ -> TextState.notSaved(messages.text("note-editor.conflict.title"));
          case Gone _ -> TextState.notSaved(messages.text("note-editor.gone.title"));
          case Known _, Missing _ when !isOpen() -> TextState.NONE;
          case Known _, Missing _ when editor.isModified() ->
              reason.isEmpty() ? TextState.MODIFIED : TextState.notSaved(reason);
          case Known _ -> TextState.SAVED;
          case Missing _ -> TextState.NONE;
        });
  }

  /** Has another one wait after the last change, for the tests. */
  void setDelay(Delay delay) {
    typing.stop();
    typing = delay;
  }

  /** Has the text saved some time after now, or not any more if there is nothing to save. */
  private void saveLater() {
    if (past.pastProperty().get()) {
      return;
    }
    int seconds = state.preferences().editor().autosaveSeconds();
    if (editor.isOnPage()) {
      // A page saves by itself in any case; the preferences may only have another pause.
      typing.stop();
      quiet.setDuration(seconds > 0 ? Duration.seconds(seconds) : QUIET);
      quiet.playFromStart();
      return;
    }
    quiet.stop();
    if (seconds > 0 && isOpen() && editor.isModified()) {
      typing.start(Duration.seconds(seconds), this::saveTyped);
    } else {
      typing.stop();
    }
  }

  /**
   * Saves as when the window is left. What the user is in the middle of is not disturbed: the text
   * of an input method, or a question about this one, whose answer would find another text.
   */
  private void saveTyped() {
    if (editor.isComposing() || isBusy() || isAsking()) {
      saveLater();
    } else {
      leaveWindow();
    }
  }

  private boolean isAsking() {
    return window.sheets().openProperty().get()
        || window.overlay().getChildren().stream().anyMatch(DateTimePopover.class::isInstance);
  }

  private void edited() {
    showSteps();
    saveLater();
    if (disk instanceof Missing) {
      Platform.runLater(this::createTyped);
    }
    if (!editor.isModified()) {
      // The document is changing now.
      Platform.runLater(this::forgetReason);
    }
  }

  /** What is typed for a note that is missing creates it, unless nothing is to be written. */
  private void createTyped() {
    if (!(disk instanceof Missing) || creating) {
      return;
    }
    // It may be there since, and have waited for the end of a composed text.
    follow(state);
    if (disk instanceof Missing) {
      tellDryRun();
    }
    if (disk instanceof Missing && editor.isModified() && mayCreateByItself()) {
      tried = true;
      create(() -> {});
    }
  }

  /** Nothing that is typed on a page is written while nothing is to be. */
  private void tellDryRun() {
    if (editor.isOnPage() && editor.isModified() && state.preferences().safety().dryRun()) {
      setReason(messages.text("note-editor.page.dry-run"));
    }
  }

  private boolean mayCreateByItself() {
    return !tried && !state.preferences().safety().dryRun();
  }

  /**
   * Creates the note that is missing.
   *
   * @param done runs when that has ended, whatever became of it
   */
  private void create(Runnable done) {
    if (creating || !(disk instanceof Missing(Future note))) {
      return;
    }
    creating = true;
    int asked = opening;
    note.create(() -> {
      if (asked != opening) {
        return;
      }
      creating = false;
      follow(state);
      done.run();
      goOnWaiting();
    });
  }

  /**
   * The user has undone what was taken from the file. A save would then write the older text over
   * the one that somebody else has written: the user is asked, as for any two texts.
   */
  private void reloadCrossed() {
    if (isOpen() && editor.isModified() && disk instanceof Known) {
      Passage inFile = editor.passage().orElseThrow();
      setDisk(new Changed(inFile, true));
      editor.tellConflict(inFile, choices);
    }
  }

  /** Nothing is typed any more that could not be saved, or that the file could lose. */
  private void forgetReason() {
    if (!isOpen() || editor.isModified()) {
      return;
    }
    if (disk instanceof Known) {
      editor.clearNotice();
    } else {
      follow(state);
    }
  }

  private void showSteps() {
    actions.setTextInUse(editor.focusedProperty().get() ? Optional.of(editor) : Optional.empty());
  }

  /** The editor, with the bar of its versions if that is shown. */
  Node node() {
    return past.node();
  }

  /** Gives the keyboard to the text in sight. */
  void requestFocus() {
    past.inSight().requestFocus();
  }

  OrgEditor editor() {
    return editor;
  }

  boolean isOpen() {
    return editor.passage().isPresent();
  }

  /**
   * The entry whose text is open; nothing if it is the text of a file, or not there any more, or if
   * a version of the past is shown.
   */
  Optional<EntryInfo> entry() {
    return disk instanceof Gone || past.pastProperty().get()
        ? Optional.empty()
        : editor.passage().flatMap(Passage::entry);
  }

  /** The file that the text is of; nothing for a note that is missing. */
  Optional<Path> file() {
    return disk instanceof Missing ? Optional.empty() : editor.passage().map(Passage::path);
  }

  /** Whether the text is not in the file any more, or not with certainty. */
  boolean isGone() {
    return disk instanceof Gone;
  }

  /** Whether something is typed that the file does not have. */
  boolean isUnsaved() {
    return editor.isModified();
  }

  /**
   * Opens a passage in place of the one that is open, which must have been left.
   *
   * @param now where the passage is from; the states are not followed while nothing is open
   */
  void open(Passage passage, SessionState now) {
    state = now;
    startWith(new Known());
    editor.open(passage, state);
    past.followPlace();
    ages.lookAgain();
    tellText();
  }

  /**
   * Opens a note that is not in the files, in the same way. Nothing is written as long as the user
   * types nothing and does not ask for it.
   *
   * @param file where it will be
   */
  void openMissing(Path file, String name, Future note) {
    startWith(new Missing(note));
    editor.openMissing(
        Passage.ofNothing(file, state.preferences()),
        name,
        () -> create(editor::requestFocus),
        state);
    ages.lookAgain();
    tellText();
  }

  /** Has nothing open any more. What was open must have been left. */
  void close() {
    forget();
  }

  private void startWith(Disk start) {
    past.forget();
    typing.stop();
    quiet.stop();
    setDisk(start);
    submitted = Optional.empty();
    refused = Optional.empty();
    setReason("");
    creating = false;
    tried = false;
    opening++;
  }

  private void forget() {
    past.forget();
    typing.stop();
    quiet.stop();
    setDisk(new Known());
    creating = false;
    opening++;
    waitsForSync = false;
    submitted = Optional.empty();
    editor.forget();
    ages.forget();
    tellText();
  }

  // --- The files -------------------------------------------------------------

  /** Takes note that a file has another path in the next state: what is open of it goes there. */
  void moved(FileMove made) {
    move = made;
  }

  /** Follows the files. */
  void follow(SessionState now) {
    followFile(now);
    past.follow(file());
    restoring.follow();
    ages.follow();
  }

  private void followFile(SessionState now) {
    int seconds = state.preferences().editor().autosaveSeconds();
    state = now;
    if (seconds != now.preferences().editor().autosaveSeconds()) {
      saveLater();
    }
    FileMove made = move;
    move = null;
    editor.follow(now);
    if (saving || !isOpen() || !(now.phase() instanceof Ready)) {
      return;
    }
    if (disk instanceof Missing(Future note)) {
      if (!editor.isComposing()) {
        note.in(now)
            .ifPresent(there -> {
              setDisk(new Known());
              editor.created(there, now);
            });
      }
      return;
    }
    Passage open = editor.passage().orElseThrow();
    Optional<Passage> found =
        now.content()
            .outline(open.path())
            .flatMap(open::in)
            .or(() -> made == null ? Optional.empty() : at(open, made.follow(open.path()), now));
    if (found.isPresent()) {
      compare(open, found.get());
    } else if (!(disk instanceof Gone)) {
      setDisk(new Gone());
      editor.tellGone(this::discard);
    }
    editor.follow(now);
    if (retry
        .filter(waiting ->
            !(disk instanceof Known)
                || !editor.passage().orElseThrow().isOfSameFile(waiting.passage()))
        .isPresent()) {
      tryAgain();
    }
  }

  /** The links in the file may have changed with its path, and no headline came or went. */
  private static Optional<Passage> at(Passage open, Path path, SessionState now) {
    return now.content()
        .outline(path)
        .flatMap(there ->
            open.in(there)
                .or(() ->
                    there.entries().size() == FileOutline.of(open.file()).entries().size()
                        ? Optional.of(open.completed(there))
                        : Optional.empty()));
  }

  private void compare(Passage open, Passage found) {
    boolean wasKnown = disk instanceof Known;
    boolean undone = disk instanceof Changed(_, boolean older) && older && editor.isModified();
    if (undone && found.text().equals(open.text())) {
      editor.rebase(found);
      setDisk(new Changed(found, true));
      return;
    }
    if (found.text().equals(open.text())) {
      editor.rebase(found);
    } else if (!editor.isModified()) {
      editor.take(found, found.text());
    } else if (found.holds(editor.text())) {
      editor.take(found);
    } else if (submitted.filter(found::holds).isPresent()) {
      // More was typed since.
      editor.rebase(found);
    } else {
      boolean told =
          disk instanceof Changed(Passage before, _) && before.text().equals(found.text());
      setDisk(new Changed(found, undone));
      if (!told) {
        editor.tellConflict(found, choices);
      }
      return;
    }
    if (!found.text().equals(open.text())) {
      submitted = Optional.empty();
    }
    setDisk(new Known());
    if (!wasKnown) {
      editor.clearNotice();
    }
  }

  // --- Saving ----------------------------------------------------------------

  /** Saves because the user wants it. */
  void save() {
    if (!editor.isModified() || past.pastProperty().get()) {
      return;
    }
    if (disk instanceof Missing) {
      Runnable then =
          () -> {
            if (disk instanceof Known) {
              save();
            }
          };
      if (isBusy()) {
        afterwards.add(then);
      } else {
        create(then);
      }
      return;
    }
    if (!(disk instanceof Known)) {
      editor.focusNotice();
      return;
    }
    if (isBusy()) {
      afterwards.add(this::saveAgain);
    } else {
      save(Asked.USER, () -> {});
    }
  }

  /** Saves after another save, unless that one had the same text and was not written. */
  private void saveAgain() {
    Optional<String> text = Optional.of(editor.text());
    if (!text.equals(submitted) || !text.equals(refused)) {
      save();
    }
  }

  /**
   * Saves what is typed if there is no doubt about it, then goes on, saved or not: {@link
   * #isUnsaved} tells. The editor stays as it is.
   */
  void saveThen(Runnable then) {
    if (isOpen() && editor.isModified() && isBusy()) {
      afterwards.add(() -> saveThen(then));
    } else if (isOpen()
        && maySaveByItself()
        && editor.isWritable()
        && !refused.equals(Optional.of(editor.text()))) {
      save(Asked.LEAVING, then);
    } else {
      then.run();
    }
  }

  /** Saves what is typed when the window is left, if there is no doubt about it. */
  void leaveWindow() {
    if (isOpen()
        && maySaveByItself()
        && editor.isWritable()
        && !isBusy()
        && !window.sheets().openProperty().get()
        && !refused.equals(Optional.of(editor.text()))) {
      save(Asked.LEAVING, () -> {});
    }
  }

  /** The caret has gone from the page that is written, to something else of the window. */
  private void leaveText() {
    // The keyboard may have gone with the window.
    boolean stays = window.stage().isFocused();
    if (!editor.focusedProperty().get()
        // The bar over the text is a part of it.
        && !(stays && past.isShowing() && past.node().isFocusWithin())
        && (stays || state.preferences().editor().saveOnFocusLoss())) {
      saveByItself();
    }
  }

  /**
   * Saves the page that is written, as nobody asks for it there. What the user has to decide first
   * is not saved, nor is a text that was refused and still has what is wrong.
   */
  void saveByItself() {
    if (!isOpen() || !editor.isOnPage() || !editor.isModified() || past.pastProperty().get()) {
      return;
    }
    if (editor.isComposing() || isAsking()) {
      quiet.playFromStart();
    } else if (isBusy()) {
      afterwards.add(quiet::playFromStart);
    } else if (!(disk instanceof Changed || disk instanceof Gone)
        && state.preferences().safety().dryRun()) {
      tellDryRun();
    } else if (!editor.isRefused()) {
      leaveWindow();
    }
  }

  /**
   * Has what is typed in its file before something else is written there. The text stays open.
   *
   * @param done runs once, at once if there is nothing to save; it gets whether the text is in the
   *     file, and what is still to be told if it is not
   */
  void saveBefore(BiConsumer<Boolean, String> done) {
    saveFor(done);
  }

  /** Saves for something of the editor that goes on afterwards. */
  private void saveFor(BiConsumer<Boolean, String> done) {
    if (isBusy()) {
      afterwards.add(() -> saveFor(done));
    } else if (!editor.isModified()) {
      done.accept(true, "");
    } else if (!maySaveByItself()) {
      done.accept(false, messages.text("editor.link.save-first"));
    } else {
      String text = editor.text();
      save(
          Asked.LEAVING,
          () -> {
            boolean saved = !editor.isModified() || !editor.text().equals(text);
            // Any other reason is told already.
            done.accept(saved, !saved && waitsForSync ? reason : "");
          });
    }
  }

  /** Makes again the save that git did not let through, once the files have been read again. */
  private void saveAfterSync() {
    if (!waitsForSync || sync.get().running().isPresent() || window.sheets().openProperty().get()) {
      return;
    }
    if (isBusy()) {
      afterwards.add(this::saveAfterSync);
      return;
    }
    if (past.pastProperty().get()) {
      // Once it is as it is now again, the text is saved as after its last change.
      waitsForSync = false;
      return;
    }
    waitsForSync = false;
    // If git has changed the text too, the user is asked by now.
    if (isOpen() && maySaveByItself()) {
      save(Asked.LEAVING, () -> {});
    }
  }

  /** Whether a save is on its way, or waits for the state of the file, or the note for its file. */
  boolean isBusy() {
    return saving || creating || retry.isPresent();
  }

  private boolean maySaveByItself() {
    return editor.isModified()
        && disk instanceof Known
        && !past.pastProperty().get()
        && !state.preferences().safety().dryRun();
  }

  /**
   * @param done runs when the save has ended, whatever became of it
   */
  private void save(Asked asked, Runnable done) {
    write(asked, editor.text(), true, done);
  }

  private void write(Asked asked, String text, boolean mayRetry, Runnable done) {
    Passage passage = editor.passage().orElseThrow();
    send(
        passage,
        text,
        outcome -> {
          boolean changed = hasChanged(outcome);
          if (changed && mayRetry) {
            again(passage, asked, outcome, done);
            return;
          }
          tell(passage, text, outcome, asked);
          done.run();
        });
  }

  /** Gives a text to the writer; the editor then has it as it is in the file. */
  private void send(Passage passage, String text, Consumer<Outcome> done) {
    saving = true;
    submitted = Optional.of(text);
    // It comes before the end of the save.
    writer.concerning(EDIT, entries(passage), now -> concern = now);
    writer.save(
        passage.path(),
        requests -> passage.request(requests, text),
        (outcome, completed) -> {
          saving = false;
          if (isOpen()) {
            if (outcome instanceof Outcome.Finished finished) {
              switch (finished.result()) {
                case WriteResult.Written written ->
                    saved(passage, text, written.snapshot(), completed);
                // It is only the end of the last line that is not the same.
                case WriteResult.NoChange _ -> editor.take(passage);
                default -> {}
              }
            }
            done.accept(outcome);
            follow(state);
          }
          goOnWaiting();
        });
  }

  private void goOnWaiting() {
    if (!isBusy()) {
      List<Runnable> waiting = List.copyOf(afterwards);
      afterwards.clear();
      waiting.forEach(Runnable::run);
    }
  }

  /**
   * Takes the text as it is in the file now, which may have got a final newline and identifiers.
   *
   * @param completed the file after a second write, which gave the identifiers
   */
  private void saved(
      Passage passage, String text, FileSnapshot written, Optional<FileSnapshot> completed) {
    editor.clearNotice();
    setReason("");
    outline(written)
        .flatMap(passage::inWritten)
        .map(now -> completed.flatMap(this::outline).map(now::completed).orElse(now))
        .ifPresent(now -> {
          setDisk(new Known());
          submitted = Optional.empty();
          if (editor.text().equals(text)) {
            editor.take(now);
          } else {
            // More was typed since: the save must not take the new lines away when it is made
            // again.
            AddedLines.between(text, now.text())
                .into(editor.text())
                .ifPresentOrElse(more -> editor.takeTyped(now, more), () -> editor.rebase(now));
          }
        });
  }

  private Optional<FileOutline> outline(FileSnapshot file) {
    return file.content() instanceof OrgText org
        ? Optional.of(
            FileOutline.of(
                new OrgFile(
                    file.path(),
                    org.document(),
                    new SettingsReader(state.preferences()).settings(org.document()))))
        : Optional.empty();
  }

  /** Whether nothing was written because the file is not the one that is shown. */
  private static boolean hasChanged(Outcome outcome) {
    return outcome instanceof Outcome.Finished finished
        && switch (finished.result()) {
          case WriteResult.ChangedOnDisk _ -> true;
          case WriteResult.Refused(List<Refusal> reasons) ->
              reasons.stream()
                  .anyMatch(refusal ->
                      refusal instanceof Refusal.EntryNotResolved(EntryRef.Resolution.Failure _)
                          || refusal.equals(
                              new Refusal.ByOperation(
                                  orgami.engine.operations.Refusal.BODY_CHANGED.key())));
          default -> false;
        };
  }

  /**
   * Tries once more with the file as it is now. If only something around the text has changed, such
   * as the state of the entry, it is saved; else the user is asked by then.
   */
  private void again(Passage passage, Asked asked, Outcome outcome, Runnable done) {
    patience.setOnFinished(_ -> tryAgain());
    retry =
        Optional.of(
            new Retry(
                passage,
                () -> {
                  if (!isOpen() || !(disk instanceof Known) || !editor.isModified()) {
                    done.run();
                  } else if (editor.passage().orElseThrow().isOfSameFile(passage)) {
                    tell(passage, editor.text(), outcome, asked);
                    done.run();
                  } else {
                    write(asked, editor.text(), false, done);
                  }
                }));
    patience.playFromStart();
  }

  private void tryAgain() {
    patience.stop();
    Optional<Retry> waiting = retry;
    retry = Optional.empty();
    waiting.ifPresent(one -> one.run().run());
    goOnWaiting();
  }

  /** Says what became of a save. What is wrong in the text is said beside it. */
  private void tell(Passage passage, String text, Outcome outcome, Asked asked) {
    Optional<Problem> problem =
        refusals(outcome)
            .filter(reasons -> reasons.stream().allMatch(Refusal.ByOperation.class::isInstance))
            .flatMap(_ -> passage.problem(text, state.preferences()));
    setReason(actions.reason(outcome));
    if (outcome instanceof Outcome.Blocked blocked
        && blocked.obstacle() == Outcome.Obstacle.SYNCHRONISING) {
      if (asked == Asked.USER) {
        actions.tell(outcome, concern);
      } else {
        waitsForSync = true;
      }
      return;
    }
    if (!(outcome instanceof Outcome.Finished finished
        && finished.result() instanceof WriteResult.Written)) {
      refused = Optional.of(text);
    }
    if (problem.isPresent() && editor.text().equals(text)) {
      editor.tellRefusal(reason, problem.get().offset(), asked == Asked.USER);
    } else {
      actions.tell(outcome, concern);
    }
  }

  private static Optional<List<Refusal>> refusals(Outcome outcome) {
    return switch (outcome) {
      case Outcome.Finished finished
          when finished.result() instanceof WriteResult.Refused(List<Refusal> reasons) ->
          Optional.of(reasons);
      case Outcome.Rehearsed(_, _, Preview.Refused(List<Refusal> reasons)) -> Optional.of(reasons);
      default -> Optional.empty();
    };
  }

  // --- Two texts -------------------------------------------------------------

  private static List<SelectedEntry> entries(Passage passage) {
    return passage.entry().map(SelectedEntry::new).stream().toList();
  }

  /** Puts what is typed below what the file has, and saves that. */
  private void keepBoth(Passage inFile) {
    switch (CopyBelow.of(inFile, editor.text())) {
      case CopyBelow.Result.SameIdentifier _ ->
          writer.concerning(
              EDIT,
              entries(inFile),
              about ->
                  window
                      .banners()
                      .show(
                          new Banner(
                              Banner.Tone.REFUSAL,
                              new Banner.Subject(
                                  Banner.Subject.Kind.NOTE, Optional.of(inFile.path()), "", about),
                              messages.text(
                                  "note-editor.conflict.refused",
                                  FileNames.of(state.content().roots(), inFile.path())),
                              messages.text("note-editor.conflict.identifier"),
                              List.of())));
      case CopyBelow.Result.Text(String both) -> {
        setDisk(new Known());
        editor.clearNotice();
        editor.take(inFile, both);
        editor.requestFocus();
        save();
      }
    }
  }

  private void discard() {
    forget();
    close.run();
  }

  // --- Leaving ---------------------------------------------------------------

  /**
   * Runs something that takes the place of the editor, once what is typed is saved. If it cannot
   * be, the user says whether it is lost; the editor stays otherwise. Asked for again meanwhile,
   * the last one counts.
   */
  void leave(Runnable then) {
    leave(then, false);
  }

  /**
   * Runs something that changes the note in its file, once what is typed is saved or given up, as
   * for {@link #leave}; but the note stays open. Nothing is lost in a dry run, and nothing asked.
   */
  private void settle(Runnable then) {
    if (!editor.isModified() || state.preferences().safety().dryRun()) {
      then.run();
    } else {
      leave(then, true);
    }
  }

  private void leave(Runnable then, boolean staying) {
    // What is left is the text of today, whichever is shown.
    past.backToNow();
    boolean waiting = next != null;
    next = then;
    stays = staying;
    if (!waiting) {
      goOn();
    }
  }

  private void goOn() {
    if (editor.isWritingLink()) {
      editor.afterLinks(this::goOn);
    } else if (!isOpen() || !editor.isModified()) {
      Runnable then = next;
      next = null;
      if (!stays) {
        forget();
      }
      then.run();
    } else if (isBusy()) {
      afterwards.add(this::goOn);
    } else if (disk instanceof Missing && mayCreateByItself()) {
      tried = true;
      create(this::goOn);
    } else if (maySaveByItself()) {
      String text = editor.text();
      save(
          Asked.LEAVING,
          () -> {
            if (!editor.isModified() || !editor.text().equals(text)) {
              goOn();
            } else {
              ask();
            }
          });
    } else {
      ask();
    }
  }

  /** Gives up what is typed for what the file has; false if the file does not have the text. */
  private boolean takeFile() {
    Passage inFile;
    switch (disk) {
      case Known _ -> inFile = editor.passage().orElseThrow();
      case Changed(Passage found, _) -> inFile = found;
      case Gone _, Missing _ -> {
        return false;
      }
    }
    setDisk(new Known());
    editor.clearNotice();
    setReason("");
    editor.take(inFile, inFile.text());
    return true;
  }

  private void ask() {
    String why =
        switch (disk) {
          case Changed _ -> messages.text("note-editor.leave.changed");
          case Gone _ -> messages.text("note-editor.leave.gone");
          case Missing _ when !state.preferences().safety().dryRun() ->
              messages.text("note-editor.leave.missing");
          case Known _, Missing _ when state.preferences().safety().dryRun() ->
              messages.text("note-editor.leave.dry-run");
          case Known _, Missing _ when !reason.isEmpty() -> reason;
          case Known _, Missing _ -> messages.text("note-editor.leave.unsaved");
        };
    actions.<Boolean>open(
        discard -> {
          Runnable then = next;
          next = null;
          if (discard) {
            if (!stays || !takeFile()) {
              forget();
            }
            then.run();
          } else if (disk instanceof Known || disk instanceof Missing) {
            editor.goToRefusal();
          } else {
            editor.focusNotice();
          }
        },
        answer -> new DiscardSheet(messages, editor.title(), why, answer));
  }
}
