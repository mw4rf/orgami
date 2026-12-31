package orgami.app.shell;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.Observable;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.ObjectBinding;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCombination;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.Shortcuts;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.FileChangeSheet;
import orgami.app.controls.FileChangeSheet.Agreed;
import orgami.app.controls.FolderSheet;
import orgami.app.controls.NameSheet;
import orgami.app.controls.Naming;
import orgami.app.controls.SidebarView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.links.WorkspaceLinks;
import orgami.app.model.Banner;
import orgami.app.model.FileNames;
import orgami.app.model.SidebarItem;
import orgami.app.platform.FileRevealer;
import orgami.app.session.FilesOnDisk;
import orgami.app.session.FolderOutcome;
import orgami.app.session.Session;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.views.ReadOnlyTexts;
import orgami.app.views.TrashSheet;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.Concern;
import orgami.app.write.FilesOutcome;
import orgami.app.write.Outcome;
import orgami.app.write.Writer;
import orgami.engine.links.FileMentions;
import orgami.engine.links.FileMove;
import orgami.engine.links.LinkChanges;
import orgami.engine.links.LinkResolver;
import orgami.engine.notes.NoteNames;
import orgami.engine.phrase.NamePhrase;
import orgami.engine.preferences.PreferencesDocument;
import orgami.engine.write.OperationRequests;
import orgami.store.FileCommand;
import orgami.store.FileOperation;
import orgami.store.FilePreview;
import orgami.store.FileResult;
import orgami.store.FileSnapshot;
import orgami.store.GateVerdict;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.PortableName;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.TrashList;
import orgami.store.TrashedFile;
import orgami.store.WriteResult;

/**
 * Creates, renames, moves, trashes and restores files and folders. What a command is about is the
 * line of the sidebar that the cursor is on if the sidebar has the keyboard, else the file in
 * sight. The links that lead to a file follow it in the same step; a sheet says so first. Used on
 * the JavaFX Application Thread.
 */
final class FileActions {
  static final List<CommandId> MAKING = List.of(CommandId.NEW_NOTE_HERE, CommandId.NEW_FOLDER);
  static final List<CommandId> CHANGING =
      List.of(CommandId.RENAME_FILE, CommandId.MOVE_FILE, CommandId.TRASH_FILE);

  /** The moves that are known, to follow those that are undone. */
  private static final int REMEMBERED = 200;

  /** How many files a sheet names. */
  private static final int NAMED = 5;

  private static final Log LOG = Log.of(FileActions.class);

  /** The rest of the window. */
  interface Surroundings {
    /** A folder may be there that no file tells. */
    void looksAgain();

    /** A folder without files has another path; no state of the files says so. */
    void moved(FileMove move);

    /** A file is in the trash, or a folder with all its files. */
    void trashed(Path gone);
  }

  /**
   * What a command is about.
   *
   * @param line its line in the sidebar, if it is that which was chosen
   */
  private record Target(Path path, boolean isFolder, Optional<SidebarItem.Key> line) {
    /** The folder for what is made beside a file, or in a folder. */
    Path folder() {
      return isFolder ? path : path.getParent();
    }

    /** Describes nothing: names of files never reach a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Target[folder=" + isFolder + "]";
    }
  }

  /**
   * All that a change of place needs.
   *
   * @param keys those of the preferences that name what moves
   * @param title the one that goes with the new name
   */
  private record Plan(
      FileOperation operation,
      FileMove move,
      LinkChanges links,
      List<String> keys,
      Optional<String> title) {
    boolean isSilent() {
      return links.isEmpty() && keys.isEmpty() && title.isEmpty();
    }
  }

  /**
   * What is lost with a file or a folder that goes to the trash.
   *
   * @param contents what is in a folder
   */
  private record Loss(
      Optional<TrashedFile.Contents> contents, SortedMap<Path, Integer> links, List<String> keys) {}

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final EntryActions actions;
  private final WorkspaceLinks links;

  /** The sidebar, then what else has its lines. */
  private final List<SidebarView> sidebars;

  private final NotebookActions notebook;
  private final ObservableBooleanValue unsaved;
  private final ObservableValue<Optional<Path>> file;
  private final Surroundings surroundings;
  private final WriteBanners banners;
  private final Background.Slot looking;

  /**
   * Whether a folder may come or go by an undo while no file says so: this window has moved one
   * without files.
   */
  private boolean emptyFolders;

  /** The lines that have the keyboard; nothing if none do. */
  private final ObjectProperty<Optional<SidebarView>> inLines =
      new SimpleObjectProperty<>(this, "inLines", Optional.empty());

  private final ObjectBinding<Optional<Target>> target;
  private final List<FileMove> moves = new ArrayList<>();
  private FileRevealer revealer = FileRevealer.NONE;

