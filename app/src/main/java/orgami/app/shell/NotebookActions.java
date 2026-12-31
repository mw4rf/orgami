package orgami.app.shell;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import orgami.app.command.CommandId;
import orgami.app.controls.ConfirmSheet;
import orgami.app.i18n.Messages;
import orgami.app.journal.PageContent;
import orgami.app.model.Banner;
import orgami.app.model.DateWords;
import orgami.app.model.FileNames;
import orgami.app.note.LinkCommands.Place;
import orgami.app.note.LinkSheet;
import orgami.app.note.NewNoteSheet;
import orgami.app.note.Passage;
import orgami.app.session.FolderOutcome;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.app.write.Concern;
import orgami.app.write.Outcome;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.NewIdentifiers;
import orgami.engine.index.PlainText;
import orgami.engine.journal.DayProperties;
import orgami.engine.journal.DayProperties.Change;
import orgami.engine.links.LinkCompletion.Candidate;
import orgami.engine.links.LinkCompletion.Kind;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NewNote;
import orgami.engine.notes.Note;
import orgami.engine.notes.NoteWriter;
import orgami.engine.notes.Notes;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.CreateDay;
import orgami.engine.operations.CreatePeriod;
import orgami.engine.operations.Operation;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.settings.OrgFile;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.Refusal;
import orgami.store.WriteResult;

/**
 * New notes, the notes of a day and of longer periods, and links to notes. A note is a file like
 * the others: what is here finds or creates it, then hands it to the editor. A folder that is
 * missing is created only when the user agrees. Used on the JavaFX Application Thread.
 */
final class NotebookActions {
  private static final Log LOG = Log.of(NotebookActions.class);

  /** One for every link: the note of the link that was followed last is the one that is offered. */
  private static final Banner.Subject OFFER =
      new Banner.Subject(Banner.Subject.Kind.NOTE, Optional.empty(), "offer");

  /** Opens notes in the editor, once what is typed there is saved. */
  interface Opener {
    void open(Path file);

    void open(EntryInfo entry);

    /** Shows the page of a day, which creates nothing by itself. */
    void openPage(LocalDate day);

    /** Shows the note of the week, the month or the year of a day where the layout has it. */
    void openPeriod(NotePeriod period, LocalDate day);

    /** Asks for an entry for the note of the day that is in sight, or of today. */
    void addToDay();
  }

  /** What there is of the note of a day. */
  sealed interface OfDay {
    /**
     * @param others files that are the note of the same day by another name
     */
    record There(Passage passage, List<Path> others) implements OfDay {}

    /**
     * @param file where it would be
     */
    record Missing(Path file) implements OfDay {}

    /** It cannot be shown, nor made. */
    record Refused(String reason) implements OfDay {}
  }

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final EntryActions actions;
  private final LinkActions links;
  private final Opener opener;
  private final Background background;
  private final Background.Slot planning;

  /** For the entries that are added without a question, one after another. */
  private final Background.Slot adding;

  private final Deque<Runnable> entries = new ArrayDeque<>();

  /** Whether the preferences name a folder for notes, or want notes for days. */
  private final BooleanProperty notes = new SimpleBooleanProperty();

  private final BooleanProperty daily = new SimpleBooleanProperty();
  private final Map<NotePeriod, BooleanProperty> periods = new EnumMap<>(NotePeriod.class);
  private Supplier<UUID> identifiers = UUID::randomUUID;

  NotebookActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      LinkActions links,
      BooleanProperty ready,
      Opener opener) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.actions = actions;
    this.links = links;
    links.setOnMissingNote(this::offer);
    links.setOnMissingName(this::offerName);
    links.setOnDay(opener::openPage);
    this.opener = opener;
    this.background = background;
    this.planning = background.slot();
    this.adding = background.slot();
    for (NotePeriod period : NotePeriod.values()) {
      periods.put(period, new SimpleBooleanProperty());
    }
    session
        .stateProperty()
        .subscribe(state -> {
          List<Path> roots = state.content().roots();
          NotePreferences preferences = state.preferences().notes();
          notes.set(!Notes.folders(roots, preferences).isEmpty());
          daily.set(
              !roots.isEmpty() && preferences.daily().mode() != NotePreferences.DailyMode.OFF);
          periods.forEach((period, wanted) ->
              wanted.set(
                  !roots.isEmpty()
                      && preferences.of(period).mode() != NotePreferences.PeriodMode.OFF));
        });
    String reason = messages.text("palette.reason.no-folder");
    var commands = window.commands();
    commands.presentWhile(CommandId.NEW_NOTE, notes);
    commands.on(CommandId.NEW_NOTE, this::startNote, actions.available().and(ready), reason);
    commands.presentWhile(CommandId.OPEN_DAILY_NOTE, daily);
    commands.on(
        CommandId.OPEN_DAILY_NOTE,
        () -> opener.openPage(state().today()),
        actions.available().and(ready),
        reason);
    commands.presentWhile(CommandId.ADD_TO_DAILY_NOTE, daily);
    commands.on(
        CommandId.ADD_TO_DAILY_NOTE, opener::addToDay, actions.available().and(ready), reason);
    periods.forEach((period, wanted) ->
        commands.on(
            command(period),
            () -> opener.openPeriod(period, state().today()),
            actions.available().and(ready).and(wanted),
            messages.text("notes.off." + period.word())));
    commands.presentWhile(CommandId.LINK_TO_NOTE, notes);
  }

  private static CommandId command(NotePeriod period) {
    return switch (period) {
      case WEEK -> CommandId.OPEN_WEEKLY_NOTE;
      case MONTH -> CommandId.OPEN_MONTHLY_NOTE;
      case YEAR -> CommandId.OPEN_YEARLY_NOTE;
    };
  }

  /** Sets where the identifiers of new notes come from. */
  void setIdentifiers(Supplier<UUID> source) {
    identifiers = source;
  }

  private SessionState state() {
    return session.stateProperty().get();
  }

  private NewIdentifiers identifiers(SessionState state) {
    return new NewIdentifiers(identifiers, state.preferences().ids(), state.content().index());
  }

  /** Says what a new note is made of; on any thread. */
  NoteWriter writer(SessionState state) {
    return new NoteWriter(
        state.preferences(),
        identifiers(state),
        LocalDateTime.now(session.clock()),
        DateWords.names(messages));
  }

  /** Looks for something in the background; only the last question has an answer. */
  private <T> void plan(Callable<T> work, Consumer<T> then) {
    planning.submit(work, then, this::tellNotPlanned);
  }

  /** The message of an exception may hold a text of a file. */
  private void tellNotPlanned(Throwable failure) {
    LOG.error("A note could not be planned: {0}", LogValue.type(failure));
    refuse(messages.text("notes.failed"));
  }

  private void refuse(String text) {
    tell(
        Banner.Tone.REFUSAL,
        new Banner.Subject(Banner.Subject.Kind.NOTE, Optional.empty(), text),
        text);
  }

  private void tell(Banner.Tone tone, Banner.Subject subject, String text) {
    window.banners().show(new Banner(tone, subject, text, "", List.of()));
  }

  /** Says why a note has no folder, until it is written after all. */
  private void refuse(Path file, String operation, String text) {
    tell(
        Banner.Tone.REFUSAL,
        new Banner.Subject(
            Banner.Subject.Kind.NOTE, Optional.of(file), text, Concern.ofFile(operation)),
        text);
  }

  /** Says that a note is there and cannot be shown. */
  void tellNotRead(Path file) {
    tell(
        Banner.Tone.WARNING,
        Banner.Subject.of(Banner.Subject.Kind.NOTE, file),
        messages.text("notes.not-read"));
  }

  private String reason(orgami.engine.operations.Refusal refusal) {
    return messages.text("operation." + refusal.name().toLowerCase(Locale.ROOT).replace('_', '-'));
  }

  private List<Path> folders(SessionState state) {
    return Notes.folders(state.content().roots(), state.preferences().notes());
  }

  /** As for a file; a folder of the workspace has its own name. */
  private static String name(Path folder, WorkspaceContent content) {
    String name = FileNames.of(content.roots(), folder);
    return name.isEmpty() ? folder.getFileName().toString() : name;
  }

  // --- New notes -------------------------------------------------------------

  /** The kinds of a new note: first the one without a name, then those of the user. */
  private static List<NotePreferences.Kind> kinds(SessionState state) {
    NotePreferences preferences = state.preferences().notes();
    return Stream.concat(Stream.of(preferences.plain()), preferences.kinds().stream()).toList();
  }

  /** A kind without its directory. */
  private static NotePreferences.Kind here(NotePreferences.Kind kind) {
    return new NotePreferences.Kind(kind.name(), "", kind.fileName(), kind.template());
  }

  private List<String> names(List<NotePreferences.Kind> kinds) {
    return kinds.stream()
        .map(kind -> kind.name().isEmpty() ? messages.text("notes.kind.plain") : kind.name())
        .toList();
  }

  private void startNote() {
    startNote(folders(state()), Optional.empty());
  }

  /**
   * Asks for the title of a note that goes to a folder, unless the user chooses another one. A kind
   * gives such a note its name and its first lines, not its place: the user said where.
   */
  void startNoteIn(Path folder) {
    startNote(
        Stream.concat(Stream.of(folder), folders(state()).stream()).distinct().toList(),
        Optional.of(folder));
  }

  /**
   * @param here the folder that was asked for by its line, which no kind moves the note out of
   */
  private void startNote(List<Path> folders, Optional<Path> here) {
    SessionState now = state();
    List<NotePreferences.Kind> kinds = kinds(now);
    actions.<Optional<NewNoteSheet.Wanted>>open(
        wanted ->
            wanted.ifPresent(note ->
                create(
                    note.title(),
                    here.filter(folders.get(note.folder())::equals).isPresent()
                        ? here(kinds.get(note.kind()))
                        : kinds.get(note.kind()),
                    folders.get(note.folder()),
                    opener::open,
                    this::refuseIfTold)),
        answer ->
            new NewNoteSheet(
                messages,
                names(kinds),
                folders.stream().map(folder -> name(folder, now.content())).toList(),
                answer));
  }

  /**
   * Creates a note.
   *
   * @param folder the folder of notes; the kind may have a directory below it
   * @param then gets its file
   * @param refused gets the reason if there is none; empty if it was told or if the user gave up
   */
  private void create(
      String title,
      NotePreferences.Kind kind,
      Path folder,
      Consumer<Path> then,
      Consumer<String> refused) {
    SessionState now = state();
    plan(
        () -> writer(now).note(title, kind, folder, now.content().files().keySet(), now.today()),
        planned -> make(planned, now.today(), then, refused));
  }

  private void make(
      NewNote planned, LocalDate today, Consumer<Path> then, Consumer<String> refused) {
    switch (planned) {
      case NewNote.Planned(Path file, var operation) ->
          write(file, operation, true, today, () -> then.accept(file), () -> refused.accept(""));
      case NewNote.Refused(var reason) ->
          refused.accept(messages.text("notes.refused", reason(reason)));
    }
  }

  /**
   * @param text empty if there is nothing more to say
   */
  void refuseIfTold(String text) {
    if (!text.isEmpty()) {
      refuse(text);
    }
  }

  /**
   * Says that a link leads to a note that is not there, and offers to make it.
   *
   * @param shown what the link shows
   */
  private void offer(Path file, Optional<String> shown) {
    offer(FileNames.of(state().content().roots(), file), () -> createOfLink(file, shown));
  }

  /**
   * Does the same for a link that has only the name of the note, which is then its title.
   *
   * @param from the file that has the link
   */
  private void offerName(Path from, String name) {
    offer(name, () -> createOfName(from, name));
  }

  private void offer(String name, Runnable create) {
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.INFORMATION,
                OFFER,
                messages.text("notes.offer", name),
                "",
                List.of(new Banner.Action(messages.text("notes.offer.create"), create))));
  }

  /** Makes the note that New Note makes of a title in the first folder, unless one has the name. */
  private void createOfName(Path from, String name) {
    SessionState now = state();
    List<Path> folders = folders(now);
    if (folders.isEmpty()) {
      return;
    }
    links
        .workspace()
        .ask(
            planning,
            now.content(),
            resolver -> resolver.notesNamed(from, name),
            // It may have been made since the offer.
            notes ->
                notes.stream()
                    .findFirst()
                    .ifPresentOrElse(
                        opener::open,
                        () ->
                            create(
                                name,
                                now.preferences().notes().plain(),
                                folders.getFirst(),
                                opener::open,
                                this::refuseIfTold)),
            this::tellNotPlanned);
  }

  /** Makes the note that a link names as New Note makes one, and opens it as this does. */
  private void createOfLink(Path file, Optional<String> shown) {
    SessionState now = state();
    if (now.content().files().containsKey(file)) {
      // It was made since the offer.
      opener.open(file);
      return;
    }
    plan(
        () -> writer(now).ofLink(file, shown, folders(now), now.today()),
        planned -> make(planned, now.today(), opener::open, this::refuseIfTold));
  }

  /**
   * Writes what makes a note, and asks for its folder first if this is missing.
   *
   * @param failed runs if nothing is written, once the user knows why
   */
  private void write(
      Path file,
      Operation operation,
      boolean newFile,
      LocalDate day,
      Runnable then,
      Runnable failed) {
    if (!newFile) {
      writeInFolder(file, operation, false, day, then, failed);
      return;
    }
    // An attempt to create the folder may have failed halfway: a power loss would take the note
    // too.
    session.keepFolder(
        file.getParent(),
        day,
        kept -> {
          if (kept instanceof FolderOutcome.Failed) {
            String name = name(file.getParent(), state().content());
            refuse(file, operation.name(), messages.text("notes.folder.not-kept", name));
            failed.run();
          } else {
            // Whatever else is wrong with the folder, the write says it.
            writeInFolder(file, operation, true, day, then, failed);
          }
        });
  }

  private void writeInFolder(
      Path file,
      Operation operation,
      boolean newFile,
      LocalDate day,
      Runnable then,
      Runnable failed) {
    submit(
        file,
        operation,
        newFile,
        outcome -> {
          if (isWritten(outcome)) {
            actions.tell(outcome);
            then.run();
          } else if (hasNoFolder(outcome)) {
            askFolder(
                file,
                operation.name(),
                day,
                () ->
                    submit(
                        file,
                        operation,
                        newFile,
                        again -> {
                          actions.tell(again);
                          if (isWritten(again)) {
                            then.run();
                          } else {
                            failed.run();
                          }
                        }),
                failed);
          } else {
            actions.tell(outcome);
            failed.run();
          }
        });
  }

  private void submit(Path file, Operation operation, boolean newFile, Consumer<Outcome> done) {
    session
        .writer()
        .save(
            file,
            requests ->
                newFile ? requests.creating(operation, file) : requests.onFile(operation, file),
            done);
  }

  private static boolean isWritten(Outcome outcome) {
    return outcome instanceof Outcome.Finished finished
        && finished.result() instanceof WriteResult.Written;
  }

  private static boolean hasNoFolder(Outcome outcome) {
    return outcome instanceof Outcome.Finished finished
        && finished.result() instanceof WriteResult.Refused(List<Refusal> reasons)
        && reasons.contains(Refusal.Plain.DIRECTORY_NOT_FOUND);
  }

  /**
   * Runs something once a file that is to be created has its folder, which the drive keeps, as
   * every new note does. If this cannot be, nothing runs and the user knows why.
   *
   * @param operation the name of the one that writes the file
   * @param agreed whether the user knows that a missing folder is created; else this asks
   */
  void withFolder(Path file, String operation, LocalDate day, boolean agreed, Runnable then) {
    session.keepFolder(
        file.getParent(),
        day,
        kept -> {
          switch (kept) {
            case FolderOutcome.Failed _ ->
                refuse(
                    file,
                    operation,
                    messages.text(
                        "notes.folder.not-kept", name(file.getParent(), state().content())));
            case FolderOutcome.Missing _ when agreed ->
                makeFolder(file, operation, day, then, () -> {});
            case FolderOutcome.Missing _ -> askFolder(file, operation, day, then, () -> {});
            // Whatever else is wrong with the folder, the write says it.
            default -> then.run();
          }
        });
  }

  /**
   * @param file the note that wants its folder
   * @param operation the name of the one that writes it
   */
  private void askFolder(
      Path file, String operation, LocalDate day, Runnable then, Runnable failed) {
    Path folder = file.getParent();
    String name = name(folder, state().content());
    actions.<Boolean>open(
        yes -> {
          if (!yes) {
            failed.run();
            return;
          }
          makeFolder(file, operation, day, then, failed);
        },
        answer ->
            new ConfirmSheet(
                messages.text("notes.folder.title", name),
                folder.toString(),
                messages.text("notes.folder.text"),
                messages.text("notes.folder.yes"),
                messages.text("notes.folder.no"),
                answer));
  }

  /** Creates the folder of a note, as the user has agreed. */
  private void makeFolder(
      Path file, String operation, LocalDate day, Runnable then, Runnable failed) {
    Path folder = file.getParent();
    session.createFolder(
        folder,
        day,
        outcome -> {
          if (outcome instanceof FolderOutcome.Present) {
            then.run();
          } else {
            String name = name(folder, state().content());
            refuse(file, operation, messages.text("notes.folder.failed", name, reason(outcome)));
            failed.run();
          }
        });
  }

  /** Why a folder was not created. */
  String reason(FolderOutcome outcome) {
    return switch (outcome) {
      case FolderOutcome.Present _, FolderOutcome.Missing _ -> "";
      case FolderOutcome.Taken() -> messages.text("write.reason.file-exists");
      case FolderOutcome.NotStarted(var reason) -> word(reason);
      case FolderOutcome.NotNamed() -> messages.text("notes.folder.reason.not-named");
      case FolderOutcome.Refused(var reason) -> word(reason);
      case FolderOutcome.Failed() -> messages.text("notes.folder.reason.failed");
    };
  }

  private String word(Enum<?> reason) {
    return messages.text(
        "notes.folder.reason." + reason.name().toLowerCase(Locale.ROOT).replace('_', '-'));
  }

  // --- The notes of a day and of a period ------------------------------------

  /** Opens the note of a day, and creates it first if there is none. */
  void openDay(LocalDate day) {
    openDay(day, true);
  }

  /**
   * @param creates whether to create it; it is not created twice
   */
  private void openDay(LocalDate day, boolean creates) {
    open((writer, content) -> daily(writer, content, day), day, creates, () -> openDay(day, false));
  }

  private static Optional<Found> daily(NoteWriter writer, WorkspaceContent content, LocalDate day) {
    return writer
        .daily(content.index(), content.roots(), day)
        .map(note -> new Found(note, writer.others(content.index(), content.roots(), day)));
  }

  private static Optional<Found> periodic(
      NoteWriter writer, WorkspaceContent content, NotePeriod period, LocalDate day) {
    return writer
        .periodic(period, content.index(), content.roots(), day)
        .map(note -> new Found(note, writer.others(period, content.index(), content.roots(), day)));
  }

  /** Whether the preferences want notes for days, and there is a place for them. */
  BooleanProperty dailyProperty() {
    return daily;
  }

  /**
   * Says what there is of the note of a day, in a state of the files, and changes nothing.
   *
   * @return nothing if the preferences want no notes for days
   */
  Optional<OfDay> ofDay(LocalDate day, SessionState state) {
    return of((writer, content) -> daily(writer, content, day), state);
  }

  /** Says the same of the note of the week, the month or the year of a day. */
  Optional<OfDay> ofPeriod(NotePeriod period, LocalDate day, SessionState state) {
    return of((writer, content) -> periodic(writer, content, period, day), state);
  }

  private Optional<OfDay> of(
      BiFunction<NoteWriter, WorkspaceContent, Optional<Found>> look, SessionState state) {
    WorkspaceContent content = state.content();
    if (content.roots().isEmpty()) {
      return Optional.empty();
    }
    // Nothing is made of this plan, so its identifier is never seen.
    return look.apply(new NoteWriter(state.preferences(), () -> "none"), content)
        .map(found ->
            switch (found.note()) {
              case DailyNote.InFile(Path file) ->
                  content
                      .outline(file)
                      .<OfDay>map(
                          outline -> new OfDay.There(Passage.wholeFile(outline), found.others()))
                      .orElseGet(() -> new OfDay.Refused(messages.text("notes.not-read")));
              case DailyNote.AtHeading(EntryInfo entry) ->
                  new OfDay.There(Passage.subtree(new SelectedEntry(entry)), found.others());
              case DailyNote.Missing(Path file, _, _) -> new OfDay.Missing(file);
              case DailyNote.Refused(var reason) ->
                  new OfDay.Refused(messages.text("notes.refused", reason(reason)));
            });
  }

  /**
   * Makes the page that the note of a day would be if it was created now. It may be called on any
   * thread, and writes nothing.
   *
   * @return nothing if there is a note, or if none can be made
   */
  Optional<PageContent> draft(LocalDate day, SessionState state) {
    boolean inTree =
        state.preferences().notes().daily().mode() == NotePreferences.DailyMode.DATETREE;
    return draft(
        (writer, content) -> daily(writer, content, day),
        file -> inTree ? CreateDay.find(file, day) : OptionalInt.empty(),
        state);
  }

  /** Makes the same for the note of the week, the month or the year of a day. */
  Optional<PageContent> draft(NotePeriod period, LocalDate day, SessionState state) {
    boolean inTree =
        state.preferences().notes().of(period).mode() == NotePreferences.PeriodMode.DATETREE;
    return draft(
        (writer, content) -> periodic(writer, content, period, day),
        file -> inTree ? CreatePeriod.find(file, period, period.start(day)) : OptionalInt.empty(),
        state);
  }

  /**
   * @param find returns which entry of the file the note is; nothing if it is the file
   */
  private Optional<PageContent> draft(
      BiFunction<NoteWriter, WorkspaceContent, Optional<Found>> look,
      Function<OrgFile, OptionalInt> find,
      SessionState state) {
    WorkspaceContent content = state.content();
    if (content.roots().isEmpty()) {
      return Optional.empty();
    }
    NoteWriter writer =
        new NoteWriter(
            state.preferences(),
            () -> "none",
            LocalDateTime.now(session.clock()),
            DateWords.names(messages));
    return look.apply(writer, content)
        .map(Found::note)
        .filter(DailyNote.Missing.class::isInstance)
        .map(DailyNote.Missing.class::cast)
        .map(missing -> {
          FileOutline file = FileOutline.of(writer.with(missing, content.index()));
          OptionalInt entry = find.apply(file.file());
          return entry.isPresent()
              ? PageContent.of(
                  file,
                  file.entries().get(entry.getAsInt()),
                  state.preferences(),
                  messages,
                  state.today())
              : PageContent.of(
                  file, Notes.title(file), state.preferences(), messages, state.today());
        });
  }

  /** Says that a day has other files than the one that is shown, if it has. */
  void tellOthers(OfDay.There shown) {
    tellOthers(shown.passage().path(), shown.others(), state().content());
  }

  /**
   * Creates the note of a day and opens nothing.
   *
   * @param done runs once, whether there is a note then or not; the user knows why there is none
   */
  void createDay(LocalDate day, Runnable done) {
    create((writer, content) -> daily(writer, content, day), day, done);
  }

  /** Does the same for the note of the week, the month or the year of a day. */
  void createPeriod(NotePeriod period, LocalDate day, Runnable done) {
    create((writer, content) -> periodic(writer, content, period, day), period.start(day), done);
  }

  private void create(
      BiFunction<NoteWriter, WorkspaceContent, Optional<Found>> look,
      LocalDate day,
      Runnable done) {
    SessionState now = state();
    // Of its own: another question must not take its answer away.
    background
        .slot()
        .submit(
            () -> look.apply(writer(now), now.content()),
            found -> {
              switch (found.map(Found::note).orElse(null)) {
                case DailyNote.Missing(Path file, Operation operation, boolean newFile) ->
                    write(file, operation, newFile, day, done, done);
                case DailyNote.Refused(var reason) -> {
                  refuse(messages.text("notes.refused", reason(reason)));
                  done.run();
                }
                case DailyNote.InFile _, DailyNote.AtHeading _ -> done.run();
                // The preferences have changed meanwhile.
                case null -> done.run();
              }
            },
            failure -> {
              tellNotPlanned(failure);
              done.run();
            });
  }

  /** Opens the note of the week, the month or the year of a day, and creates it as for a day. */
  void openPeriod(NotePeriod period, LocalDate day) {
    openPeriod(period, day, true);
  }

  private void openPeriod(NotePeriod period, LocalDate day, boolean creates) {
    open(
        (writer, content) -> periodic(writer, content, period, day),
        period.start(day),
        creates,
        () -> openPeriod(period, day, false));
  }

  /**
   * @param others files that are the note of the same day or period by another name
   */
  private record Found(DailyNote note, List<Path> others) {}

  /**
   * @param again opens the note once it is created
   */
  private void open(
      BiFunction<NoteWriter, WorkspaceContent, Optional<Found>> look,
      LocalDate day,
      boolean creates,
      Runnable again) {
    SessionState now = state();
    plan(
        () -> look.apply(writer(now), now.content()),
        found -> {
          if (found.isEmpty()) {
            // The preferences have changed meanwhile.
            return;
          }
          switch (found.get().note()) {
            case DailyNote.InFile(Path file) -> {
              opener.open(file);
              tellOthers(file, found.get().others(), now.content());
            }
            case DailyNote.AtHeading(EntryInfo entry) -> opener.open(entry);
            case DailyNote.Refused(var reason) ->
                refuse(messages.text("notes.refused", reason(reason)));
            case DailyNote.Missing(Path file, Operation operation, boolean newFile) -> {
              if (creates) {
                write(file, operation, newFile, day, again, () -> {});
              } else {
                tellNotRead(file);
              }
            }
          }
        });
  }

  /** Two files for a day are left as they are, and the user knows which one is shown. */
  private void tellOthers(Path file, List<Path> others, WorkspaceContent content) {
    if (!others.isEmpty()) {
      List<Path> roots = content.roots();
      tell(
          Banner.Tone.WARNING,
          Banner.Subject.of(Banner.Subject.Kind.NOTE, file),
          messages.text(
              "notes.others",
              FileNames.of(roots, file),
              others.stream()
                  .map(other -> FileNames.of(roots, other))
                  .collect(Collectors.joining(", "))));
    }
  }

  // --- A line for a day ------------------------------------------------------

  /** Asks for a line and adds it to the note of a day, which is created first if there is none. */
  void addToDay(LocalDate day) {
    askLine(day, "");
  }

  /** Asks for the line, with a text that is there already. */
  void askLine(LocalDate day, String text) {
    actions.<Optional<String>>open(
        line -> line.ifPresent(typed -> addTold(day, typed, () -> askAgain(day, typed))),
        answer -> NewNoteSheet.ofLine(messages, text, answer));
  }

  /** What was typed is not lost with a refusal; a dry run shows what it would do instead. */
  private void askAgain(LocalDate day, String line) {
    if (!state().preferences().safety().dryRun()) {
      askLine(day, line);
    }
  }

  /**
   * Adds a link to an entry to the note of a day, which is created first if there is none. The link
   * is the one that {@link #link} writes, and it is placed as {@link #addToDay} places a line.
   */
  void linkInDay(EntryInfo shown, LocalDate day) {
    actions.whenSettled(
        shown,
        entry -> {
          SessionState now = state();
          Optional<OfDay> note = ofDay(day, now);
          if (note.isEmpty()) {
            return;
          }
          Passage passage;
          switch (note.get()) {
            case OfDay.There there -> passage = there.passage();
            case OfDay.Missing(Path file) -> passage = Passage.ofNothing(file, now.preferences());
            case OfDay.Refused(String reason) -> {
              refuse(reason);
              return;
            }
          }
          links.write(
              passage,
              () -> false,
              entry.path(),
              Optional.of(entry.info()),
              "",
              new Place() {
                @Override
                public Optional<String> obstacle(String link) {
                  return Optional.empty();
                }

                @Override
                public void insert(String link) {
                  addTold(day, link, () -> {});
                }

                @Override
                public void leave(String why) {
                  refuseIfTold(why);
                }
              });
        });
  }

  /**
   * Adds a line to the note of a day, and says in which file it is.
   *
   * @param failed runs if nothing is added, once the user knows why
   */
  private void addTold(LocalDate day, String line, Runnable failed) {
    add(
        line,
        day,
        true,
        planning,
        file ->
            window
                .banners()
                .show(
                    new Banner(
                        Banner.Tone.INFORMATION,
                        Banner.Subject.of(Banner.Subject.Kind.CAPTURE, file),
                        messages.text(
                            "capture.done", FileNames.of(state().content().roots(), file)),
                        "",
                        List.of(
                            new Banner.Action(
                                messages.text("capture.show"), () -> opener.open(file))))),
        failed);
  }

  /**
   * Adds a line to the note of a day without a question, in the same way. Lines that come while
   * another one is added wait for it.
   *
   * @param done gets whether the line is in the file; else the user knows why
   */
  void addLine(LocalDate day, String line, Consumer<Boolean> done) {
    entries.add(
        () -> add(line, day, true, adding, _ -> endLine(done, true), () -> endLine(done, false)));
    if (entries.size() == 1) {
      entries.peek().run();
    }
  }

  private void endLine(Consumer<Boolean> done, boolean added) {
    entries.remove();
    done.accept(added);
    if (!entries.isEmpty()) {
      entries.peek().run();
    }
  }

  /**
   * @param creates whether to create the note; it is not created twice
   * @param slot where it is planned
   * @param written gets the file of the note
   * @param failed runs if the line is not added
   */
  private void add(
      String line,
      LocalDate day,
      boolean creates,
      Background.Slot slot,
      Consumer<Path> written,
      Runnable failed) {
    SessionState now = state();
    slot.submit(
        () -> daily(writer(now), now.content(), day),
        found -> {
          if (found.isEmpty()) {
            // The preferences have changed meanwhile.
            failed.run();
            return;
          }
          switch (found.get().note()) {
            case DailyNote.InFile(Path file) -> {
              addTo(file, line, day, written, failed);
              tellOthers(file, found.get().others(), now.content());
            }
            case DailyNote.AtHeading(EntryInfo entry) ->
                addTo(entry.file().path(), line, day, written, failed);
            case DailyNote.Refused(var reason) -> {
              refuse(messages.text("notes.refused", reason(reason)));
              failed.run();
            }
            case DailyNote.Missing(Path file, Operation operation, boolean newFile) -> {
              if (creates) {
                write(
                    file,
                    operation,
                    newFile,
                    day,
                    () -> add(line, day, false, slot, written, failed),
                    failed);
              } else {
                tellNotRead(file);
                failed.run();
              }
            }
          }
        },
        failure -> {
          tellNotPlanned(failure);
          failed.run();
        });
  }

  private void addTo(
      Path file, String line, LocalDate day, Consumer<Path> written, Runnable failed) {
    submit(
        file,
        entry(file, line, day),
        false,
        outcome -> {
          actions.tell(outcome);
          if (isWritten(outcome)) {
            written.accept(file);
          } else {
            failed.run();
          }
        });
  }

  /** The keywords are those of the file; one that is new has those of the preferences. */
  private CaptureEntry entry(Path file, String line, LocalDate day) {
    NoteWriter writer = writer(state());
    return state()
        .content()
        .outline(file)
        .map(outline -> writer.entry(line, day, outline.file().settings().keywords()))
        .orElseGet(() -> writer.entry(line, day));
  }

  // --- The properties of a day -----------------------------------------------

  private DayProperties dayProperties(SessionState state, Supplier<String> ids) {
    return new DayProperties(
        state.preferences(),
        ids,
        LocalDateTime.now(session.clock()),
        DateWords.names(messages),
        state.content().index(),
        state.content().roots());
  }

  /**
   * Returns the properties that the preferences want at the head of a day. It may be called on any
   * thread, and writes nothing.
   */
  List<DayProperties.Value> properties(LocalDate day, SessionState state) {
    // Nothing is made of the plan of a note, so its identifier is never seen.
    return dayProperties(state, () -> "none")
        .of(day, state.preferences().notes().daily().properties());
  }

  /**
   * Gives a property of a day a value, or removes it. A day without a note gets its note with the
   * property in it, in one write. Changes and lines that come meanwhile wait for it.
   *
   * @param done runs once, whether it is written or not; the user knows why if it is not
   */
  void setProperty(LocalDate day, String name, Optional<String> value, Runnable done) {
    entries.add(() -> changeProperty(day, name, value, () -> endLine(_ -> done.run(), true)));
    if (entries.size() == 1) {
      entries.peek().run();
    }
  }

  private void changeProperty(LocalDate day, String name, Optional<String> value, Runnable done) {
    SessionState now = state();
    if (now.content().roots().isEmpty()) {
      done.run();
      return;
    }
    adding.submit(
        () -> {
          DayProperties days = dayProperties(now, identifiers(now));
          return value.isPresent() ? days.set(day, name, value.get()) : days.remove(day, name);
        },
        change -> {
          switch (change.orElse(null)) {
            case Change.OfFile(Path file, Operation operation) ->
                write(file, operation, false, day, done, done);
            case Change.InNewFile(Path file, Operation operation) ->
                write(file, operation, true, day, done, done);
            case Change.OfHeading(EntryInfo heading, Operation operation) ->
                actions.submit(
                    orgami.app.write.Change.of(new SelectedEntry(heading), operation),
                    _ -> done.run());
            case Change.Refused(var reason) -> {
              refuse(reason(reason));
              done.run();
            }
            case Change.Unneeded() -> done.run();
            // The preferences have changed meanwhile.
            case null -> done.run();
          }
        },
        failure -> {
          tellNotPlanned(failure);
          done.run();
        });
  }

  // --- Links to notes --------------------------------------------------------

  /** Asks for a note, or for the title of a new one, and writes a link to it. */
  void link(Passage passage, BooleanSupplier unsaved, String selected, Place place) {
    SessionState now = state();
    WorkspaceContent content = now.content();
    List<Path> folders = folders(now);
    List<NotePreferences.Kind> kinds = kinds(now);
    Background.Slot searching = background.slot();
    LinkSheet.Search search =
        (typed, kind, found) ->
            searching.submit(
                () -> rows(typed, now, folders.getFirst(), kinds.get(Math.max(0, kind))),
                found,
                failure -> {
                  LOG.error("The notes could not be found: {0}", LogValue.type(failure));
                  found.accept(List.of());
                });
    actions.<Optional<LinkSheet.Choice>>open(
        chosen -> {
          searching.cancel();
          if (chosen.isEmpty()) {
            place.leave("");
            return;
          }
          LinkSheet.Choice choice = chosen.get();
          Consumer<Path> write =
              file -> links.write(passage, unsaved, file, Optional.empty(), choice.shown(), place);
          choice
              .candidate()
              .map(Candidate::file)
              .ifPresentOrElse(
                  write,
                  () ->
                      create(
                          choice.typed(),
                          kinds.get(Math.max(0, choice.kind())),
                          folders.getFirst(),
                          write,
                          place::leave));
        },
        answer ->
            new LinkSheet(
                messages,
                messages.text("notes.link.title"),
                messages.text("notes.link.prompt"),
                selected,
                names(kinds),
                search,
                answer));
  }

  /** The notes whose title or path has each word that is typed, then a new note of this title. */
  private List<LinkSheet.Row> rows(
      String typed, SessionState state, Path folder, NotePreferences.Kind kind) {
    WorkspaceContent content = state.content();
    Stream<LinkSheet.Row> known =
        matching(
                typed,
                Notes.list(
                    content.index(),
                    content.roots(),
                    state.preferences().notes(),
                    content::isArchive),
                content.roots(),
                FileNames.SEPARATOR)
            .limit(LinkSheet.LIMIT)
            .map(note -> row(note, content));
    Stream<LinkSheet.Row> fresh =
        typed.isBlank()
            ? Stream.empty()
            : Stream.of(
                new LinkSheet.Row(
                    messages.text("notes.link.new", typed.strip()),
                    name(Notes.folder(folder, kind), content),
                    Optional.empty()));
    return Stream.concat(known, fresh).toList();
  }

  /** Returns the notes whose title or path has each word that is typed. */
  static Stream<Note> matching(String typed, List<Note> notes, List<Path> roots, String separator) {
    List<String> words =
        List.of(PlainText.of(FileNames.toFind(typed.strip(), separator)).split("\\s+"));
    return notes.stream()
        .filter(note -> {
          String name = note.title() + " " + FileNames.of(roots, note.file());
          String text = PlainText.of(FileNames.toFind(name, separator));
          return words.stream().allMatch(text::contains);
        });
  }

  private static LinkSheet.Row row(Note note, WorkspaceContent content) {
    String path = FileNames.of(content.roots(), note.file());
    return new LinkSheet.Row(
        note.title(),
        path,
        Optional.of(new Candidate(Kind.FILE, path, note.file(), Optional.empty())));
  }
}
