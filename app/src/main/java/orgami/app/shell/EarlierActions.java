package orgami.app.shell;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableBooleanValue;
import orgami.app.command.CommandId;
import orgami.app.controls.ConfirmSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.DateWords;
import orgami.app.model.FileNames;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.shell.NotebookActions.OfDay;
import orgami.app.views.WriteBanners;
import orgami.app.views.WriterChanges;
import orgami.app.work.Background;
import orgami.app.write.SelectedEntry;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.journal.CarryOver;
import orgami.engine.journal.DayJournal.EarlierTask;
import orgami.engine.journal.EarlierNotes;
import orgami.engine.journal.EarlierNotes.OpenTask;
import orgami.engine.operations.NoteInput;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.NotePreferences.DailyMode;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The open tasks that are left in the notes of earlier days: what the day of today lists of them,
 * and their move to the note of today, all with one command or one from its line. Nothing moves by
 * itself. The files are looked through in the background; the rest is on the JavaFX Application
 * Thread.
 */
final class EarlierActions {
  private static final Log LOG = Log.of(EarlierActions.class);

  /** How many files are named. */
  private static final int NAMED = 3;

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final EntryActions actions;
  private final StructureActions structure;
  private final NotebookActions notebook;
  private final Consumer<Runnable> leave;
  private final Background.Slot looking;
  private final Background.Slot asking;

  /** Why no task can be moved, in words; nothing if one can. */
  private final ReadOnlyObjectWrapper<Optional<String>> obstacle;

  /** What {@link #obstacle} was found in. */
  private SessionState seen;