  /**
   * @param sidebars the sidebar, then what else has lines of files
   * @param unsaved whether the note editor has a text that is not in its file
   * @param file the file in sight
   */
  FileActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      WorkspaceLinks links,
      List<SidebarView> sidebars,
      NotebookActions notebook,
      ObservableBooleanValue unsaved,
      ObservableValue<Optional<Path>> file,
      Surroundings surroundings) {
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.actions = actions;
    this.links = links;
    this.sidebars = List.copyOf(sidebars);
    this.notebook = notebook;
    this.unsaved = unsaved;
    this.file = file;
    this.surroundings = surroundings;
    this.banners = new WriteBanners(messages, this::name, (_, _) -> {});
    this.looking = background.slot();
    window.stage().getScene().focusOwnerProperty().addListener((_, _, owner) -> focusMoved(owner));
    target =
        Bindings.createObjectBinding(
            () ->
                inLines.get().isPresent()
                    ? inLines.get().get().currentProperty().get().flatMap(FileActions::target)
                    : file.getValue().map(path -> new Target(path, false, Optional.empty())),
            Stream.concat(
                    Stream.of(inLines, file),
                    this.sidebars.stream().map(SidebarView::currentProperty))
                .toArray(Observable[]::new));
    Commands commands = window.commands();
    for (CommandId id : all()) {
      ObservableValue<Optional<String>> obstacle =
          Bindings.createObjectBinding(
              () -> obstacle(id, target.get()),
              target,
              session.stateProperty(),
              unsaved,
              actions.available());
      commands.on(id, () -> run(id, target.get()), obstacle);
    }
    this.sidebars.forEach(sidebar -> sidebar.setShortcuts(shortcuts(commands)));
    session
        .writer()
        .undoableProperty()
        .subscribe(_ -> {
          if (emptyFolders) {
            surroundings.looksAgain();
          }
        });
  }

  private static List<CommandId> all() {
    return Stream.of(
            MAKING, CHANGING, List.of(CommandId.REVEAL_FILE), List.of(CommandId.SHOW_TRASH))
        .flatMap(List::stream)
        .toList();
  }

  void setRevealer(FileRevealer revealer) {
    this.revealer = revealer;
  }

  // --- What a command is about -----------------------------------------------

  /** A menu, the palette or a sheet has the keyboard for a moment only. */
  private void focusMoved(Node owner) {
    if (owner == null) {
      return;
    }
    for (Node node = owner; node != null; node = node.getParent()) {
      if (node instanceof SidebarView lines && sidebars.contains(lines)) {
        inLines.set(Optional.of(lines).filter(one -> one.focusWithinLinesProperty().get()));
        return;
      }
      if (node == window.overlay()
          || node instanceof MenuBar
          || node.getStyleClass().contains("sheet")) {
        return;
      }
    }
    inLines.set(Optional.empty());
  }

  private static Optional<Target> target(SidebarItem.Key key) {
    return switch (key) {
      case SidebarItem.OrgFile(Path path, _) ->
          Optional.of(new Target(path, false, Optional.of(key)));
      case SidebarItem.Note(Path path) -> Optional.of(new Target(path, false, Optional.of(key)));
      case SidebarItem.Pinned(var place) ->
          Optional.of(new Target(place.file(), false, Optional.of(key)));
      case SidebarItem.Recent(var place) ->
          Optional.of(new Target(place.file(), false, Optional.of(key)));
      case SidebarItem.Directory(Path path) ->
          Optional.of(new Target(path, true, Optional.of(key)));
      case SidebarItem.NoteFolder(Path path) ->
          Optional.of(new Target(path, true, Optional.of(key)));
      default -> Optional.empty();
    };
  }

  /** A shortcut that the preferences give to a command is not taken from it. */
  private Map<KeyCombination, Consumer<SidebarItem.Key>> shortcuts(Commands commands) {
    Map<KeyCombination, Consumer<SidebarItem.Key>> shortcuts = new HashMap<>();
    Map.of("F2", CommandId.RENAME_FILE, "Cmd-Backspace", CommandId.TRASH_FILE)
        .forEach((keys, id) ->
            Shortcuts.parse(keys)
                .filter(parsed ->
                    commands.all().stream()
                        .noneMatch(one -> one.shortcut().filter(parsed::equals).isPresent()))
                .ifPresent(parsed ->
                    shortcuts.put(
                        parsed, key -> target(key).ifPresent(_ -> run(id, target(key))))));
    return shortcuts;
  }

