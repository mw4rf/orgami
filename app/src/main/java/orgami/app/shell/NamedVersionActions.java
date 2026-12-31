package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.Button;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.history.Against;
import orgami.app.history.MarkVersionSheet;
import orgami.app.history.NamedVersionsSheet;
import orgami.app.history.PastView;
import orgami.app.history.Sight;
import orgami.app.history.VersionSource;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.session.Marking;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.sync.VersionNames;

/**
 * The versions with a name: marking one, which exists while {@code git.enabled} is set, and going
 * to one of those of the note in sight. Both are commands and actions of the bar of time. Used on
 * the JavaFX Application Thread.
 */
final class NamedVersionActions {
  /** After what is about the version that is shown. */
  private static final int IN_BAR = 30;

  private final MainWindow window;
  private final Session session;
  private final Background background;
  private final Messages messages;
  private final NoteActions notes;
  private final VersionSource.Finder versions;
  private final ObservableValue<Optional<Path>> file;
  private final Function<Path, String> name;
  private final BooleanProperty enabled = new SimpleBooleanProperty();

  /** Null while none is open. */
  private MarkVersionSheet marking;

  /**
   * @param ready whether a folder is open
   * @param versions is asked in the background
   * @param file the note in sight
   * @param name says what the window calls a note
   */
  NamedVersionActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      ObservableBooleanValue ready,
      NoteActions notes,
      VersionSource.Finder versions,
      ObservableValue<Optional<Path>> file,
      Function<Path, String> name) {
    this.window = window;
    this.session = session;
    this.background = background;
    this.messages = messages;
    this.notes = notes;
    this.versions = versions;
    this.file = file;
    this.name = name;
    Commands commands = window.commands();
    session.stateProperty().subscribe(state -> enabled.set(state.preferences().git().enabled()));
    commands.presentWhile(CommandId.MARK_VERSION, enabled);
    commands.on(
        CommandId.MARK_VERSION,
        () -> notes.saveThen(this::askForName),
        Bindings.createObjectBinding(
            () -> obstacle(ready.get()),
            ready,
            window.sheets().openProperty(),
            session.stateProperty(),
            session.conflictProperty()));
    BooleanBinding isThere = Bindings.createBooleanBinding(() -> file.getValue().isPresent(), file);
    commands.on(
        CommandId.GO_TO_NAMED_VERSION,
        this::showNamed,
        Bindings.and(ready, isThere).and(window.sheets().openProperty().not()),
        messages.text("palette.reason.no-file"));
    addToBar();
  }

  private void addToBar() {
    PastView past = notes.past();
    Command mark = window.commands().get(CommandId.MARK_VERSION);
    Button marks =
        past.addAction(
            IN_BAR, messages.text("command.mark-version"), mark::run, not(mark.disabled()));
    // It is the folder as it is now that is marked.
    marks.managedProperty().bind(enabled.and(past.pastProperty().not()));
    Command go = window.commands().get(CommandId.GO_TO_NAMED_VERSION);
    past.addAction(
        IN_BAR + 1, messages.text("command.go-to-named-version"), go::run, not(go.disabled()));
  }

  private static BooleanBinding not(ObservableBooleanValue value) {
    return Bindings.not(value);
  }

  private SessionState state() {
    return session.stateProperty().get();
  }

  // --- Marking -------------------------------------------------------------------

  /** Why no version can be marked now; what git itself says is told once it was asked. */
  private Optional<String> obstacle(boolean ready) {
    String key;
    if (!ready) {
      key = "palette.reason.no-folder";
    } else if (window.sheets().openProperty().get()) {
      key = "palette.reason.sheet";
    } else if (state().hasInvalidPreferences()) {
      key = "palette.reason.preferences";
    } else if (state().preferences().safety().dryRun()) {
      key = "mark.reason.dry-run";
    } else if (session.conflictProperty().get().isPresent()) {
      key = "mark.reason.conflict";
    } else {
      return Optional.empty();
    }
    return Optional.of(messages.text(key));
  }

  private void askForName() {
    MarkVersionSheet[] sheet = new MarkVersionSheet[1];
    sheet[0] =
        new MarkVersionSheet(
            messages,
            new VersionNames(state().preferences().git().commitMessage()),
            notes.isUnsaved(),
            (words, done) ->
                session.mark(
                    words,
                    end -> {
                      boolean waits = marking == sheet[0];
                      done.accept(end);
                      tell(end, waits);
                    }),
            () -> close(sheet[0]));
    marking = sheet[0];
    window.sheets().open(sheet[0]);
  }

  private void close(MarkVersionSheet sheet) {
    if (marking == sheet) {
      marking = null;
      window.sheets().close(sheet);
    }
  }

  /**
   * Says that a version was marked, or that it was not if the sheet that would say it is closed.
   *
   * @param waits whether the sheet was still there at the end
   */
  private void tell(Marking end, boolean waits) {
    boolean marked = end instanceof Marking.Marked;
    if (!marked && waits) {
      return;
    }
    window
        .banners()
        .show(
            new Banner(
                marked ? Banner.Tone.INFORMATION : Banner.Tone.REFUSAL,
                Banner.Subject.of(Banner.Subject.Kind.SYNC),
                marked
                    ? messages.text("mark.outcome.done")
                    : messages.text("mark.outcome.failed", MarkVersionSheet.reason(messages, end)),
                marked ? messages.text("mark.done.text") : MarkVersionSheet.help(messages, end),
                List.of()));
  }

  // --- Going to one ----------------------------------------------------------------

  private void showNamed() {
    Path note = file.getValue().orElseThrow();
    NamedVersionsSheet[] sheet = new NamedVersionsSheet[1];
    Runnable close = () -> window.sheets().close(sheet[0]);
    sheet[0] =
        new NamedVersionsSheet(
            messages,
            note,
            name.apply(note),
            enabled.get(),
            state().preferences().history(),
            versions,
            background,
            state().today(),
            session.clock().getZone(),
            version -> {
              close.run();
              notes.past().open(note, version, new Sight.Nothing(), new Against.Before());
            },
            close);
    window.sheets().open(sheet[0]);
  }
}
