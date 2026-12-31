package orgami.app.shell;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.SyncIndicator;
import orgami.app.history.ConflictSheet;
import orgami.app.history.GitQuestions;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.FileNames;
import orgami.app.session.Session;
import orgami.app.session.Standing;
import orgami.app.session.SyncRecord;
import orgami.app.session.SyncState;
import orgami.app.views.SyncLogSheet;
import orgami.app.views.SyncTexts;
import orgami.app.work.Background;
import orgami.engine.preferences.InterfacePreferences.StatusItem;
import orgami.engine.preferences.Preferences;
import orgami.engine.sync.FileResolution;
import orgami.engine.sync.NeedsChoice;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;

/**
 * The synchronisation in the window: its commands, which exist while {@code git.enabled} is set,
 * its state in the status bar, its log, the choice between two versions, what ssh asks meanwhile,
 * and what to do about a failure. A notice comes for what the user has asked for, and once for each
 * change that only the user can settle; never for an attempt that ran by itself, nor for a network
 * that is away. Used on the JavaFX Application Thread.
 */
final class SyncActions {
  private final MainWindow window;
  private final Session session;
  private final Background background;
  private final Messages messages;
  private final SyncTexts texts;
  private final SyncIndicator indicator;
  private final BooleanProperty enabled = new SimpleBooleanProperty();

  /** What the user was told of last, as long as it is so. */
  private Optional<Need> told = Optional.empty();

  /** Null while it is closed. */
  private SyncLogSheet log;

  /** Null while it is closed. */
  private ConflictSheet choice;