  /** Makes the lines of the menu of a line of the sidebar; none if it is no file and no folder. */
  List<MenuItem> menu(SidebarItem.Key key) {
    Optional<Target> about = target(key);
    if (about.isEmpty()) {
      return List.of();
    }
    List<MenuItem> items = new ArrayList<>();
    for (List<CommandId> section :
        List.of(MAKING, CHANGING, List.of(CommandId.REVEAL_FILE, CommandId.SHOW_TRASH))) {
      if (!items.isEmpty()) {
        items.add(new SeparatorMenuItem());
      }
      for (CommandId id : section) {
        MenuItem item = new MenuItem(messages.text(id.messageKey()));
        item.setMnemonicParsing(false);
        item.setDisable(obstacle(id, about).isPresent());
        item.setOnAction(_ -> run(id, about));
        items.add(item);
      }
    }
    return items;
  }

  private SessionState state() {
    return session.stateProperty().get();
  }

  /** Returns why a command is not available, if it is not. */
  private Optional<String> obstacle(CommandId id, Optional<Target> about) {
    return Optional.ofNullable(obstacleOrNull(id, about.orElse(null)));
  }

  private String obstacleOrNull(CommandId id, Target about) {
    SessionState state = state();
    if (!(state.phase() instanceof SessionState.Ready)) {
      return messages.text("palette.reason.no-folder");
    }
    if (!actions.available().get()) {
      return messages.text("palette.reason.sheet");
    }
    if (id == CommandId.SHOW_TRASH) {
      return null;
    }
    if (about == null) {
      return messages.text("files.reason.none");
    }
    if (id == CommandId.REVEAL_FILE) {
      return null;
    }
    if (state.hasInvalidPreferences()) {
      return messages.text("write.blocked.invalid-preferences");
    }
    if (state.preferences().safety().dryRun()) {
      return messages.text("write.blocked.dry-run");
    }
    Optional<String> readOnly =
        state.problems().stream()
            .filter(problem ->
                problem.kind() == SessionProblem.Kind.OTHER_INSTANCE
                    || problem.kind() == SessionProblem.Kind.WRITES_BLOCKED)
            .map(problem ->
                messages.text(
                    "session.problem." + problem.kind().key() + ".text", problem.detail()))
            .findFirst();
    if (readOnly.isPresent()) {
      return readOnly.get();
    }
    if (MAKING.contains(id)) {
      return null;
    }
    if (about.isFolder()) {
      if (state.content().roots().stream().anyMatch(root -> root.startsWith(about.path()))) {
        return messages.text("write.reason.root-folder");
      }
    } else {
      FileSnapshot known = state.content().files().get(about.path());
      if (known == null) {
        return messages.text("write.reason.file-not-found");
      }
      if (!known.readOnlyReasons().isEmpty()) {
        return messages.text("write.reason.read-only")
            + " "
            + ReadOnlyTexts.text(known.readOnlyReasons().getFirst(), messages);
      }
    }
    // The store does not know that text, and it may have a link that is to be changed.
    return unsaved.get() ? messages.text("files.reason.unsaved") : null;
  }

  private void run(CommandId id, Optional<Target> wanted) {
    if (wanted.isEmpty() && id != CommandId.SHOW_TRASH) {
      return;
    }
    Optional<String> obstacle = obstacle(id, wanted);
    if (obstacle.isPresent()) {
      // The keys of the sidebar ask without looking first.
      refuse(wanted.map(Target::path).orElseThrow(), obstacle.get(), id.action());
      return;
    }
    switch (id) {
      case NEW_NOTE_HERE -> notebook.startNoteIn(wanted.orElseThrow().folder());
      case NEW_FOLDER -> newFolder(wanted.orElseThrow().folder());
      case RENAME_FILE -> rename(wanted.orElseThrow());
      case MOVE_FILE -> move(wanted.orElseThrow());
      case TRASH_FILE -> trash(wanted.orElseThrow());
      case REVEAL_FILE -> reveal(wanted.orElseThrow());
      case SHOW_TRASH -> showTrash();
      default -> throw new IllegalArgumentException(id.action());
    }
  }

  // --- Names -----------------------------------------------------------------

  /** What the window calls a file or a folder, that of the workspace included. */
  private String name(Path path) {
    String name = FileNames.of(state().content().roots(), path);
    return name.isEmpty() ? path.getFileName().toString() : name;
  }

  private String names(Collection<Path> files) {
    String named = files.stream().limit(NAMED).map(this::name).collect(Collectors.joining(", "));
    return files.size() <= NAMED
        ? named
        : messages.text("files.names.more", named, messages.whole(files.size() - NAMED));
  }

  /** Returns why no file and no folder can have a name, if so. */
  private Optional<String> problem(String name) {
    return name.isBlank()
        ? Optional.of(messages.text("files.name.empty"))
        : PortableName.problem(name)
            .map(found ->
                messages.text("write.reason.name", Phrases.text(NamePhrase.of(found), messages)));
  }

