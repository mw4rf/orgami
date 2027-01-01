package orgami.app.history;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ObservableBooleanValue;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.note.OrgEditor;
import orgami.app.note.Passage;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.git.TextContent;
import orgami.engine.history.Version;
import orgami.engine.history.VersionId;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.HistoryPreferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * The past of the note that an editor has open: the bar of time above its text, and the text of an
 * earlier version in the place of today's. A window has one for each note editor; {@link #node}
 * stands wherever that editor stood. Used on the JavaFX Application Thread.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>The text of a version is never in the editor of today, so nothing that saves can meet it:
 *       it is in {@link #reader}, which can change no text. Today's editor keeps its text, saved or
 *       not, its caret and its place, and is only out of sight.
 *   <li>The text of a version is in memory only.
 *   <li>{@link #shownProperty} changes together with the text in sight: while a version is still
 *       being read, the one before is shown, and said to be.
 *   <li>No list is read and no git runs for it once the bar is closed.
 * </ul>
 */
public final class PastView {
  /** What the window does for it. */
  public interface Host {
    /**
     * Opens a note in the editor, as any command that opens a note does: what is typed in another
     * one is saved first, or the user says what becomes of it.
     *
     * @param then runs once the editor has the note; never if it does not get it
     */
    void edit(Path note, Runnable then);

    /** The state of the session as the editor follows it. */
    SessionState state();
  }

  /** Where the reader of a text is, so that another version is shown from there. */
  private sealed interface Spot {
    /**
     * In an entry.
     *
     * @param after how far from its start
     */
    record InEntry(Sight.Entry entry, int after) implements Spot {}

    /** Where the user has asked to be. */
    record Wanted(Sight sight) implements Spot {}
  }

  /**
   * What {@link #open} asked for, until the list has the version.
   *
   * @param unlisted the version itself, to be shown also if the list has it not
   */
  private record Request(
      VersionId version, Sight sight, Against against, Optional<Version> unlisted) {}

  /**
   * A version that was read.
   *
   * @param passage its text; empty if it is none
   * @param span what to go to
   */
  private record Read(TextContent content, Optional<Passage> passage, Optional<Span> span) {}

  private record Compared(Comparison comparison, String said) {}

  private final OrgEditor today;
  private final OrgEditor reader;
  private final Messages messages;
  private final Clock clock;
  private final Host host;
  private final VersionLoader loader;
  private final Background.Slot texts;
  private final Background.Slot changes;
  private final Background.Slot others;
  private final TimeBar bar;
  private final VBox frame;

  /** The title of the page of a version, where the editor looks like a page. */
  private final Label title = new Label();

  private final VBox head = new VBox(title);

  private final ReadOnlyObjectWrapper<Optional<Path>> note =
      new ReadOnlyObjectWrapper<>(this, "note", Optional.empty());
  private final ReadOnlyObjectWrapper<Optional<Version>> shown =
      new ReadOnlyObjectWrapper<>(this, "shown", Optional.empty());
  private final ReadOnlyBooleanWrapper past = new ReadOnlyBooleanWrapper(this, "past");
  private final ReadOnlyObjectWrapper<Against> against =
      new ReadOnlyObjectWrapper<>(this, "against", new Against.Before());
  private final ReadOnlyObjectWrapper<Optional<Comparison>> comparison =
      new ReadOnlyObjectWrapper<>(this, "comparison", Optional.empty());
  private final ReadOnlyBooleanWrapper loading = new ReadOnlyBooleanWrapper(this, "loading");
  private final ReadOnlyObjectWrapper<Optional<SourceText>> text =
      new ReadOnlyObjectWrapper<>(this, "text", Optional.empty());

  /** The version whose mark is chosen: that shown, or the one that is being read. */
  private Optional<Version> wanted = Optional.empty();

  private Optional<Request> request = Optional.empty();

  /** The note in the files when its versions were looked for; null before. */
  private FileOutline known;

  private HistoryPreferences preferences = HistoryPreferences.DEFAULTS;

  /** Whether the list may be an old one: it is read again once the note is as it is now. */
  private boolean stale;

  /** In the place of a text that a version has not. */
  private Node instead;

  /**
   * @param today the editor of the notes, whose place {@link #node} takes
   * @param finder is asked in the background
   */
  public PastView(
      OrgEditor today,
      VersionSource.Finder finder,
      Background background,
      Messages messages,
      Clock clock,
      Host host) {
    this.today = today;
    this.messages = messages;
    this.clock = clock;
    this.host = host;
    this.reader = OrgEditor.reader(messages);
    this.loader = new VersionLoader(finder, background, this::listChanged);
    this.texts = background.slot();
    this.changes = background.slot();
    this.others = background.slot();
    this.bar =
        new TimeBar(
            messages,
            new TimeBar.Owner() {
              @Override
              public void go(int index) {
                choose(index);
              }

              @Override
              public void tryAgain() {
                PastView.this.tryAgain();
              }

              @Override
              public void close() {
                PastView.this.close();
              }
            });
    title.getStyleClass().add("past-title");
    title.setWrapText(true);
    head.getStyleClass().add("past-head");
    reader.setOnClose(this::backToNow);
    reader.setOnSave(this::sayReadOnly);
    past.bind(Bindings.createBooleanBinding(() -> shown.get().isPresent(), shown));
    against.addListener((_, _, _) -> showChanges());
    bar.addEventHandler(KeyEvent.KEY_PRESSED, this::leaveOnEscape);
    VBox.setVgrow(today.node(), Priority.ALWAYS);
    VBox.setVgrow(reader.node(), Priority.ALWAYS);
    frame = new VBox();
    frame.getStyleClass().add("note-frame");
    frame.getChildren().add(today.node());
  }

  // --- For the window ----------------------------------------------------------

  /** The bar, if it is shown, above the text of today or that of a version. */
  public Node node() {
    return frame;
  }

  /** The editor of the versions, which changes no text. */
  public OrgEditor reader() {
    return reader;
  }

  /** The editor whose text is in sight. */
  public OrgEditor inSight() {
    return past.get() ? reader : today;
  }

  /** Whether the bar is there. */
  public boolean isShowing() {
    return note.get().isPresent();
  }

  /** Gives the keyboard to the bar. */
  public void focusBar() {
    bar.focus();
  }

  /**
   * Has the editor of the versions look as the one of today does, which may have got another place.
   */
  public void followPlace() {
    if (today.isOnPage()) {
      reader.setPage(head);
    } else {
      reader.setSource();
    }
  }

  /**
   * Follows the files. The list is read again after a change of the note, but never under the
   * version that is shown.
   *
   * @param path of the note that the editor of today has; empty if it has none
   */
  public void follow(Optional<Path> path) {
    if (note.get().isEmpty()) {
      return;
    }
    if (path.isEmpty()) {
      forget();
      return;
    }
    SessionState state = host.state();
    if (past.get()) {
      reader.follow(state);
    }
    if (!path.equals(note.get())) {
      note.set(path);
      known = null;
      backToNow();
      load();
      return;
    }
    FileOutline now = state.content().outline(path.get()).orElse(null);
    HistoryPreferences asked = state.preferences().history();
    if (now != known || !asked.equals(preferences)) {
      boolean same =
          now != null
              && known != null
              && now.file().document().source().equals(known.file().document().source());
      boolean sameList = asked.equals(preferences);
      known = now;
      preferences = asked;
      if (!same || !sameList) {
        refresh();
      }
    }
  }

  /** Has the list read again, as there may be other versions; once the note is as it is now. */
  public void refresh() {
    if (note.get().isEmpty()) {
      return;
    }
    if (wanted.isPresent()) {
      stale = true;
      if (!(against.get() instanceof Against.Before)) {
        // It may be compared with the text that has changed.
        showChanges();
      }
      return;
    }
    stale = false;
    loader.again(preferences);
    tellLoading();
    showChanges();
  }

  /** Closes the bar without giving the keyboard to anything: the editor is about to be left. */
  public void forget() {
    texts.cancel();
    changes.cancel();
    others.cancel();
    loader.close();
    request = Optional.empty();
    stale = false;
    known = null;
    showToday();
    note.set(Optional.empty());
    against.set(new Against.Before());
    frame.getChildren().remove(bar);
    bar.showNothing("");
    say();
    tellLoading();
  }

  // --- What is asked for -------------------------------------------------------

  /**
   * Shows the bar over a note, which is shown as it is now, and gives it the keyboard. The note is
   * opened if the editor has another one.
   */
  public void show(Path file) {
    ready(
        file,
        () -> {
          backToNow();
          bar.focus();
        });
  }

  /**
   * Opens a note as any command does, shows the bar and goes to a version, as soon as the list has
   * it. The bar says so if there is no such version, and the note stays as it is now.
   *
   * @param version one that {@link orgami.engine.history} gave for this note; {@link VersionId.Now}
   *     for the note as it is, with what is typed in it
   * @param sight what is brought into view in the text of the version
   * @param compared what the version is compared with; {@link Against.Given} holds only as long as
   *     this version is shown
   */
  public void open(Path file, VersionId version, Sight sight, Against compared) {
    open(file, version, sight, compared, Optional.empty());
  }

  /**
   * As {@link #open(Path, VersionId, Sight, Against)}, for a version with a name that the bar may
   * leave out because its commit did not touch the note. The note is shown as it was then, under
   * the words of that version; the mark that is chosen is that of the version of the bar that it
   * still was.
   */
  public void open(Path file, Version version) {
    open(file, version.id(), new Sight.Nothing(), new Against.Before(), Optional.of(version));
  }

  private void open(
      Path file, VersionId version, Sight sight, Against compared, Optional<Version> unlisted) {
    Objects.requireNonNull(sight);
    Objects.requireNonNull(compared);
    ready(
        file,
        () -> {
          bar.focus();
          bar.showTrouble("", false);
          if (version instanceof VersionId.Now) {
            backToNow();
            against.set(compared);
            goTo(sight);
            return;
          }
          request = Optional.of(new Request(version, sight, compared, unlisted));
          answer();
        });
  }

  /** Brings something into view in the text of today, which may not be saved. */
  private void goTo(Sight sight) {
    Passage open = today.passage().orElse(null);
    if (open == null || sight instanceof Sight.Nothing) {
      return;
    }
    String typed = today.text();
    FileOutline now = FileOutline.of(open.with(typed, host.state().preferences()));
    int start = open.startWith(typed);
    find(now, new Spot.Wanted(sight))
        .filter(span -> span.start() >= start && span.end() <= start + typed.length())
        .ifPresent(span -> today.select(new Span(span.start() - start, span.end() - start)));
  }

  /** Has the bar over a note, then does something. */
  private void ready(Path file, Runnable then) {
    if (today.passage().filter(open -> open.path().equals(file)).isEmpty()) {
      host.edit(file, () -> ready(file, then));
      return;
    }
    if (note.get().isEmpty()) {
      note.set(Optional.of(file));
      SessionState state = host.state();
      known = state.content().outline(file).orElse(null);
      preferences = state.preferences().history();
      against.set(standard());
      frame.getChildren().addFirst(bar);
      load();
    }
    then.run();
  }

  /** Shows the note as it is now, with what is typed in it, where it was left. */
  public void backToNow() {
    request = Optional.empty();
    if (note.get().isEmpty() || wanted.isEmpty() && shown.get().isEmpty()) {
      return;
    }
    texts.cancel();
    boolean hadFocus = isIn(reader.node()) || instead != null && isIn(instead);
    showToday();
    if (hadFocus) {
      today.requestFocus();
    }
    bar.select(VersionStrip.NOW);
    bar.showTrouble("", false);
    against.set(standard());
    say();
    if (stale) {
      refresh();
    }
  }

  /** Closes the bar; the note is then as it is now, and has the keyboard if the bar had it. */
  public void close() {
    if (note.get().isEmpty()) {
      return;
    }
    boolean hadFocus = isIn(frame);
    forget();
    if (hadFocus) {
      today.requestFocus();
    }
  }

  private boolean isIn(Node parent) {
    for (Node at = frame.getScene() == null ? null : frame.getScene().getFocusOwner();
        at != null;
        at = at.getParent()) {
      if (at == parent) {
        return true;
      }
    }
    return false;
  }

  private void leaveOnEscape(KeyEvent event) {
    if (event.getCode() != KeyCode.ESCAPE) {
      return;
    }
    event.consume();
    if (wanted.isPresent()) {
      backToNow();
    } else {
      close();
    }
  }

  private void sayReadOnly() {
    readOnlyReason().ifPresent(reader::tell);
  }

  private Against standard() {
    return switch (preferences.compare()) {
      case PREVIOUS -> new Against.Before();
      case NOW -> new Against.Now();
    };
  }

  // --- What is shown, for others -----------------------------------------------

  /** The note under the bar; empty while there is no bar. */
  public ReadOnlyObjectProperty<Optional<Path>> noteProperty() {
    return note.getReadOnlyProperty();
  }

  /** The version whose text is in sight; empty for the note as it is now. */
  public ReadOnlyObjectProperty<Optional<Version>> shownProperty() {
    return shown.getReadOnlyProperty();
  }

  /** Whether a version of the past is shown, so that nothing can be changed. */
  public ReadOnlyBooleanProperty pastProperty() {
    return past.getReadOnlyProperty();
  }

  /** Why nothing can be changed, in words; empty for the note as it is now. */
  public Optional<String> readOnlyReason() {
    return shown.get().map(version -> words().readOnly(version));
  }

  /** What the version shown is compared with. */
  public ReadOnlyObjectProperty<Against> againstProperty() {
    return against.getReadOnlyProperty();
  }

  /** Compares with something else, until the bar is closed or goes back to now. */
  public void setAgainst(Against value) {
    against.set(Objects.requireNonNull(value));
  }

  /**
   * What changed between the version shown and what {@link #againstProperty} says; empty while it
   * is not known, for the first version, and for the note as it is now.
   */
  ReadOnlyObjectProperty<Optional<Comparison>> comparisonProperty() {
    return comparison.getReadOnlyProperty();
  }

  /** Has a node above the text of today, out of sight while a version is shown. */
  void setAboveToday(Region node) {
    node.visibleProperty().bind(past.not());
    node.managedProperty().bind(past.not());
    frame.getChildren().add(frame.getChildren().indexOf(today.node()), node);
  }

  void removeAboveToday(Region node) {
    frame.getChildren().remove(node);
  }

  Host host() {
    return host;
  }

  /** Whether the list of the versions is still growing. */
  public ReadOnlyBooleanProperty loadingProperty() {
    return loading.getReadOnlyProperty();
  }

  /**
   * The text of the version shown; empty for the note as it is now, and for a version that cannot
   * be read as text.
   */
  public ReadOnlyObjectProperty<Optional<SourceText>> textProperty() {
    return text.getReadOnlyProperty();
  }

  /** The versions that are known by now, newest first, without the note as it is now. */
  public List<Version> versions() {
    return loader.versions();
  }

  /** The version before one of the list, if it is known by now. */
  public Optional<Version> before(Version version) {
    List<Version> all = loader.versions();
    OptionalInt at = placeBefore(all, version);
    return at.isPresent() && at.getAsInt() < all.size()
        ? Optional.of(all.get(at.getAsInt()))
        : Optional.empty();
  }

  /**
   * Reads the text of another version of the list, to compare with. The last one that is asked for
   * counts, and none once the bar is closed.
   */
  public void read(VersionId version, Consumer<TextContent> done, Runnable failed) {
    VersionLoader.Texts source = loader.texts().orElse(null);
    if (source != null) {
      VersionLoader.submit(others, () -> source.text(version), done, failed);
    }
  }

  /**
   * Adds a command at the end of the bar. It goes into a menu if it has no room, in the same place
   * among the others.
   *
   * @param order the smaller ones come first
   * @param available while it can be used; {@link #pastProperty} for what is about a version
   * @return its button
   */
  public Button addAction(
      int order, String name, Runnable action, ObservableBooleanValue available) {
    return bar.actions().add(order, name, action, available);
  }

  /**
   * Adds a command that turns something on and off, in the same way.
   *
   * @param on whether it is on
   */
  public ToggleButton addToggle(
      int order,
      String name,
      Runnable action,
      ObservableBooleanValue available,
      ObservableBooleanValue on) {
    return bar.actions().addToggle(order, name, action, available, on);
  }

  /** Adds another node there, which is never in the menu: it should be small. */
  public void addNode(int order, Region node) {
    bar.actions().add(order, node);
  }

  TimeBar bar() {
    return bar;
  }

  // --- The list ----------------------------------------------------------------

  private void load() {
    stale = false;
    bar.showTrouble("", false);
    loader.load(note.get().orElseThrow(), preferences);
  }

  private void tryAgain() {
    Optional<Request> asked = request;
    load();
    request = asked;
  }

  private void tellLoading() {
    loading.set(loader.state() == VersionLoader.State.LOADING);
  }

  private VersionWords words() {
    return new VersionWords(messages, host.state().today(), clock.getZone());
  }

  private static OptionalInt placeOf(List<Version> versions, VersionId id) {
    return IntStream.range(0, versions.size())
        .filter(at -> isSame(versions.get(at).id(), id))
        .findFirst();
  }

  /**
   * The place of the version that the note still was at one that the list leaves out: the last
   * commit before it, or the oldest version if the dates say that there is none.
   */
  private static OptionalInt placeUnder(List<Version> versions, Version unlisted) {
    return IntStream.range(0, versions.size())
        .filter(at ->
            at == versions.size() - 1
                || versions.get(at).id() instanceof VersionId.Commit
                    && !versions.get(at).instant().isAfter(unlisted.instant()))
        .findFirst();
  }

  /**
   * The place of the version before one, which is the size of the list for the oldest; empty if the
   * list has neither.
   */
  private static OptionalInt placeBefore(List<Version> versions, Version version) {
    OptionalInt at = placeOf(versions, version.id());
    return at.isPresent() ? OptionalInt.of(at.getAsInt() + 1) : placeUnder(versions, version);
  }

  /** One commit has one content of the note, whatever its path was then. */
  private static boolean isSame(VersionId one, VersionId other) {
    return one instanceof VersionId.Commit(String a, _)
            && other instanceof VersionId.Commit(String b, _)
        ? a.equals(b)
        : one.equals(other);
  }

  private void listChanged() {
    if (note.get().isEmpty()) {
      return;
    }
    List<Version> versions = loader.versions();
    boolean failed = loader.state() == VersionLoader.State.FAILED;
    if (!versions.isEmpty()) {
      bar.showVersions(versions, words());
    } else {
      bar.showNothing(
          messages.text(
              switch (loader.state()) {
                case NONE, LOADING -> "history.loading";
                case FAILED -> "history.failed";
                case COMPLETE -> "history.none" + whyNone();
              }));
    }
    bar.showTrouble(failed && !versions.isEmpty() ? messages.text("history.failed") : "", failed);
    bar.showLimit(
        versions.isEmpty()
            ? ""
            : loader.limit().map(limit -> messages.text("history.limit" + word(limit))).orElse(""));
    tellLoading();
    bar.select(place());
    say();
    answer();
  }

  private static String word(VersionSource.Limit limit) {
    return switch (limit) {
      case NO_GIT -> ".no-git";
      case GIT_UNREADABLE -> ".git-unreadable";
      case BACKUPS_UNREADABLE -> ".backups-unreadable";
    };
  }

  /** What the reason is that a note has no version, as the end of a key. */
  private String whyNone() {
    return loader.limit().map(PastView::word).orElse(loader.isInRepository() ? ".yet" : ".nowhere");
  }

  private int place() {
    if (wanted.isEmpty()) {
      return VersionStrip.NOW;
    }
    List<Version> versions = loader.versions();
    OptionalInt at = placeOf(versions, wanted.get().id());
    return (at.isPresent() ? at : placeUnder(versions, wanted.get())).orElse(VersionStrip.NOW);
  }

  /** Goes to the version that was asked for if the list has it by now. */
  private void answer() {
    if (request.isEmpty()) {
      return;
    }
    Request asked = request.get();
    List<Version> versions = loader.versions();
    OptionalInt at = placeOf(versions, asked.version());
    boolean isWhole = loader.state() == VersionLoader.State.COMPLETE;
    Optional<Version> found =
        at.isPresent()
            ? Optional.of(versions.get(at.getAsInt()))
            : asked.unlisted().filter(_ -> isWhole);
    if (found.isPresent()) {
      request = Optional.empty();
      go(found.get(), new Spot.Wanted(asked.sight()));
      against.set(asked.against());
    } else if (isWhole) {
      backToNow();
      bar.showTrouble(messages.text("history.not-found"), false);
    }
  }

  // --- The versions ------------------------------------------------------------

  /** Shows the version at a place of the list, or the note as it is now. */
  private void choose(int index) {
    request = Optional.empty();
    if (index == VersionStrip.NOW) {
      backToNow();
    } else if (index < loader.versions().size()) {
      Version version = loader.versions().get(index);
      if (!wanted.equals(Optional.of(version))) {
        if (against.get() instanceof Against.Given) {
          against.set(standard());
        }
        go(version, spot());
      }
    }
  }

  /** Where the caret is in the text in sight. */
  private Spot spot() {
    OrgEditor editor = inSight();
    int at = editor.caretInFile();
    return editor
        .passage()
        .flatMap(open ->
            (past.get()
                    ? Optional.of(FileOutline.of(open.file()))
                    : host.state().content().outline(open.path()))
                .flatMap(outline ->
                    outline.entries().stream()
                        .filter(entry -> entry.entry().span().start() <= at)
                        .reduce((_, last) -> last)))
        .<Spot>map(entry -> new Spot.InEntry(sightOf(entry), at - entry.entry().span().start()))
        .orElseGet(() -> new Spot.Wanted(new Sight.Nothing()));
  }

  /** What finds an entry again in another version. */
  public static Sight.Entry sightOf(EntryInfo entry) {
    return new Sight.Entry(id(entry), titles(entry));
  }

  private static Optional<String> id(EntryInfo entry) {
    return entry.ownProperty("ID").map(value -> value.text()).filter(id -> !id.isBlank());
  }

  private static List<String> titles(EntryInfo entry) {
    return Stream.concat(entry.outlinePath().stream(), Stream.of(entry.title())).toList();
  }

  /** Finds an entry in a version, or in the note as it is now. */
  public static Optional<EntryInfo> find(FileOutline outline, Sight.Entry wanted) {
    return wanted
        .id()
        .flatMap(id ->
            outline.entries().stream()
                .filter(entry -> id(entry).filter(id::equalsIgnoreCase).isPresent())
                .findFirst())
        .or(() ->
            outline.entries().stream()
                .filter(entry -> titles(entry).equals(wanted.titles()))
                .findFirst());
  }

  private static Optional<Span> find(FileOutline outline, Spot spot) {
    return switch (spot) {
      case Spot.InEntry(Sight.Entry entry, int after) ->
          find(outline, entry)
              .map(found -> found.entry().span())
              .map(span -> span.start() + Math.min(after, span.length()))
              .map(at -> new Span(at, at));
      case Spot.Wanted(Sight.Entry entry) ->
          find(outline, entry)
              .map(found -> found.entry().span().start())
              .map(at -> new Span(at, at));
      case Spot.Wanted(Sight.Range(Span span)) -> {
        int length = outline.file().document().source().length();
        yield Optional.of(new Span(Math.min(span.start(), length), Math.min(span.end(), length)));
      }
      case Spot.Wanted(Sight.Nothing _) -> Optional.empty();
    };
  }

  private void go(Version version, Spot spot) {
    VersionLoader.Texts source = loader.texts().orElse(null);
    if (source == null) {
      return;
    }
    if (loader.stay()) {
      stale = true;
    }
    wanted = Optional.of(version);
    bar.select(place());
    bar.showTrouble("", false);
    sayWhen();
    bar.showChanges("");
    changes.cancel();
    Path path = note.get().orElseThrow();
    SettingsReader settings = new SettingsReader(host.state().preferences());
    VersionLoader.submit(
        texts,
        () -> {
          TextContent content = source.text(version.id());
          if (!(content instanceof TextContent.Found(SourceText found))) {
            return new Read(content, Optional.empty(), Optional.empty());
          }
          FileOutline outline = FileOutline.of(settings.read(path, found));
          return new Read(content, Optional.of(Passage.wholeFile(outline)), find(outline, spot));
        },
        read -> show(version, read),
        () -> {
          // What was in sight stays, and is said to be what it is.
          wanted = shown.get();
          bar.select(place());
          say();
          bar.showTrouble(messages.text("history.unreadable"), false);
        });
  }

  private void show(Version version, Read read) {
    boolean first = shown.get().isEmpty();
    double y = inSight().caretInText();
    boolean textHadFocus = first ? today.focusedProperty().get() : isIn(reader.node());
    removeInstead();
    if (read.passage().isPresent()) {
      Passage passage = read.passage().get();
      SessionState state = host.state();
      if (!frame.getChildren().contains(reader.node())) {
        // Before that of today: it is the one that is found.
        frame.getChildren().add(frame.getChildren().indexOf(today.node()), reader.node());
      }
      followPlace();
      reader.open(passage, state);
      title.setText(reader.title());
      read.span()
          .ifPresent(span -> {
            reader.select(span);
            if (span.isEmpty()) {
              reader.showCaretAt(y);
            }
          });
      text.set(Optional.of(passage.file().document().source()));
    } else {
      frame.getChildren().remove(reader.node());
      reader.forget();
      instead =
          new MessagePane(
              messages.text(
                  switch (read.content()) {
                    case TextContent.NotText _ -> "history.not-text";
                    case TextContent.TooLarge _ -> "history.too-large";
                    case TextContent.Absent _, TextContent.Found _ -> "history.absent";
                  }),
              "");
      VBox.setVgrow(instead, Priority.ALWAYS);
      frame.getChildren().add(instead);
      text.set(Optional.empty());
    }
    today.node().setVisible(false);
    today.node().setManaged(false);
    shown.set(Optional.of(version));
    if (textHadFocus) {
      if (instead == null) {
        reader.requestFocus();
      } else {
        bar.focus();
      }
    }
    say();
  }

  private void removeInstead() {
    if (instead != null) {
      frame.getChildren().remove(instead);
      instead = null;
    }
  }

  private void showToday() {
    wanted = Optional.empty();
    today.node().setVisible(true);
    today.node().setManaged(true);
    removeInstead();
    if (frame.getChildren().remove(reader.node())) {
      reader.forget();
    }
    text.set(Optional.empty());
    shown.set(Optional.empty());
  }

  // --- What the bar says -------------------------------------------------------

  private void say() {
    bar.showReadOnly(readOnlyReason().orElse(""));
    sayWhen();
    showChanges();
  }

  private void sayWhen() {
    boolean any = !loader.versions().isEmpty();
    VersionWords words = words();
    String now = any ? messages.text("history.now.shown") : "";
    bar.showName(wanted.flatMap(words::name).orElse(""));
    bar.showWhen(
        wanted.map(words::shortly).orElse(now),
        wanted.map(words::origin).orElse(now),
        wanted.map(words::whole).orElse(any ? messages.text("history.now.mark") : ""));
  }

  /**
   * Finds in the background what changed between the version shown and what it is compared with;
   * for the note as it is now, only counts what it has changed since its last version.
   */
  private void showChanges() {
    changes.cancel();
    comparison.set(Optional.empty());
    bar.showChanges("");
    List<Version> versions = loader.versions();
    VersionLoader.Texts source = loader.texts().orElse(null);
    // While another version is read, nothing is said of either.
    if (versions.isEmpty() || source == null || !wanted.equals(shown.get())) {
      return;
    }
    OptionalInt at = wanted.isEmpty() ? OptionalInt.of(0) : placeBefore(versions, wanted.get());
    if (at.isEmpty()) {
      return;
    }
    int before = at.getAsInt();
    Against with = wanted.isEmpty() ? new Against.Before() : against.get();
    if (with instanceof Against.Before && before == versions.size()) {
      if (loader.state() == VersionLoader.State.COMPLETE) {
        bar.showChanges(messages.text("history.changes.first"));
      }
      return;
    }
    SourceText later =
        wanted.isPresent()
            ? text.get().orElse(null)
            : known == null ? null : known.file().document().source();
    if (later == null) {
      return;
    }
    Path path = note.get().orElseThrow();
    VersionId earlier =
        switch (with) {
          case Against.Before _ -> versions.get(before).id();
          case Against.Now _ -> new VersionId.Now();
          case Against.Given(VersionId version) -> version;
        };
    Optional<SourceText> now =
        Optional.ofNullable(known).map(outline -> outline.file().document().source());
    if (earlier instanceof VersionId.Now && now.isEmpty()) {
      return;
    }
    boolean isPast = wanted.isPresent();
    SettingsReader settings = new SettingsReader(host.state().preferences());
    VersionWords words = words();
    VersionLoader.submit(
        changes,
        () -> {
          TextContent content =
              earlier instanceof VersionId.Now
                  ? new TextContent.Found(now.orElseThrow())
                  : source.text(earlier);
          if (!(content instanceof TextContent.Found(SourceText found))) {
            return Optional.<Compared>empty();
          }
          OrgFile old = settings.read(path, found);
          Comparison made =
              Comparison.between(old, later == found ? old : settings.read(path, later));
          String said =
              made.changes().isEmpty()
                  ? messages.text("history.changes.none")
                  : words.changes(made.changes().summary());
          return Optional.of(new Compared(made, said));
        },
        made -> {
          bar.showChanges(made.map(Compared::said).orElse(""));
          comparison.set(made.filter(_ -> isPast).map(Compared::comparison));
        },
        () -> {});
  }
}
