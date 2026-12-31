package orgami.app.shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Supplier;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.MenuItem;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.history.Against;
import orgami.app.history.EntryHistoryPane;
import orgami.app.history.EntryLine;
import orgami.app.history.PastView;
import orgami.app.history.Sight;
import orgami.app.history.VersionSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.FileNames;
import orgami.app.model.TitleRuns;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.HistoryAccess;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.views.InspectorPane;
import orgami.app.work.Background;
import orgami.app.write.SelectedEntry;
import orgami.engine.git.GitException;
import orgami.engine.git.Repository;
import orgami.engine.git.TextContent;
import orgami.engine.history.EntryPairs;
import orgami.engine.history.VersionId;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Show History of the Entry: which entry it is about, its place in the inspector, and what a line
 * of it opens. It writes nothing.
 */
final class EntryHistoryActions {
  private static final Log LOG = Log.of(EntryHistoryActions.class);

  /**
   * The entry that the pane is about.
   *
   * @param today its file as it was given to the pane, which may not have been saved
   * @param entry its place in it
   * @param saved the text that the file had then
   */
  private record Followed(OrgFile today, int entry, Optional<SourceText> saved) {
    EntryInfo info() {
      return FileOutline.of(today).entries().get(entry);
    }

    Path path() {
      return today.path();
    }

    @Override
    public String toString() {
      return "Followed[" + entry + "]";
    }
  }

  private final MainWindow window;
  private final Session session;
  private final Messages messages;
  private final InspectorPane inspector;
  private final NoteActions notes;
  private final LinkActions links;
  private final Supplier<SessionState> state;
  private final ObservableValue<List<EntryInfo>> selected;
  private final ObservableBooleanValue editing;
  private final Background background;
  private final Background.Slot reading;
  private final EntryHistoryPane pane;

  private final Runnable focusContent;

  /** Held here, as nothing else does. */
  private final BooleanBinding inspectorVisible;

  private boolean shown;
  private Optional<Followed> followed = Optional.empty();