  /** Where the extension of a file begins, or the end of the name of a folder. */
  private static int stem(String name, boolean isFolder) {
    int dot = name.lastIndexOf('.');
    return isFolder || dot <= 0 ? name.length() : dot;
  }

  // --- New folders -----------------------------------------------------------

  private void newFolder(Path parent) {
    actions.<Boolean>open(
        _ -> {},
        answer ->
            new NameSheet(
                messages,
                messages.text("files.folder.title"),
                name(parent),
                messages.text("files.folder.yes"),
                "",
                0,
                (typed, where) -> newFolder(parent, typed.strip(), where),
                answer));
  }

  private void newFolder(Path parent, String name, Naming where) {
    Optional<String> problem = problem(name);
    if (problem.isPresent()) {
      where.refuse(problem.get());
      return;
    }
    Path folder = parent.resolve(name);
    session.newFolder(
        folder,
        outcome -> {
          if (outcome instanceof FolderOutcome.Present) {
            where.done();
            surroundings.looksAgain();
            tell(messages.text("files.folder.made", name(folder)));
          } else {
            where.refuse(notebook.reason(outcome));
          }
        });
  }

  // --- Another name ----------------------------------------------------------

  private void rename(Target about) {
    String name = about.path().getFileName().toString();
    int stem = stem(name, about.isFolder());
    boolean inPlace =
        inSight()
            .anyMatch(sidebar ->
                lines(about).stream()
                    .anyMatch(key ->
                        sidebar.rename(
                            key, name, stem, (typed, where) -> rename(about, typed, where))));
    if (!inPlace) {
      actions.<Boolean>open(
          _ -> {},
          answer ->
              new NameSheet(
                  messages,
                  messages.text("files.rename.title"),
                  name(about.path()),
                  messages.text("files.rename.yes"),
                  name,
                  stem,
                  (typed, where) -> rename(about, typed, where),
                  answer));
    }
  }

  /** The lines that the user sees, those with the keyboard first; a drawer may be closed. */
  private Stream<SidebarView> inSight() {
    return Stream.concat(inLines.get().stream(), sidebars.stream())
        .distinct()
        .filter(FileActions::isInSight);
  }

  private static boolean isInSight(Node node) {
    if (node.getScene() == null) {
      return false;
    }
    for (Node one = node; one != null; one = one.getParent()) {
      if (!one.isVisible()) {
        return false;
      }
    }
    return true;
  }

  /** The lines that a file may have, that which was chosen first. */
  private static List<SidebarItem.Key> lines(Target about) {
    Path path = about.path();
    List<SidebarItem.Key> others =
        about.isFolder()
            ? List.of(new SidebarItem.NoteFolder(path), new SidebarItem.Directory(path))
            : List.of(new SidebarItem.Note(path), new SidebarItem.OrgFile(path, true));
    return Stream.concat(about.line().stream(), others.stream()).toList();
  }

  private void rename(Target about, String typed, Naming where) {
    String present = about.path().getFileName().toString();
    String extension = present.substring(stem(present, about.isFolder()));
    String stripped = typed.strip();
    boolean has =
        stripped.regionMatches(
            true, stripped.length() - extension.length(), extension, 0, extension.length());
    String stem = has ? stripped.substring(0, stripped.length() - extension.length()) : stripped;
    if (stem.isBlank()) {
      where.refuse(messages.text("files.name.empty"));
      return;
    }
    // The extension is kept as it is: it says that the file is one of the workspace.
    String name = stem + extension;
    Optional<String> problem = problem(name);
    if (problem.isPresent()) {
      where.refuse(problem.get());
    } else if (name.equals(present)) {
      where.done();
    } else {
      change(about, about.path().resolveSibling(name), where);
    }
  }

  // --- Another folder --------------------------------------------------------

  private void move(Target about) {
    SessionState state = state();
    looking.submit(
        () -> {
          Set<Path> folders = new TreeSet<>(FilesOnDisk.folders(state));
          state.content().files().keySet().forEach(path -> folders.add(path.getParent()));
          folders.removeIf(folder ->
              folder.equals(about.path().getParent())
                  || about.isFolder() && folder.startsWith(about.path()));
          return List.copyOf(folders);
        },
        folders -> {
          if (!actions.available().get()) {
            return;
          }
          actions.<Boolean>open(
              _ -> {},
              answer ->
                  new FolderSheet(
                      messages,
                      "files.move",
                      messages.text("files.move.title"),
                      name(about.path()),
                      folders.stream()
                          .map(folder -> new FolderSheet.Folder(folder, name(folder)))
                          .toList(),
                      (folder, where) ->
                          change(about, folder.resolve(about.path().getFileName()), where),
                      answer));
        },
        FileActions::failed);
  }

