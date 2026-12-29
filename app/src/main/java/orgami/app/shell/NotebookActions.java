package orgami.app.shell;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import orgami.app.command.CommandId;
import orgami.app.controls.ConfirmSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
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
import orgami.engine.index.EntryInfo;
import orgami.engine.index.NewIdentifiers;
import orgami.engine.index.PlainText;
import orgami.engine.links.LinkCompletion.Candidate;
import orgami.engine.links.LinkCompletion.Kind;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NewNote;
import orgami.engine.notes.Note;
import orgami.engine.notes.NoteWriter;
import orgami.engine.notes.Notes;
import orgami.engine.operations.Operation;
import orgami.engine.preferences.NotePreferences;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.Refusal;
import orgami.store.WriteResult;

/**
 * New notes, the note of a day, and links to notes. A note is a file like the others: what is here
 * finds or creates it, then hands it to the editor. A folder that is missing is created only when
 * the user agrees. Used on the JavaFX Application Thread.
 */
final class NotebookActions {
  private static final Log LOG = Log.of(NotebookActions.class);

  /** Opens notes in the editor, once what is typed there is saved. */
  interface Opener {
    void open(Path file);

    void open(EntryInfo entry);
  }

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final EntryActions actions;
  private final LinkActions links;
  private final Opener opener;
  private final Background background;
  private final Background.Slot planning;

  /** Whether the preferences name a folder for notes, or want notes for days. */
  private final BooleanProperty notes = new SimpleBooleanProperty();