  /**
   * @param ready whether a folder is open
   */
  SyncActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      ObservableBooleanValue ready) {
    this.window = window;
    this.session = session;
    this.background = background;
    this.messages = messages;
    this.texts = new SyncTexts(messages);
    Commands commands = window.commands();
    this.indicator = new SyncIndicator();
    window.addStatus(indicator, StatusItem.SYNC);

    commands.presentWhile(CommandId.SYNC, enabled);
    commands.presentWhile(CommandId.SHOW_SYNC_LOG, enabled);
    BooleanBinding conflict =
        Bindings.createBooleanBinding(
            () -> session.conflictProperty().get().isPresent(), session.conflictProperty());
    commands.presentWhile(CommandId.RESOLVE_CONFLICT, conflict);
    BooleanBinding idle =
        Bindings.createBooleanBinding(() -> state().running().isEmpty(), session.syncProperty());
    commands.on(
        CommandId.SYNC,
        () -> {
          forget();
          session.synchronise();
        },
        Bindings.and(ready, idle),
        messages.text("palette.reason.sync"));
    commands.on(
        CommandId.SHOW_SYNC_LOG,
        this::openLog,
        window.sheets().openProperty().not(),
        messages.text("palette.reason.sheet"));
    commands.on(
        CommandId.RESOLVE_CONFLICT,
        this::openChoice,
        Bindings.and(conflict, window.sheets().openProperty().not()),
        messages.text("sync.reason.no-conflict"));

    // Its sheet would wait behind one of these, which says that git runs or waits for its end.
    session
        .questions()
        .ifPresent(questions ->
            questions.askWith(
                new GitQuestions(
                    window.sheets(), window.stage().showingProperty(), messages, this::makeRoom)));

    session.stateProperty().subscribe(_ -> show());
    session.syncProperty().addListener((_, before, after) -> follow(before, after));
    session.conflictProperty().addListener((_, _, _) -> show());
  }

  private SyncState state() {
    return session.syncProperty().get();
  }

  /**
   * Tells what became of what the user has asked for, and once for each change what only the user
   * can settle. What runs by itself says nothing else here: the status bar and the log do.
   */
  private void follow(SyncState before, SyncState after) {
    Optional<SyncRecord> last =
        before.records().equals(after.records())
            ? Optional.empty()
            : Optional.of(after.records().getFirst());
    Optional<Need> need = Need.of(after.standing());
    if (last.filter(SyncActions::isAskedInVain).isPresent()) {
      show(ofRecord(last.get()));
    } else if (need.isPresent() && !need.equals(told)) {
      show(ofNeed(need.get(), after.standing()));
    } else if (need.isEmpty()
        && (told.isPresent()
            || last.filter(SyncRecord::isGood).isPresent()
            // One that had nothing to do is good, and is no record.
            || after.lastLook().isPresent() && !after.lastLook().equals(before.lastLook()))) {
      window.banners().clear(Banner.Subject.Kind.SYNC);
    }
    told = need;
    if (choice != null
        && choice.isMerging()
        && after.running().equals(Optional.of(SyncStep.PUSH))) {
      // The merge is made. Sending may take long, and the status bar tells of it.
      choice.end();
    }
    show();
  }

  /** What only the user can settle, without what changes from one attempt to the next. */
  private record Need(Standing.Kind kind, Optional<SyncFailure> trouble) {
    static Optional<Need> of(Standing standing) {
      return standing.kind() == Standing.Kind.NEEDS_CHOICE || standing.trouble().isPresent()
          ? Optional.of(
              new Need(
                  standing.trouble().isPresent() ? Standing.Kind.NOT_READY : standing.kind(),
                  standing.trouble()))
          : Optional.empty();
    }
  }

  private static boolean isAskedInVain(SyncRecord record) {
    return switch (record.kind()) {
      case ASKED, ASKED_WITHOUT_REMOTE -> !record.isGood();
      // The first says it in its sheet, with the words that were typed.
      case MARKED, BY_ITSELF -> false;
    };
  }

  /** The user has read it, or asks for something else. */
  private void forget() {
    window.banners().clear(Banner.Subject.Kind.SYNC);
  }

  private void show(Banner banner) {
    window.banners().show(banner);
  }

  private Banner ofRecord(SyncRecord record) {
    boolean choice =
        record.end() instanceof SyncRecord.Ran(var result) && result.needsChoice().isPresent();
    return banner(
        texts.outcome(record),
        texts.help(record),
        choice
            ? List.of(CommandId.RESOLVE_CONFLICT, CommandId.SHOW_SYNC_LOG)
            : List.of(CommandId.SHOW_SYNC_LOG));
  }

  private Banner ofNeed(Need need, Standing standing) {
    if (need.kind() == Standing.Kind.NEEDS_CHOICE) {
      return banner(
          messages.text("sync.notice.needs-choice.title"),
          messages.text("sync.notice.needs-choice.text"),
          List.of(CommandId.RESOLVE_CONFLICT));
    }
    SyncFailure trouble = need.trouble().orElseThrow();
    if (standing.kind() == Standing.Kind.NOT_READY) {
      return banner(
          messages.text("sync.notice.not-ready", texts.reason(trouble)),
          texts.help(trouble),
          List.of(CommandId.CHECK_CONNECTION, CommandId.SHOW_SYNC_LOG));
    }
    return banner(
        messages.text("sync.notice.push", texts.reason(trouble)),
        messages.count("sync.notice.waiting", standing.toSend()) + " " + texts.help(trouble),
        List.of(CommandId.SHOW_SYNC_LOG));
  }

  private Banner banner(String title, String text, List<CommandId> commands) {
    return new Banner(
        Banner.Tone.REFUSAL,
        Banner.Subject.of(Banner.Subject.Kind.SYNC),
        title,
        text,
        commands.stream()
            .map(id ->
                new Banner.Action(messages.text(id.messageKey()), window.commands().get(id)::run))
            .toList());
  }

  private void show() {
    SyncState state = state();
    enabled.set(session.stateProperty().get().preferences().git().enabled());
    // One that runs is shown to its end, whatever the preferences say by then.
    if (enabled.get() || state.running().isPresent()) {
      CommandId click = click(state);
      indicator.show(
          new SyncIndicator.Shown(
              texts.status(state, today(), zone()),
              state.running().isPresent() ? "" : texts.whole(state.standing(), today(), zone()),
              state.running().isPresent(),
              isFailed(state),
              messages.text(click.messageKey()),
              window.commands().get(click)::run));
    } else {
      indicator.hide();
    }
    if (log != null) {
      log.show(state, today(), zone());
    }
  }

  /** What a click does: what the state asks for, else the log. */
  private CommandId click(SyncState state) {
    if (state.running().isPresent()) {
      return CommandId.SHOW_SYNC_LOG;
    }
    if (session.conflictProperty().get().isPresent()) {
      return CommandId.RESOLVE_CONFLICT;
    }
    return state.standing().kind() == Standing.Kind.NOT_READY
        ? CommandId.CHECK_CONNECTION
        : CommandId.SHOW_SYNC_LOG;
  }

  private static boolean isFailed(SyncState state) {
    if (state.running().isPresent()) {
      return false;
    }
    Standing standing = state.standing();
    return switch (standing.kind()) {
      case UNKNOWN -> !state.records().isEmpty() && !state.records().getFirst().isGood();
      case NEEDS_CHOICE, NOT_READY -> true;
      default -> standing.trouble().isPresent();
    };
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

  // --- The choice between two versions ------------------------------------------

  private void openChoice() {
    ConflictSheet[] sheet = new ConflictSheet[1];
    sheet[0] =
        new ConflictSheet(
            background,
            messages,
            new Merges(),
            () -> {
              window.sheets().close(sheet[0]);
              choice = null;
            });
    choice = sheet[0];
    window.sheets().open(choice);
  }

  /** What the sheet asks of the session, which alone merges. */
  private final class Merges implements ConflictSheet.Host {
    @Override
    public Preferences preferences() {
      return session.stateProperty().get().preferences();
    }

    @Override
    public LocalDate today() {
      return SyncActions.this.today();
    }

    @Override
    public String name(Path file) {
      String name = FileNames.of(session.stateProperty().get().content().roots(), file);
      return name.isEmpty() ? file.getFileName().toString() : name;
    }

    @Override
    public ReadOnlyObjectProperty<Optional<NeedsChoice>> conflict() {
      return session.conflictProperty();
    }

    @Override
    public void resolve(
        NeedsChoice.Sides sides,
        Map<String, FileResolution> resolutions,
        Consumer<SyncResult> done) {
      session.resolveConflict(sides, resolutions, done);
    }

    @Override
    public void rehearse(Consumer<Optional<NeedsChoice>> done) {
      session.rehearseAgain(done);
    }

    @Override
    public String explain(SyncFailure failure) {
      return messages.text("conflict.not-merged", texts.reason(failure), texts.help(failure));
    }
  }

  /** For a question of ssh. The choices that are made come back after it as they are. */
  private void makeRoom() {
    closeLog();
    ConflictSheet waiting = choice;
    if (waiting != null) {
      window.sheets().close(waiting);
      Platform.runLater(() -> {
        if (choice == waiting) {
          window.sheets().open(waiting);
        }
      });
    }
  }

  private LocalDate today() {
    return session.stateProperty().get().today();
  }

  private ZoneId zone() {
    return session.clock().getZone();
  }
}