  /**
   * Returns why what a line stands for cannot go to another folder now, if so. It must be the line
   * of a file or a folder.
   */
  Optional<String> obstacleToMove(SidebarItem.Key line) {
    return obstacle(CommandId.MOVE_FILE, target(line));
  }

  /** Does what Move to Folder… does once the folder is chosen; see {@link #obstacleToMove}. */
  void moveTo(SidebarItem.Key line, Path folder) {
    Target about = target(line).orElseThrow();
    change(
        about,
        folder.resolve(about.path().getFileName()),
        new Naming() {
          @Override
          public void refuse(String reason) {
            FileActions.this.refuse(about.path(), reason, CommandId.MOVE_FILE.action());
          }

          @Override
          public void done() {}
        });
  }

  /** The message of an exception may have a name. */
  private static void failed(Throwable failure) {
    LOG.error("The files could not be looked at: {0}", LogValue.type(failure));
  }

  // --- The change of place ---------------------------------------------------

  /** Looks at what goes with a change of place, tries it, and says what there is to say. */
  private void change(Target about, Path to, Naming where) {
    SessionState state = state();
    PreferencesDocument document =
        session.documentProperty().get().orElse(PreferencesDocument.EMPTY);
    Optional<FileOperation> operation = operation(state.content(), about, to);
    if (operation.isEmpty()) {
      where.refuse(messages.text("write.reason.file-not-found"));
      return;
    }
    links.ask(
        looking,
        state.content(),
        resolver -> plan(operation.get(), about, to, state, document, resolver, session.home()),
        plan -> rehearse(plan, where),
        failure -> {
          failed(failure);
          where.refuse(messages.text("notes.folder.reason.defect"));
        });
  }

  private static Optional<FileOperation> operation(
      WorkspaceContent content, Target about, Path to) {
    if (!about.isFolder()) {
      return Optional.ofNullable(content.files().get(about.path()))
          .flatMap(known -> FileOperation.move(known, to));
    }
    return Optional.of(
        new FileOperation.MoveFolder(
            about.path(), to, FileOperation.seen(content.files(), about.path()), false));
  }

  private static Plan plan(
      FileOperation operation,
      Target about,
      Path to,
      SessionState state,
      PreferencesDocument document,
      LinkResolver resolver,
      Path home) {
    WorkspaceContent content = state.content();
    FileMove move = new FileMove(about.path(), to);
    LinkChanges changes =
        LinkChanges.of(
            resolver,
            FilesOnDisk.otherNames(state),
            move,
            path -> {
              FileSnapshot known = content.files().get(path);
              return known != null && known.readOnlyReasons().isEmpty();
            });
    boolean isRenamed =
        !about.isFolder() && Objects.equals(about.path().getParent(), to.getParent());
    Optional<String> title =
        isRenamed
            ? content
                .outline(about.path())
                .flatMap(LinkChanges::title)
                .filter(text -> !text.isBlank())
                .flatMap(text ->
                    NoteNames.title(
                        text,
                        stemOf(about.path()),
                        stemOf(to),
                        state.preferences().notes().slugSeparator()))
            : Optional.empty();
    return new Plan(
        operation,
        move,
        changes,
        FileMentions.of(document, content.roots(), home, content.files().keySet(), move),
        title);
  }

  private static String stemOf(Path path) {
    String name = path.getFileName().toString();
    return name.substring(0, stem(name, false));
  }

  private OperationRequests requests() {
    return new OperationRequests(state().preferences(), session.clock());
  }

  private void rehearse(Plan plan, Naming where) {
    session
        .writer()
        .rehearseFiles(
            new FileCommand(plan.operation(), plan.links().writes(requests())),
            preview -> {
              Optional<String> refusal = refusal(plan.operation(), preview);
              if (refusal.isPresent()) {
                where.refuse(refusal.get());
                return;
              }
              where.done();
              if (!(preview instanceof FilePreview.NoChange)) {
                review(plan);
              }
            });
  }

  /**
   * Returns what no wish of the user can change. What the policy refuses is asked for all the same:
   * the answer to that has a button to do it anyway.
   */
  private Optional<String> refusal(FileOperation operation, FilePreview preview) {
    return switch (preview) {
      case FilePreview.NoChange _ -> Optional.empty();
      case FilePreview.Refused(Path path, List<Refusal> reasons) ->
          reasons.stream().allMatch(Refusal.ByPolicy.class::isInstance)
              ? Optional.empty()
              : Optional.of(text(operation, path, words(reasons)));
      case FilePreview.Change change ->
          change.writes().stream()
              .flatMap(write ->
                  switch (write.preview()) {
                    case Preview.Refused(List<Refusal> reasons)
                        when !reasons.stream().allMatch(Refusal.ByPolicy.class::isInstance) ->
                        Stream.of(text(operation, write.file(), words(reasons)));
                    case Preview.Change made when !(made.verdict() instanceof GateVerdict.Passed) ->
                        Stream.of(text(operation, write.file(), banners.judgement(made)));
                    default -> Stream.<String>empty();
                  })
              .findFirst();
    };
  }