  /**
   * What there is to move.
   *
   * @param staying those in files that cannot be written
   * @param created the file of the note of today, if it is created first
   * @param obstacle why none of them can be moved
   */
  private record Found(
      List<OpenTask> movable,
      List<OpenTask> staying,
      Optional<Path> created,
      Optional<String> obstacle) {
    static Found nothing(String obstacle) {
      return new Found(List.of(), List.of(), Optional.empty(), Optional.of(obstacle));
    }

    /** Describes the sizes only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Found[movable=" + movable.size() + ", staying=" + staying.size() + "]";
    }
  }

  /**
   * @param ready whether the files are read
   * @param leave runs something once the text that is edited is saved and left
   */
  EarlierActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      StructureActions structure,
      NotebookActions notebook,
      ObservableBooleanValue ready,
      Consumer<Runnable> leave) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.actions = actions;
    this.structure = structure;
    this.notebook = notebook;
    this.leave = leave;
    this.looking = background.slot();
    this.asking = background.slot();
    this.obstacle =
        new ReadOnlyObjectWrapper<>(
            this, "obstacle", Optional.of(messages.text("palette.reason.no-folder")));
    var available = actions.available();
    window
        .commands()
        .on(
            CommandId.CARRY_OVER_OPEN_TASKS,
            () -> leave.accept(this::ask),
            Bindings.createObjectBinding(
                () ->
                    !ready.get()
                        ? Optional.of(messages.text("palette.reason.no-folder"))
                        : !available.get()
                            ? Optional.of(messages.text("palette.reason.sheet"))
                            : structure.busyProperty().get()
                                ? Optional.of(messages.text("refile.busy"))
                                : obstacle.get(),
                ready,
                available,
                structure.busyProperty(),
                obstacle));
    session.stateProperty().subscribe(this::look);
  }

  /**
   * Why no task of an earlier note can be moved now, in words; nothing if one can. It follows the
   * files a moment later.
   */
  ReadOnlyObjectProperty<Optional<String>> obstacleProperty() {
    return obstacle.getReadOnlyProperty();
  }

  private void look(SessionState state) {
    if (seen != null
        && state.content() == seen.content()
        && state.today().equals(seen.today())
        && state.preferences() == seen.preferences()
        && state.hasInvalidPreferences() == seen.hasInvalidPreferences()) {
      return;
    }
    seen = state;
    looking.submit(
        () -> find(state).obstacle(),
        obstacle::set,
        failure -> {
          tellFailure(failure);
          obstacle.set(Optional.of(messages.text("carry-over.failed")));
        });
  }

  /** The message of an exception may hold a text of a file. */
  private static void tellFailure(Throwable failure) {
    LOG.error("The earlier notes could not be looked through: {0}", LogValue.type(failure));
  }

  // --- Which tasks -----------------------------------------------------------

  /**
   * Returns the tasks that a day lists: today alone has any, and only if the preferences offer to
   * move them and the note of today is there or has a root to go to: its folder in there is created
   * with it. Not on the JavaFX Application Thread.
   */
  List<EarlierTask> listed(LocalDate day, SessionState state) {
    Background.requireBackground();
    if (!day.equals(state.today()) || notOffered(state).isPresent()) {
      return List.of();
    }
    boolean hasPlace =
        switch (note(state)) {
          case OfDay.There _ -> true;
          case OfDay.Missing(Path file) -> Files.isDirectory(root(file, state));
          case OfDay.Refused _ -> false;
        };
    if (!hasPlace) {
      return List.of();
    }
    return tasks(state).stream().map(task -> new EarlierTask(task.entry(), task.day())).toList();
  }

  private Optional<String> notOffered(SessionState state) {
    NotePreferences.Daily daily = state.preferences().notes().daily();
    if (state.content().roots().isEmpty()) {
      return Optional.of(messages.text("palette.reason.no-folder"));
    }
    if (daily.mode() == DailyMode.OFF) {
      return Optional.of(messages.text("carry-over.no-daily"));
    }
    return daily.carryOver() == NotePreferences.CarryOver.OFF
        ? Optional.of(messages.text("carry-over.off"))
        : Optional.empty();
  }

  /** An archive is no note of a day, whatever its name. */
  private static List<OpenTask> tasks(SessionState state) {
    WorkspaceContent content = state.content();
    List<FileOutline> files =
        content.index().files().stream()
            .map(FileIndex::outline)
            .filter(file -> !content.isArchive(file.file().path()))
            .toList();
    NotePreferences notes = state.preferences().notes();
    return EarlierNotes.of(
        notes, content.roots(), files, state.today(), notes.daily().carryOverDays());
  }

  /** The note of today; the preferences want notes of the days. */
  private OfDay note(SessionState state) {
    return notebook.ofDay(state.today(), state).orElseThrow();
  }

  /** The folder of the workspace that a note is in. */
  private static Path root(Path note, SessionState state) {
    return state.content().roots().stream()
        .filter(note::startsWith)
        .findFirst()
        .orElseGet(note::getParent);
  }

  /** Why the file of a note cannot be created, as far as its folder says. */
  private Optional<String> noPlace(Path note, SessionState state) {
    Path root = root(note, state);
    if (!Files.isDirectory(root)) {
      return Optional.of(messages.text("carry-over.no-folder", name(root, state)));
    }
    Path there = note.getParent();
    while (!there.equals(root) && Files.notExists(there)) {
      there = there.getParent();
    }
    return Files.isWritable(there)
        ? Optional.empty()
        : Optional.of(messages.text("carry-over.folder-read-only", name(there, state)));
  }

  private Found find(SessionState state) {
    Optional<String> refused = notOffered(state);
    if (refused.isPresent()) {
      return Found.nothing(refused.get());
    }
    List<OpenTask> tasks = tasks(state);
    if (tasks.isEmpty()) {
      return Found.nothing(
          messages.count(
              "carry-over.nothing", state.preferences().notes().daily().carryOverDays()));
    }
    Path note;
    switch (note(state)) {
      case OfDay.There there -> note = there.passage().path();
      case OfDay.Missing(Path file) -> note = file;
      case OfDay.Refused(String reason) -> {
        return Found.nothing(reason);
      }
    }
    Optional<Path> created =
        Optional.of(note).filter(file -> !state.content().files().containsKey(file));
    Optional<String> noPlace = created.flatMap(file -> noPlace(file, state));
    if (noPlace.isPresent()) {
      return Found.nothing(noPlace.get());
    }
    Optional<String> locked = WriterChanges.obstacle(note, state, messages);
    if (locked.isPresent()) {
      return Found.nothing(messages.text("carry-over.read-only", name(note, state), locked.get()));
    }
    List<OpenTask> movable = new ArrayList<>();
    List<OpenTask> staying = new ArrayList<>();
    for (OpenTask task : tasks) {
      (WriterChanges.obstacle(task.entry().file().path(), state, messages).isEmpty()
              ? movable
              : staying)
          .add(task);
    }
    return new Found(
        movable,
        staying,
        created,
        movable.isEmpty()
            ? Optional.of(messages.text("carry-over.all-read-only", files(staying, state)))
            : Optional.empty());
  }

  private static String name(Path file, SessionState state) {
    String name = FileNames.of(state.content().roots(), file);
    return name.isEmpty() ? file.getFileName().toString() : name;
  }

  private String files(List<OpenTask> tasks, SessionState state) {
    List<String> names =
        tasks.stream().map(task -> name(task.entry().file().path(), state)).distinct().toList();
    String some = names.stream().limit(NAMED).collect(Collectors.joining(", "));
    return names.size() <= NAMED
        ? some
        : some + " " + messages.count("structure.others", names.size() - NAMED);
  }

  // --- The command -----------------------------------------------------------

  private void ask() {
    find(Optional.empty(), this::ask);
  }

  /**
   * Does what the command does for some tasks only, of any state of the files. The text that is
   * edited must have been left.
   */
  void ask(List<EntryInfo> among) {
    find(Optional.of(among), this::ask);
  }

  /**
   * Moves one task to the note of today at once, with what is under it. The text that is edited
   * must have been left.
   */
  void move(EntryInfo task) {
    actions.whenSettled(
        task,
        now -> find(Optional.of(List.of(now.info())), (found, state) -> move(found, state, false)));
  }

  private interface Then {
    void go(Found found, SessionState state);
  }

  /** Looks at what the files have now, and says so if there is nothing to move. */
  private void find(Optional<List<EntryInfo>> among, Then then) {
    // A change on its way may be one of these files.
    session
        .writer()
        .alone(release -> {
          SessionState state = session.stateProperty().get();
          asking.submit(
              () -> among(find(state), among, state),
              found -> {
                release.run();
                if (found.obstacle().isPresent()) {
                  refuse(found.obstacle().get());
                } else if (actions.available().get()) {
                  then.go(found, state);
                }
              },
              failure -> {
                release.run();
                tellFailure(failure);
                refuse(messages.text("carry-over.failed"));
              });
        });
  }

  private Found among(Found found, Optional<List<EntryInfo>> among, SessionState state) {
    if (among.isEmpty() || found.obstacle().isPresent()) {
      return found;
    }
    Set<EntryInfo> wanted =
        among.get().stream()
            .map(shown -> SelectedEntry.now(shown, state.content()))
            .collect(Collectors.toSet());
    List<OpenTask> movable =
        found.movable().stream().filter(task -> wanted.contains(task.entry())).toList();
    return new Found(
        movable,
        found.staying().stream().filter(task -> wanted.contains(task.entry())).toList(),
        found.created(),
        movable.isEmpty()
            ? Optional.of(
                messages.text(
                    "carry-over.gone",
                    wanted.stream()
                        .map(task -> name(task.file().path(), state))
                        .distinct()
                        .sorted()
                        .limit(NAMED)
                        .collect(Collectors.joining(", "))))
            : Optional.empty());
  }

  private void refuse(String text) {
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.REFUSAL,
                new Banner.Subject(Banner.Subject.Kind.NOTE, Optional.empty(), text),
                messages.text("write.none.title"),
                text,
                List.of()));
  }

  private void ask(Found found, SessionState state) {
    List<OpenTask> tasks = found.movable();
    List<String> text = new ArrayList<>();
    long days = tasks.stream().map(OpenTask::day).distinct().count();
    LocalDate first =
        tasks.stream().map(OpenTask::day).min(Comparator.naturalOrder()).orElseThrow();
    String oldest = new DateWords(messages, state.today()).full(first);
    text.add(
        days == 1
            ? messages.text("carry-over.day", oldest)
            : messages.text("carry-over.days", messages.whole(days), oldest));
    found
        .created()
        .ifPresent(note -> {
          Path folder = note.getParent();
          text.add(
              Files.isDirectory(folder)
                  ? messages.text("carry-over.creates")
                  : messages.text("carry-over.creates-folder", name(folder, state)));
        });
    if (!found.staying().isEmpty()) {
      text.add(
          messages.count("carry-over.staying", found.staying().size())
              + " "
              + files(found.staying(), state));
    }
    actions.<Boolean>open(
        yes -> {
          if (yes) {
            move(found, state, true);
          }
        },
        answer ->
            new ConfirmSheet(
                messages.count("carry-over.title", tasks.size()),
                new WriteBanners(messages, file -> name(file, state), (_, _) -> {})
                    .titles(entries(tasks), "\n"),
                String.join("\n", text),
                messages.text("carry-over.yes"),
                messages.text("note.cancel"),
                answer));
  }

  private static List<SelectedEntry> entries(List<OpenTask> tasks) {
    return tasks.stream().map(OpenTask::entry).map(SelectedEntry::new).toList();
  }

  /**
   * Moves the tasks that the user was told of, as they were then: one that has changed since
   * refuses the whole. A note that is created has its folder first; if nothing is moved after all,
   * the folder stays, empty.
   *
   * @param agreed whether the user knows that a missing folder is created
   */
  private void move(Found found, SessionState state, boolean agreed) {
    Runnable move =
        () ->
            structure.carryOver(
                entries(found.movable()), note -> plan(found.movable(), state, note));
    found
        .created()
        .ifPresentOrElse(
            note -> notebook.withFolder(note, "refile-entry", state.today(), agreed, move), move);
  }

  /** Not on the JavaFX Application Thread. */
  private CarryOver.Planned plan(List<OpenTask> tasks, SessionState state, NoteInput note) {
    return CarryOver.of(
        state.preferences(),
        notebook.writer(state),
        state.content().index(),
        state.content().roots(),
        state.today(),
        tasks,
        note);
  }
}