  private final BooleanProperty daily = new SimpleBooleanProperty();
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
    this.opener = opener;
    this.background = background;
    this.planning = background.slot();
    session
        .stateProperty()
        .subscribe(state -> {
          List<Path> roots = state.content().roots();
          NotePreferences preferences = state.preferences().notes();
          notes.set(!Notes.folders(roots, preferences).isEmpty());
          daily.set(
              !roots.isEmpty() && preferences.daily().mode() != NotePreferences.DailyMode.OFF);
        });
    String reason = messages.text("palette.reason.no-folder");
    var commands = window.commands();
    commands.presentWhile(CommandId.NEW_NOTE, notes);
    commands.on(CommandId.NEW_NOTE, this::startNote, actions.available().and(ready), reason);
    commands.presentWhile(CommandId.OPEN_DAILY_NOTE, daily);
    commands.on(
        CommandId.OPEN_DAILY_NOTE,
        () -> openDay(state().today()),
        actions.available().and(ready),
        reason);
    commands.presentWhile(CommandId.LINK_TO_NOTE, notes);
  }

  /** Sets where the identifiers of new notes come from. */
  void setIdentifiers(Supplier<UUID> source) {
    identifiers = source;
  }

  private SessionState state() {
    return session.stateProperty().get();
  }

  private NoteWriter writer(SessionState state) {
    return new NoteWriter(
        state.preferences(),
        new NewIdentifiers(identifiers, state.preferences().ids(), state.content().index()));
  }

  /** Looks for something in the background; only the last question has an answer. */
  private <T> void plan(Callable<T> work, Consumer<T> then) {
    planning.submit(
        work,
        then,
        // The message of an exception may hold a text of a file.
        failure -> {
          LOG.error("A note could not be planned: {0}", LogValue.type(failure));
          refuse(messages.text("notes.failed"));
        });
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

  private void startNote() {
    SessionState now = state();
    List<Path> folders = folders(now);
    actions.<Optional<NewNoteSheet.Wanted>>open(
        wanted ->
            wanted.ifPresent(note ->
                create(
                    note.title(),
                    folders.get(note.folder()),
                    opener::open,
                    text -> {
                      if (!text.isEmpty()) {
                        refuse(text);
                      }
                    })),
        answer ->
            new NewNoteSheet(
                messages,
                folders.stream().map(folder -> name(folder, now.content())).toList(),
                answer));
  }

  /**
   * Creates a note.
   *
   * @param then gets its file
   * @param refused gets the reason if there is none; empty if it was told or if the user gave up
   */
  private void create(String title, Path folder, Consumer<Path> then, Consumer<String> refused) {
    SessionState now = state();
    plan(
        () -> writer(now).note(title, folder, now.content().files().keySet(), now.today()),
        planned -> {
          switch (planned) {
            case NewNote.Planned(Path file, var operation) ->
                write(
                    file,
                    operation,
                    true,
                    now.today(),
                    () -> then.accept(file),
                    () -> refused.accept(""));
            case NewNote.Refused(var reason) ->
                refused.accept(messages.text("notes.refused", reason(reason)));
          }
        });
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
          session.createFolder(
              folder,
              day,
              outcome -> {
                if (outcome instanceof FolderOutcome.Present) {
                  then.run();
                } else {
                  refuse(
                      file, operation, messages.text("notes.folder.failed", name, reason(outcome)));
                  failed.run();
                }
              });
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

  private String reason(FolderOutcome outcome) {
    return switch (outcome) {
      case FolderOutcome.Present _, FolderOutcome.Missing _ -> "";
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

  // --- The note of a day -----------------------------------------------------

  /** Opens the note of a day, and creates it first if there is none. */
  void openDay(LocalDate day) {
    openDay(day, true);
  }

  /**
   * @param creates whether to create it; it is not created twice
   */
  private void openDay(LocalDate day, boolean creates) {
    SessionState now = state();
    plan(
        () -> writer(now).daily(now.content().index(), now.content().roots(), day),
        found -> {
          if (found.isEmpty()) {
            // The preferences have changed meanwhile.
            return;
          }
          switch (found.get()) {
            case DailyNote.InFile(Path file) -> opener.open(file);
            case DailyNote.AtHeading(EntryInfo entry) -> opener.open(entry);
            case DailyNote.Refused(var reason) ->
                refuse(messages.text("notes.refused", reason(reason)));
            case DailyNote.Missing(Path file, Operation operation, boolean newFile) -> {
              if (creates) {
                write(file, operation, newFile, day, () -> openDay(day, false), () -> {});
              } else {
                tellNotRead(file);
              }
            }
          }
        });
  }

  // --- Links to notes --------------------------------------------------------

  /** Asks for a note, or for the title of a new one, and writes a link to it. */
  void link(Passage passage, BooleanSupplier unsaved, String selected, Place place) {
    SessionState now = state();
    WorkspaceContent content = now.content();
    List<Path> folders = folders(now);
    Background.Slot searching = background.slot();
    LinkSheet.Search search =
        (typed, found) ->
            searching.submit(
                () -> rows(typed, now, folders),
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
                  write, () -> create(choice.typed(), folders.getFirst(), write, place::leave));
        },
        answer ->
            new LinkSheet(
                messages,
                messages.text("notes.link.title"),
                messages.text("notes.link.prompt"),
                selected,
                search,
                answer));
  }

  /** The notes whose title or path has each word that is typed, then a new note of this title. */
  private List<LinkSheet.Row> rows(String typed, SessionState state, List<Path> folders) {
    WorkspaceContent content = state.content();
    List<String> words = List.of(PlainText.of(typed.strip()).split("\\s+"));
    Stream<LinkSheet.Row> known =
        Notes.list(content.index(), folders, content::isArchive).stream()
            .filter(note -> {
              String text =
                  PlainText.of(note.title() + " " + FileNames.of(content.roots(), note.file()));
              return words.stream().allMatch(text::contains);
            })
            .limit(LinkSheet.LIMIT)
            .map(note -> row(note, content));
    Stream<LinkSheet.Row> fresh =
        typed.isBlank()
            ? Stream.empty()
            : Stream.of(
                new LinkSheet.Row(
                    messages.text("notes.link.new", typed.strip()),
                    name(folders.getFirst(), content),
                    Optional.empty()));
    return Stream.concat(known, fresh).toList();
  }

  private static LinkSheet.Row row(Note note, WorkspaceContent content) {
    String path = FileNames.of(content.roots(), note.file());
    return new LinkSheet.Row(
        note.title(),
        path,
        Optional.of(new Candidate(Kind.FILE, path, note.file(), Optional.empty())));
  }
}