  private String words(List<Refusal> reasons) {
    return reasons.stream().map(banners::text).distinct().collect(Collectors.joining("\n"));
  }

  /**
   * Names the file that stands in the way, if it is another one. That which has the wanted name
   * needs none: the user has just typed or chosen it. On Windows it is also the wanted path if its
   * letters differ by their case.
   */
  private String text(FileOperation operation, Path path, String reason) {
    Path subject = operation.subject();
    boolean isWanted =
        switch (operation) {
          case FileOperation.MoveFile move -> path.equals(move.to());
          case FileOperation.MoveFolder move -> path.equals(move.to());
          default -> false;
        };
    boolean isKnown = path.startsWith(subject) || state().content().files().containsKey(path);
    return isKnown && !isWanted && !path.equals(subject)
        ? messages.text("write.file-reason", name(path), reason)
        : reason;
  }

  /** Says what goes with the change of place, if there is something. */
  private void review(Plan plan) {
    if (plan.isSilent()) {
      submit(plan, Optional.empty());
      return;
    }
    Path from = plan.move().from();
    Path to = plan.move().to();
    boolean isRenamed = Objects.equals(from.getParent(), to.getParent());
    actions.<Optional<Agreed>>open(
        agreed -> agreed.ifPresent(wish -> submit(plan, wish.title())),
        answer ->
            new FileChangeSheet(
                messages,
                messages.text(isRenamed ? "files.rename.title" : "files.move.title"),
                messages.text("files.change", name(from), name(to)),
                texts(plan),
                plan.title(),
                messages.text(isRenamed ? "files.rename.yes" : "files.move.yes"),
                answer));
  }

  private List<String> texts(Plan plan) {
    List<String> texts = new ArrayList<>();
    SortedMap<Path, LinkChanges.Changed> changed = plan.links().changed();
    int leading = changed.values().stream().mapToInt(LinkChanges.Changed::links).sum();
    int locations = changed.values().stream().mapToInt(LinkChanges.Changed::locations).sum();
    if (leading > 0) {
      long files = changed.values().stream().filter(one -> one.links() > 0).count();
      texts.add(
          messages.text(
              "upkeep.counted",
              messages.count("files.links", leading),
              messages.count("upkeep.files", files)));
    }
    if (locations > 0) {
      texts.add(messages.count("files.locations", locations));
    }
    for (LinkChanges.Reason reason : LinkChanges.Reason.values()) {
      List<Path> files =
          plan.links().left().entrySet().stream()
              .filter(one -> one.getValue().containsKey(reason))
              .map(Map.Entry::getKey)
              .toList();
      if (!files.isEmpty()) {
        texts.add(
            messages.text(
                "files.left."
                    + switch (reason) {
                      case READ_ONLY -> "read-only";
                      case ABBREVIATED -> "abbreviated";
                      case INCLUDED -> "included";
                      case NOT_WRITABLE -> "not-writable";
                      case IN_CODE -> "in-code";
                    },
                names(files)));
      }
    }
    texts.addAll(mentions(plan.keys()));
    return texts;
  }

  private List<String> mentions(List<String> keys) {
    return keys.isEmpty()
        ? List.of()
        : List.of(messages.text("files.preferences", String.join(", ", keys)));
  }

  private void submit(Plan plan, Optional<String> title) {
    remember(plan.move());
    OperationRequests requests = requests();
    submit(
        new FileCommand(
            plan.operation(),
            title
                .map(text -> plan.links().writes(requests, text))
                .orElseGet(() -> plan.links().writes(requests))),
        () -> {
          if (plan.operation() instanceof FileOperation.MoveFolder folder
              && folder.seen().isEmpty()) {
            emptyFolders = true;
            surroundings.moved(plan.move());
            surroundings.looksAgain();
          }
        });
  }

  // --- What becomes of a command ---------------------------------------------

  private void submit(FileCommand command, Runnable done) {
    session.writer().submitFiles(command, outcome -> told(command, outcome, done));
  }