  /**
   * @param ready while a folder is open
   * @param selected the entries that commands are for
   * @param editing whether commands are for the text of the editor, or for the version in its place
   * @param focusContent gives the keyboard to the page in sight
   */
  EntryHistoryActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      NoteActions notes,
      LinkActions links,
      Supplier<SessionState> state,
      ObservableValue<Boolean> ready,
      ObservableValue<List<EntryInfo>> selected,
      ObservableBooleanValue editing,
      Runnable focusContent) {
    this.focusContent = focusContent;
    this.window = window;
    this.session = session;
    this.messages = messages;
    this.inspector = actions.inspector();
    this.notes = notes;
    this.links = links;
    this.state = state;
    this.selected = selected;
    this.editing = editing;
    this.background = background;
    this.reading = background.slot();
    this.pane =
        new EntryHistoryPane(
            background,
            messages,
            session.clock(),
            new EntryHistoryPane.Host() {
              @Override
              public SessionState state() {
                return state.get();
              }

              @Override
              public Optional<HistoryAccess> access() {
                return session.history();
              }

              @Override
              public void open(EntryLine line) {
                EntryHistoryActions.this.open(line);
              }
            },
            this::leave);
    BooleanBinding available =
        Bindings.createBooleanBinding(
            () -> ready.getValue() && (editing.get() || selected.getValue().size() == 1),
            ready,
            editing,
            selected);
    window
        .commands()
        .on(
            CommandId.SHOW_ENTRY_HISTORY,
            this::show,
            available,
            messages.text("palette.reason.no-entry"));
    window
        .commands()
        .refuseWhile(
            CommandId.SHOW_ENTRY_HISTORY,
            window.sheets().openProperty(),
            messages.text("palette.reason.sheet"));
    inspector.setOnShowHistory(command()::run, command().disabled());
    notes.editor().control().setLastMenuItems(this::menuItems);
    notes.past().reader().control().setLastMenuItems(this::menuItems);
    selected.addListener((_, _, entries) -> selectionChanged(entries));
    inspectorVisible = window.inspectorVisible();
    inspectorVisible.addListener((_, _, visible) -> {
      if (!visible) {
        inspector.uncover();
      }
    });
    window
        .stage()
        .showingProperty()
        .addListener((_, _, showing) -> {
          if (!showing) {
            inspector.uncover();
          }
        });
    window
        .stage()
        .focusedProperty()
        .addListener((_, _, focused) -> {
          if (focused) {
            // Another program may have made a commit, which changes no file.
            again();
          }
        });
    session
        .syncProperty()
        .addListener((_, before, after) -> {
          if (before.running().isPresent() && after.running().isEmpty()) {
            again();
          }
        });
  }

  private Command command() {
    return window.commands().get(CommandId.SHOW_ENTRY_HISTORY);
  }

  /** The pane, for the tests. */
  EntryHistoryPane pane() {
    return pane;
  }

  boolean isShown() {
    return shown;
  }

  /** For the menu of a text, if the click is in an entry. */
  private List<MenuItem> menuItems() {
    if (atCaret().isEmpty()) {
      return List.of();
    }
    MenuItem item = new MenuItem(command().title());
    item.setDisable(command().disabled().get());
    item.setOnAction(_ -> command().run());
    return List.of(item);
  }

  // --- Which entry -------------------------------------------------------------

  private void show() {
    Optional<Followed> entry =
        editing.get()
            ? atCaret()
            : selected.getValue().stream()
                .findFirst()
                .map(EntryHistoryActions::of)
                .map(one -> now(one).orElse(one));
    if (!inspector.isInSight()) {
      window.commands().get(CommandId.TOGGLE_INSPECTOR).run();
    }
    followed = entry;
    if (!shown) {
      shown = true;
      inspector.cover(pane, this::uncovered);
    }
    // What is not in sight yet cannot have the keyboard.
    window.stage().getScene().getRoot().layout();
    entry.ifPresentOrElse(one -> pane.show(one.today(), one.entry(), name(one)), pane::showNoEntry);
    pane.requestFocus();
  }

  private static Followed of(EntryInfo entry) {
    return new Followed(
        entry.file(),
        new SelectedEntry(entry).index(),
        Optional.of(entry.file().document().source()));
  }

  /** The entry that the cursor is in, in the text as it is typed; that of now for a version. */
  private Optional<Followed> atCaret() {
    OrgEditor editor = notes.past().inSight();
    Passage open = editor.passage().orElse(null);
    if (open == null) {
      return Optional.empty();
    }
    String text = editor.text();
    OrgFile file = open.with(text, state.get().preferences());
    int at = open.startWith(text) + editor.caretInFile() - open.offsetInFile(0);
    List<EntryInfo> entries = FileOutline.of(file).entries();
    int entry = -1;
    while (entry + 1 < entries.size() && entries.get(entry + 1).entry().span().start() <= at) {
      entry++;
    }
    if (entry < 0) {
      return Optional.empty();
    }
    Optional<FileOutline> saved = state.get().content().outline(open.path());
    if (notes.past().pastProperty().get()) {
      Sight.Entry sight = PastView.sightOf(entries.get(entry));
      return saved.flatMap(outline -> PastView.find(outline, sight)).map(EntryHistoryActions::of);
    }
    return Optional.of(
        new Followed(file, entry, saved.map(outline -> outline.file().document().source())));
  }

  private static String name(Followed one) {
    return TitleRuns.plain(TitleRuns.of(one.info()));
  }

  /** The entry as the files have it now. */
  private Optional<Followed> now(Followed entry) {
    Optional<FileOutline> outline = state.get().content().outline(entry.path());
    if (outline.isEmpty()) {
      return Optional.empty();
    }
    OrgFile file = outline.get().file();
    if (file.document().source().equals(entry.today().document().source())) {
      return Optional.of(new Followed(file, entry.entry(), Optional.of(file.document().source())));
    }
    OptionalInt there =
        EntryPairs.between(entry.today().document(), file.document()).laterOf(entry.entry());
    return there.isPresent()
        ? Optional.of(new Followed(file, there.getAsInt(), Optional.of(file.document().source())))
        : Optional.empty();
  }

  /** Another entry is selected: what was told is not about it. None at all changes nothing. */
  private void selectionChanged(List<EntryInfo> entries) {
    if (!shown || entries.isEmpty()) {
      return;
    }
    boolean same =
        entries.size() == 1
            && followed
                .filter(one -> {
                  EntryInfo entry = entries.getFirst();
                  return one.path().equals(entry.file().path()) && isSame(one, entry);
                })
                .isPresent();
    if (!same) {
      inspector.uncover();
    }
  }

  private static boolean isSame(Followed one, EntryInfo entry) {
    int index = new SelectedEntry(entry).index();
    if (one.today() == entry.file()) {
      return one.entry() == index;
    }
    return EntryPairs.between(one.today().document(), entry.file().document())
        .laterOf(one.entry())
        .equals(OptionalInt.of(index));
  }

  /** Follows the files: what is told is read again once the file has another text. */
  void follow() {
    if (!shown || followed.isEmpty() || !(state.get().phase() instanceof Ready)) {
      return;
    }
    Followed before = followed.get();
    Optional<SourceText> saved =
        state
            .get()
            .content()
            .outline(before.path())
            .map(outline -> outline.file().document().source());
    if (!saved.equals(before.saved())) {
      now(before)
          .ifPresentOrElse(
              after -> {
                followed = Optional.of(after);
                again();
              },
              inspector::uncover);
    }
  }

  private void again() {
    if (shown) {
      followed.ifPresent(one -> pane.again(one.today(), one.entry(), name(one)));
    }
  }

  private void leave() {
    inspector.uncover();
    focusContent.run();
  }

  private void uncovered() {
    shown = false;
    followed = Optional.empty();
    pane.close();
  }

  // --- What a line opens --------------------------------------------------------

  /** Opens the note in its past; one that is not there any more has its text in a sheet. */
  private void open(EntryLine line) {
    if (state.get().content().outline(line.note()).isPresent()) {
      notes.past().open(line.note(), line.version().id(), line.sight(), new Against.Before());
    } else if (line.version().id() instanceof VersionId.Commit commit) {
      openAlone(line, commit);
    }
  }

  private void openAlone(EntryLine line, VersionId.Commit commit) {
    Optional<HistoryAccess> access = session.history();
    if (access.isEmpty()) {
      return;
    }
    SessionState now = state.get();
    String day =
        new DateWords(messages, now.today())
            .full(line.version().instant().atZone(session.clock().getZone()).toLocalDate());
    VersionSheet[] sheet = new VersionSheet[1];
    Runnable close =
        () -> {
          reading.cancel();
          window.sheets().close(sheet[0]);
        };
    sheet[0] =
        new VersionSheet(
            FileNames.of(now.content().roots(), line.note()),
            messages.text("history.entry.sheet", day),
            messages,
            DayChangeActions.linksFrom(links, close),
            close);
    sheet[0].reader().setImages(background, session.home());
    window.sheets().open(sheet[0]);
    // The repository is that of the note that has the entry now.
    Path beside = followed.map(Followed::path).orElse(line.note());
    reading.submit(
        () -> read(line, commit, beside, access.get(), now),
        outline -> show(outline, line, now, sheet[0]),
        failure -> {
          // The message of an exception may hold a path or a text of a file.
          LOG.warning("A version could not be read: {0}", LogValue.type(failure));
          sheet[0].showNothing(messages.text("changed-day.sheet.unreadable"));
        });
  }

  private static Optional<FileOutline> read(
      EntryLine line, VersionId.Commit commit, Path beside, HistoryAccess access, SessionState now)
      throws GitException {
    if (!(Repository.find(access.git(), access.vault().realPath(beside).getParent())
        instanceof Repository.Search.Found(Repository repository))) {
      throw new GitException(GitException.Kind.UNREADABLE_ANSWER);
    }
    try (repository) {
      return repository.text(commit.id(), commit.path()) instanceof TextContent.Found(var text)
          ? Optional.of(
              FileOutline.of(new SettingsReader(now.preferences()).read(line.note(), text)))
          : Optional.empty();
    }
  }

  private void show(
      Optional<FileOutline> outline, EntryLine line, SessionState now, VersionSheet sheet) {
    if (outline.isEmpty()) {
      sheet.showNothing(messages.text("history.absent"));
      return;
    }
    Optional<Span> sight =
        PastView.find(outline.get(), line.sight())
            .map(entry -> entry.entry().span().start())
            .map(start -> new Span(start, start));
    sheet.show(Passage.wholeFile(outline.get()), now, sight);
  }
}