  private void told(FileCommand command, FilesOutcome outcome, Runnable done) {
    String operation = command.operation().name();
    Path subject = command.operation().subject();
    switch (outcome) {
      case FilesOutcome.Blocked(Outcome.Obstacle obstacle) ->
          refuse(subject, banners.text(obstacle), operation);
      case FilesOutcome.Rehearsed _ ->
          refuse(subject, messages.text("write.blocked.dry-run"), operation);
      case FilesOutcome.Finished(FileResult.NoChange _) -> {}
      case FilesOutcome.Finished(FileResult.Done result) -> {
        if (!result.warnings().isEmpty()) {
          actions.tell(Writer.asWrite(operation, subject, result));
        }
        done.run();
      }
      case FilesOutcome.Finished(FileResult.NothingDone(Path path, WriteResult why)) ->
          window
              .banners()
              .show(
                  banner(
                      Banner.Tone.REFUSAL,
                      "write.refused.title",
                      subject,
                      text(
                          command.operation(),
                          path,
                          banners.reason(Writer.asWrite(operation, path, nothing(path, why)))),
                      operation,
                      isOfPolicy(why)
                          ? List.of(
                              new Banner.Action(
                                  messages.text("write.anyway"),
                                  () -> submit(command.overridingPolicy(), done)))
                          : List.of()));
      case FilesOutcome.Finished(FileResult.HalfDone half) ->
          window
              .banners()
              .show(
                  banner(
                      Banner.Tone.UNCONFIRMED,
                      "files.half.title",
                      subject,
                      text(
                              command.operation(),
                              half.file(),
                              banners.reason(
                                  Writer.asWrite(
                                      operation, half.file(), nothing(half.file(), half.why()))))
                          + "\n"
                          + messages.text("files.half.text"),
                      operation,
                      List.of()));
      case FilesOutcome.Finished(FileResult.NotConfirmed open) -> {
        actions.tell(Writer.asWrite(operation, subject, open));
        done.run();
      }
    }
  }

  private static FileResult nothing(Path path, WriteResult why) {
    return new FileResult.NothingDone(path, why);
  }

  private static boolean isOfPolicy(WriteResult why) {
    return why instanceof WriteResult.Refused(List<Refusal> reasons)
        && !reasons.isEmpty()
        && reasons.stream().allMatch(Refusal.ByPolicy.class::isInstance);
  }

  /** Says why nothing is done with a file or a folder. */
  void refuse(Path path, String reason, String operation) {
    window
        .banners()
        .show(
            banner(Banner.Tone.REFUSAL, "write.refused.title", path, reason, operation, List.of()));
  }

  private Banner banner(
      Banner.Tone tone,
      String title,
      Path path,
      String text,
      String operation,
      List<Banner.Action> buttons) {
    return new Banner(
        tone,
        Banner.Subject.ofReason(path, text, Concern.ofFile(operation)),
        messages.text(title, name(path)),
        text,
        buttons);
  }

  private void tell(String text) {
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.INFORMATION,
                new Banner.Subject(Banner.Subject.Kind.NOTE, Optional.empty(), text),
                text,
                "",
                List.of()));
  }

  // --- Paths that change -----------------------------------------------------

  private void remember(FileMove move) {
    moves.remove(move);
    moves.add(move);
    if (moves.size() > REMEMBERED) {
      moves.removeFirst();
    }
  }

  /**
   * Returns the change of place that leads from a state of the files to the next one, if this
   * window has asked for it, for its undoing, or for its being made again.
   */
  Optional<FileMove> followed(WorkspaceContent before, WorkspaceContent after) {
    Set<Path> gone = new LinkedHashSet<>(before.files().keySet());
    gone.removeAll(after.files().keySet());
    if (gone.isEmpty()) {
      return Optional.empty();
    }
    return moves.reversed().stream()
        .flatMap(move -> Stream.of(move, new FileMove(move.to(), move.from())))
        .filter(move ->
            gone.stream()
                .filter(move::moves)
                .map(move::follow)
                .anyMatch(
                    path -> after.files().containsKey(path) && !before.files().containsKey(path)))
        .findFirst();
  }

  /**
   * Returns the path that a file has now: the sidebar may show for a moment that which it had
   * before this window gave it another one.
   */
  Path now(Path path) {
    Set<Path> files = state().content().files().keySet();
    return files.contains(path)
        ? path
        : moves.reversed().stream()
            .flatMap(move -> Stream.of(move, new FileMove(move.to(), move.from())))
            .filter(move -> move.moves(path))
            .map(move -> move.follow(path))
            .filter(files::contains)
            .findFirst()
            .orElse(path);
  }

  // --- The trash -------------------------------------------------------------

  private void trash(Target about) {
    Path path = about.path();
    SortedMap<Path, FileSnapshot> files = state().content().files();
    if (about.isFolder()) {
      trashFolder(new FileOperation.TrashFolder(path, FileOperation.seen(files, path), false));
      return;
    }
    FileOperation.trash(files.get(path))
        .ifPresentOrElse(
            operation -> trash(operation, Optional.empty()),
            () ->
                refuse(
                    path,
                    messages.text("write.reason.file-not-found"),
                    CommandId.TRASH_FILE.action()));
  }

  /** Only the store knows what else is in the folder, and whether all of it may go. */
  private void trashFolder(FileOperation operation) {
    session
        .writer()
        .rehearseFiles(
            // What the policy refuses is told with the button to do it anyway.
            FileCommand.of(operation).overridingPolicy(),
            preview -> {
              Path path = operation.subject();
              if (preview instanceof FilePreview.Change change) {
                trash(
                    operation,
                    Optional.of(
                        new TrashedFile.Contents(change.files().size(), change.others().size())));
              } else {
                refuse(
                    path, refusal(operation, preview).orElseThrow(), CommandId.TRASH_FILE.action());
              }
            });
  }

  private void trash(FileOperation operation, Optional<TrashedFile.Contents> contents) {
    Path path = operation.subject();
    SessionState state = state();
    PreferencesDocument document =
        session.documentProperty().get().orElse(PreferencesDocument.EMPTY);
    links.ask(
        looking,
        state.content(),
        resolver ->
            new Loss(
                contents,
                LinkChanges.leadingTo(resolver, FilesOnDisk.otherNames(state), path),
                FileMentions.of(document, state.content().roots(), session.home(), path)),
        loss -> askTrash(path, operation, loss),
        FileActions::failed);
  }

  private void askTrash(Path path, FileOperation operation, Loss loss) {
    if (!actions.available().get()) {
      return;
    }
    List<String> texts = new ArrayList<>();
    loss.contents()
        .ifPresent(contents ->
            texts.add(
                messages.text(
                    "files.trash.folder.holds",
                    messages.count("files.trash.org", contents.files()),
                    messages.count("files.trash.others", contents.others()))));
    if (!loss.links().isEmpty()) {
      texts.add(
          messages.text(
              "upkeep.counted",
              messages.count(
                  "files.trash.links",
                  loss.links().values().stream().mapToInt(Integer::intValue).sum()),
              messages.count("upkeep.files", loss.links().size())));
    }
    texts.addAll(mentions(loss.keys()));
    texts.add(
        messages.text(
            loss.contents().isPresent() ? "files.trash.folder.text" : "files.trash.text"));
    actions.<Boolean>open(
        yes -> {
          if (yes) {
            submit(
                FileCommand.of(operation),
                () -> {
                  surroundings.trashed(path);
                  if (operation instanceof FileOperation.TrashFolder folder
                      && folder.seen().isEmpty()) {
                    emptyFolders = true;
                    surroundings.looksAgain();
                  }
                });
          }
        },
        answer ->
            new ConfirmSheet(
                messages.text("files.trash.title", path.getFileName()),
                name(path),
                String.join("\n", texts),
                messages.text("files.trash.yes"),
                messages.text("note.cancel"),
                answer));
  }

  private void showTrash() {
    actions.<Boolean>open(
        _ -> {},
        answer ->
            new TrashSheet(
                messages,
                banners,
                this::name,
                new TrashSheet.Source() {
                  @Override
                  public void list(Consumer<TrashList> found, Consumer<Outcome.Obstacle> blocked) {
                    session.writer().trash(found, blocked);
                  }

                  @Override
                  public void restore(TrashedFile trashed, Consumer<String> done) {
                    FileActions.this.restore(trashed, done);
                  }
                },
                () -> answer.accept(true)));
  }

  private void restore(TrashedFile trashed, Consumer<String> done) {
    FileOperation operation = new FileOperation.RestoreFile(trashed);
    session
        .writer()
        .submitFiles(
            FileCommand.of(operation),
            outcome -> {
              if (trashed.isFolder()) {
                emptyFolders = true;
                surroundings.looksAgain();
              }
              done.accept(
                  switch (outcome) {
                    case FilesOutcome.Blocked(Outcome.Obstacle obstacle) -> banners.text(obstacle);
                    case FilesOutcome.Rehearsed _ -> messages.text("write.blocked.dry-run");
                    case FilesOutcome.Finished(FileResult result) ->
                        banners.reason(Writer.asWrite(operation.name(), trashed.file(), result));
                  });
            });
  }

  private void reveal(Target about) {
    FileRevealer asked = revealer;
    looking.submit(
        () -> asked.reveal(about.path(), about.isFolder()),
        answer -> {
          if (answer != FileRevealer.Answer.SHOWN) {
            window
                .banners()
                .show(
                    banner(
                        Banner.Tone.REFUSAL,
                        "files.reveal.title",
                        about.path(),
                        messages.text(
                            answer == FileRevealer.Answer.GONE
                                ? "files.reveal.gone"
                                : "files.reveal.text"),
                        CommandId.REVEAL_FILE.action(),
                        List.of()));
          }
        },
        FileActions::failed);
  }
}
