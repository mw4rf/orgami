package orgami.app.note;

import java.net.URL;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.DiffView;
import orgami.app.editor.EditorControl;
import orgami.app.editor.LinePicture;
import orgami.app.editor.LinePictures;
import orgami.app.editor.keys.KeyLayer;
import orgami.app.editor.keys.ModeIndicator;
import orgami.app.editor.org.LinkText;
import orgami.app.editor.org.OrgMode;
import orgami.app.editor.text.Mark;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.links.WebAddress;
import orgami.app.note.CompletionSource.Suggestion;
import orgami.app.session.SessionState;
import orgami.app.views.OutlinePage;
import orgami.app.views.ReadOnlyTexts;
import orgami.app.work.Background;
import orgami.app.write.DateDraft;
import orgami.engine.editing.lists.ListCommands;
import orgami.engine.editing.structure.EditResult;
import orgami.engine.editing.structure.EntryDays;
import orgami.engine.editing.structure.StructureCommands;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.LinkWriter;
import orgami.engine.notes.DayNotes;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.operations.ToggleCheckbox.Change;
import orgami.engine.preferences.EditorPreferences;
import orgami.engine.preferences.EditorPreferences.Keymap;
import orgami.engine.preferences.EditorPreferences.TabWrites;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.tree.Document;
import orgami.store.FileSnapshot;

/**
 * The page where the text of a {@link Passage} is edited: what it is, its buttons and the text. The
 * application knows the editor by this class only. It writes nothing: it says what the text is and
 * whether it is another one than in the file. Used on the JavaFX Application Thread.
 */
public final class OrgEditor {
  private static final String STYLESHEET = "/orgami/app/note/note.css";

  /** A date in the text, whole or not: the engine says what can be done with it. */
  private static final Pattern DATE = Pattern.compile("[<\\[]\\d{4}-\\d{2}-\\d{2}[^>\\]]*[>\\]]");

  /** An item with a box; the engine says whether it is one. */
  private static final Pattern BOX =
      Pattern.compile(
          "(?:[ \\t]*(?:[-+]|[0-9A-Za-z]+[.)])|[ \\t]+\\*)[ \\t]+(?:\\[@[^\\]]*\\][ \\t]+)?(\\[[ Xx-]\\])");

  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);

  private final Messages messages;

  /** Whether the text can never be changed: it is an earlier one, whatever the file allows. */
  private final boolean onlyReads;

  private final EditorControl control;
  private final KeyLayer layer;
  private final OrgMode mode;
  private final Label title = new Label();
  private final Label place = new Label();
  private final Label readOnly = new Label();
  private final Label mark = new Label();
  private final VBox about = new VBox(title, place);
  private final HBox above = new HBox();
  private final HBox header = new HBox();
  private final Region space = new Region();
  private final Label leave = new Label();
  private final Button save = new Button();
  private final Button close = new Button();
  private final NoteNotice notice = new NoteNotice();
  private final DiffView differences;
  private final VBox comparison;
  private final VBox page = new VBox();
  private final HBox modeOnPage = new HBox();
  private final ReadOnlyDoubleWrapper modeWidth = new ReadOnlyDoubleWrapper(this, "modeWidth");
  private final ReadOnlyBooleanWrapper modified = new ReadOnlyBooleanWrapper(this, "modified");
  private final BooleanProperty writable = new SimpleBooleanProperty(this, "writable");

  /** Whether the text is written on its page: without a header, and as the page is read. */
  private boolean onPage;

  /**
   * Where the page that was written stood when it was left.
   *
   * @param path its file
   * @param caret in the text of the file
   * @param y of the line of the caret in {@link #node}
   * @param folded the titles of the folded sections, by their places in the text of the file
   */
  public record Left(Path path, int caret, double y, Set<Integer> folded) {}

  /** Of the last page that was left. */
  private Optional<Left> left = Optional.empty();

  /** Whether the title has its own line above the buttons. */
  private boolean narrow;

  /** Whether the header is arranged by its width, as in a pane. */
  private boolean fitting;

  private Passage passage;

  /** The name of a note that is not in the files yet, or null if what is open is there. */
  private String missing;

  private Preferences preferences = Preferences.DEFAULTS;

  /** Null unless a new task of the note of a day is to be scheduled. */
  private DayNotes dayNotes;

  /** What saves the text for something else that needs it in the file. */
  public interface Saving {
    /** Whether nothing has to be decided by the user first. */
    boolean isPossible();

    /**
     * Saves the text as it is, as when it is left.
     *
     * @param done gets whether it is in the file, and what is still to be told if it is not
     */
    void save(BiConsumer<Boolean, String> done);
  }

  private Saving saving;
  private Runnable onSave = () -> {};
  private Runnable onClose = () -> {};
  private Runnable onEdit = () -> {};

  /** Runs whenever the text is another one, whoever has changed it. */
  private Runnable onText = () -> {};

  private Consumer<EntryInfo> onMark = _ -> {};
  private Questions questions;
  private LinkCommands links;

  /** Null until {@link #setCompletion}. */
  private Completer completer;

  /** What a screen reader says of the text, in place of what is said of a list over it. */
  private String help = "";

  /** Null until {@link #setImages}. */
  private NoteImages images;

  private final BooleanProperty imagesShown = new SimpleBooleanProperty(this, "imagesShown");

  /** Whether the user is asked what becomes of the text: it is another one in the file. */
  private boolean hasChoice;

  /** Changes each time that another text is opened: an answer that comes later is not for it. */
  private int opening;

  /** The places of the links that are still to be written, in the order they were asked for. */
  private final List<LinkPlace> linkPlaces = new ArrayList<>();

  /**
   * The links that were chosen while they were typed and are not written yet. One is written after
   * the other: the second may need the identifier that the first gives.
   */
  private final Deque<TypedPlace> chosenLinks = new ArrayDeque<>();

  /** What waits for these links. */
  private final List<Runnable> afterLinks = new ArrayList<>();

  /** Where the text and the caret were after the last change of state, or null. */
  private Cycled cycled;

  /** Where a text was refused, or null; it follows the text. */
  private Mark refused;

  public OrgEditor(Messages messages) {
    this(messages, false);
  }

  /**
   * Makes an editor that shows texts that are not those of the files: earlier versions. It is as
   * another one for reading, selecting, folding and following links, and nothing changes the text
   * or saves it, whatever its keys and its commands are.
   */
  public static OrgEditor reader(Messages messages) {
    return new OrgEditor(messages, true);
  }

  private OrgEditor(Messages messages, boolean onlyReads) {
    this.messages = messages;
    this.onlyReads = onlyReads;
    control = new EditorControl(messages);
    layer = new KeyLayer(control, messages);
    mode = OrgMode.install(layer, this::settings);
    layer.setOnSave(() -> onSave.run());
    CommandKeys.bind(layer, new Keys());
    control.setClickTaker(this::clicked);
    control.setSignTaker(this::signClicked);
    control.setMarkTaker(this::markClicked);
    control.setCommandClickTaker(point -> passage != null && followAt(point));
    control.setOnClicked(point -> {
      if (preferences.editor().clickFollowsLink()) {
        linkAround(point).ifPresent(this::follow);
      }
    });
    control.setPasteAs(this::pasted);

    control
        .document()
        .addListener(_ -> {
          compare();
          nameRefusal();
          onEdit.run();
        });
    differences = new DiffView(messages);
    comparison = comparison();
    VBox.setVgrow(comparison, Priority.ALWAYS);
    // The label of a text area is its text, so its name goes in the help.
    title.setLabelFor(control);
    title.getStyleClass().add("note-title");
    place.getStyleClass().add("note-place");
    // Always as high, so that the text does not move with the first key.
    mark.getStyleClass().add("note-mark");
    mark.setText(messages.text("note-editor.modified"));
    mark.visibleProperty().bind(modified);
    save.setText(messages.text("note-editor.save"));
    save.setAccessibleHelp(messages.text("note-editor.save.help"));
    save.disableProperty().bind(modified.not().or(writable.not()));
    save.setOnAction(_ -> {
      control.requestFocus();
      onSave.run();
    });
    close.setText(messages.text("note-editor.close"));
    close.setAccessibleHelp(messages.text("note-editor.close.help"));
    close.setOnAction(_ -> onClose.run());
    HBox.setHgrow(space, Priority.ALWAYS);
    ModeIndicator indicator = new ModeIndicator(layer, messages);
    for (Region fixed : List.of(mark, indicator, save, close)) {
      fixed.setMinWidth(Region.USE_PREF_SIZE);
    }
    leave.setText(messages.text("text.leave"));
    leave.getStyleClass().add("text-leave");
    leave.setMinWidth(0);
    // Nothing depends on it: in a narrow page it is there as a whole or not at all.
    leave
        .visibleProperty()
        .bind(
            control
                .focusedProperty()
                .and(leave.managedProperty())
                .and(
                    Bindings.createBooleanBinding(
                        () -> !above.isVisible() || leave.getWidth() >= leave.prefWidth(-1) - 1,
                        above.visibleProperty(),
                        leave.widthProperty())));
    header.getChildren().addAll(about, space, leave, mark, indicator, save, close);
    if (onlyReads) {
      // What leaves it is above it.
      header.getChildren().removeAll(leave, mark, save, close);
    }
    header.getStyleClass().add("note-header");
    above.getStyleClass().add("note-header-above");
    above.setVisible(false);
    above.setManaged(false);
    readOnly.getStyleClass().add("file-banner");
    readOnly.setWrapText(true);
    readOnly.setMaxWidth(Double.MAX_VALUE);
    readOnly.setMinHeight(Region.USE_PREF_SIZE);
    readOnly.visibleProperty().bind(writable.not().and(readOnly.textProperty().isNotEmpty()));
    readOnly.managedProperty().bind(readOnly.visibleProperty());

    VBox.setVgrow(control, Priority.ALWAYS);
    page.getStyleClass().add("note-page");
    page.getStylesheets().add(stylesheet());
    page.getChildren().addAll(modeOnPage(messages), above, header, readOnly, notice, control);
    for (ObservableValue<?> cause :
        List.of(
            page.widthProperty(),
            title.textProperty(),
            place.textProperty(),
            title.fontProperty(),
            indicator.widthProperty())) {
      cause.subscribe(this::fit);
    }
    // Only when the key map had no use for it: in Vim it always has one.
    page.addEventHandler(KeyEvent.KEY_PRESSED, this::closeOnEscape);
  }

  private void closeOnEscape(KeyEvent event) {
    if (event.getCode() == KeyCode.ESCAPE) {
      event.consume();
      onClose.run();
    }
  }

  private static String stylesheet() {
    URL url = OrgEditor.class.getResource(STYLESHEET);
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + STYLESHEET);
    }
    return url.toExternalForm();
  }

  public Node node() {
    return page;
  }

  /** Has the title above the buttons, in a page that has no room for it beside them. */
  public void setNarrow(boolean value) {
    if (value != narrow) {
      narrow = value;
      (narrow ? header : above).getChildren().remove(about);
      (narrow ? above : header).getChildren().addFirst(about);
      if (onlyReads) {
        showHeader();
        return;
      }
      // Under the title, and not anywhere between it and the buttons.
      header.getChildren().remove(leave);
      header.getChildren().add(header.getChildren().indexOf(space) + (narrow ? 0 : 1), leave);
      showHeader();
    }
  }

  /**
   * The mode of the keys is told on a page too, at its top right: the page does not move for it.
   */
  private Node modeOnPage(Messages messages) {
    ModeIndicator mode = new ModeIndicator(layer, messages);
    modeOnPage.getChildren().add(mode);
    modeOnPage.getStyleClass().add("page-mode");
    modeOnPage.setManaged(false);
    modeOnPage.setVisible(false);
    modeOnPage.setMouseTransparent(true);
    modeOnPage.setViewOrder(-1);
    for (ObservableValue<?> cause :
        List.of(page.widthProperty(), control.layoutYProperty(), mode.textProperty())) {
      cause.subscribe(() -> {
        double width = page.getWidth();
        modeOnPage.resizeRelocate(0, control.getLayoutY(), width, modeOnPage.prefHeight(width));
        modeWidth.set(mode.isVisible() ? Math.ceil(mode.prefWidth(-1)) : 0);
      });
    }
    return modeOnPage;
  }

  private void showHeader() {
    modeOnPage.setVisible(onPage);
    header.setVisible(!onPage);
    header.setManaged(!onPage);
    above.setVisible(narrow && !onPage);
    above.setManaged(above.isVisible());
  }

  /**
   * Has the text written on its page: with the face, the sizes and the margins of the page to read,
   * as high as it is, and without a header. It stays the same text, with the same keys.
   *
   * @param head the top of the page, which is scrolled with the text
   */
  public void setPage(Region head) {
    setFace(true, head);
  }

  /** Has the text as it is in the file, under the header. */
  public void setSource() {
    setFace(false, null);
  }

  private void setFace(boolean page, Region head) {
    if (onPage != page) {
      onPage = page;
      showHeader();
      mode.setPage(page);
    }
    control.setPage(page, head);
  }

  /** Has the titles that have a state show the mark of a task on a page, or not. */
  public void setMarksTasks(boolean value) {
    mode.setMarksTasks(value);
  }

  /** Sets what marks the task of a title done, or opens it again, once the text is saved. */
  public void setOnMark(Consumer<EntryInfo> value) {
    onMark = value;
  }

  /** Takes a character that was typed where the text is now. */
  public void type(KeyEvent event) {
    Event.fireEvent(control, event.copyFor(control, control));
  }

  /** Whether the text is written on its page. */
  public boolean isOnPage() {
    return onPage;
  }

  /**
   * Has the header arrange itself by its width, so that nothing in it is cut: the hint how to leave
   * the text goes first, as a screen reader says it with the text, then the title goes over the
   * buttons.
   */
  public void setFitting(boolean value) {
    fitting = value;
    leave.setManaged(true);
    fit();
  }

  private void fit() {
    if (!fitting || onPage || page.getWidth() <= 0) {
      return;
    }
    page.applyCss();
    List<Node> fixed =
        header.getChildren().stream()
            .filter(node -> node.isManaged() && node != about && node != leave)
            .toList();
    double others =
        header.snappedLeftInset()
            + header.snappedRightInset()
            + fixed.stream()
                .filter(node -> node != space)
                .mapToDouble(node -> Math.ceil(node.prefWidth(-1)))
                .sum()
            + (fixed.size() - 1) * header.getSpacing();
    double hint = Math.ceil(leave.prefWidth(-1)) + header.getSpacing();
    double titled = Math.ceil(about.prefWidth(-1)) + header.getSpacing();
    boolean beside = others + titled <= page.getWidth();
    setNarrow(!beside);
    leave.setManaged(others + hint + (beside ? titled : 0) <= page.getWidth());
  }

  /** Sets what saves the text, for the button and for the key maps that have a key for it. */
  public void setOnSave(Runnable action) {
    onSave = action;
  }

  /** Sets what saves the text before a link is written that needs it in the file. */
  public void setSaving(Saving value) {
    saving = value;
  }

  /** Sets what leaves the page, for the button and for Escape. */
  public void setOnClose(Runnable action) {
    onClose = action;
  }

  /** Sets what answers the questions of the commands. */
  public void setQuestions(Questions asked) {
    questions = asked;
  }

  /** Sets what follows links and makes new ones. */
  public void setLinks(LinkCommands commands) {
    links = commands;
  }

  /**
   * Has a list of places open under the caret while a link is typed.
   *
   * @param overlay what lies over the window, for the list
   * @param sources what is in the list, in this order; see {@link CompletionSource}
   */
  public void setCompletion(
      StackPane overlay, Background background, List<CompletionSource> sources) {
    completer =
        new Completer(
            messages,
            control,
            mode,
            overlay,
            background,
            sources,
            new Completer.Text() {
              @Override
              public Optional<Passage> written() {
                return isReady() && !hasChoice && layer.mode().writes() && control.isFocused()
                    ? Optional.of(passage)
                    : Optional.empty();
              }

              @Override
              public Consumer<Optional<Suggestion>> take(Selection typed) {
                return complete(typed);
              }

              @Override
              public void say(String words) {
                control.setAccessibleHelp(words.isEmpty() ? help : words);
              }
            });
    // Before the keys of the text, which are those of its key map.
    page.addEventFilter(KeyEvent.KEY_PRESSED, completer::pressed);
    page.addEventFilter(KeyEvent.KEY_TYPED, completer::typed);
    layer.modeProperty().addListener((_, _, _) -> completer.moved());
    control.setOnComposed(this::writeChosenLink);
  }

  /**
   * Sets where the images of the text are read.
   *
   * @param home what {@code ~} stands for in the path of a link
   */
  public void setImages(Background background, Path home) {
    images = new NoteImages(messages, background, home, control::restyle);
    // An image may have been changed in another application meanwhile.
    control.focusedProperty().addListener((_, _, _) -> images.refresh());
    imagesShown.subscribe(shown ->
        control.setPictures(shown ? (_, line, width) -> pictures(line, width) : LinePictures.NONE));
  }

  private List<LinePicture> pictures(int line, double width) {
    if (passage == null) {
      return List.of();
    }
    double scale =
        control.getScene() == null || control.getScene().getWindow() == null
            ? 1
            : control.getScene().getWindow().getOutputScaleX();
    return mode.images(line).stream().map(link -> images.picture(link, width, scale)).toList();
  }

  /** Shows the images that the text links to below their lines, or hides them. */
  public void toggleImages() {
    imagesShown.set(!imagesShown.get());
  }

  /** Whether the images that the text links to are shown. */
  public ReadOnlyBooleanProperty imagesShownProperty() {
    return imagesShown;
  }

  /** Sets what is told of each change of the text. */
  public void setOnEdit(Runnable action) {
    onEdit = action;
  }

  /**
   * Sets what runs after each change of the text, or of the passage that is open. It runs within
   * the key that is typed: it has to be over at once.
   */
  public void setOnText(Runnable action) {
    onText = action;
  }

  /** What displays the text, for what marks something in it. */
  public EditorControl control() {
    return control;
  }

  /** Sets what runs after an undo or a redo over a text that somebody else has written. */
  public void setOnReloadCrossed(Runnable action) {
    control.setOnReloadCrossed(action);
  }

  // --- What is open ----------------------------------------------------------

  /** Shows a passage from its first line, with nothing to undo. */
  public void open(Passage opened, SessionState state) {
    open(opened, opened.newLine(), null, state);
  }

  /**
   * Shows the empty text of a note that is not in the files yet, and says so. It can be typed in at
   * once; {@link #created} gives it its place in the files.
   *
   * @param nothing an empty passage of the file that the note goes to
   * @param name of the note
   * @param create what the user asks for with the button
   */
  public void openMissing(Passage nothing, String name, Runnable create, SessionState state) {
    // The file may be there with the notes of other days.
    String newLine =
        state.content().outline(nothing.path()).map(Passage::wholeFile).orElse(nothing).newLine();
    open(nothing, newLine, name, state);
    if (onPage) {
      // The page shows what the note will have, and what is typed creates it.
      return;
    }
    notice.inform(
        messages.text("note-editor.missing.title"),
        messages.text("note-editor.missing.text"),
        List.of(new NoteNotice.Action(messages.text("note-editor.missing.create"), create)));
  }

  private void open(Passage opened, String newLine, String nameOfMissing, SessionState state) {
    clearNotice();
    passage = opened;
    missing = nameOfMissing;
    another();
    images.clear();
    follow(state);
    mode.setSettings(this::settings);
    imagesShown.set(
        switch (preferences.editor().inlineImages()) {
          case FILE -> opened.file().settings().imagesShown();
          case ALWAYS -> true;
          case NEVER -> false;
        });
    control.load(opened.text(), newLine);
    layer.reset();
    if (!onPage) {
      mode.foldAtStart(opened.file().settings().folded());
    }
    compare();
  }

  /**
   * Takes the place that a missing note has got in the files. What was typed meanwhile goes below
   * what the note has already. It is not saved, and there is nothing to undo: without its first
   * lines the note would not be the one of its template.
   */
  public void created(Passage now, SessionState state) {
    // What was typed of a link is a part of the text again: its place is not found in the new one.
    List<TypedPlace> chosen = List.copyOf(chosenLinks);
    chosenLinks.clear();
    chosen.forEach(place -> place.leave(""));
    if (!isModified()) {
      open(now, state);
      moveTo(now.text().length());
      return;
    }
    String typed = text();
    Selection before = control.selection();
    clearNotice();
    passage = now;
    missing = null;
    // The answer to a question that is still open would be for another text.
    opening++;
    linkPlaces.clear();
    follow(state);
    mode.setSettings(this::settings);
    String above = now.text();
    if (!above.isEmpty() && !above.endsWith("\n")) {
      above += now.newLine();
    }
    int lines = (int) above.chars().filter(c -> c == '\n').count();
    String all = above + typed;
    crossing(
        () -> {
          control.load(all, now.newLine());
          control.select(below(before.anchor(), lines), below(before.caret(), lines));
        },
        point -> below(point, lines));
    compare();
  }

  /** Another text takes the place of the one that is open. */
  private void another() {
    opening++;
    linkPlaces.clear();
    chosenLinks.clear();
    writeChosenLink();
    if (completer != null) {
      completer.forget();
    }
  }

  /** Has the text replaced, while a link may be typed in it: see {@link Completer#across}. */
  private void crossing(Runnable replacement, UnaryOperator<TextPoint> moved) {
    if (completer == null) {
      replacement.run();
    } else {
      completer.across(replacement, moved);
    }
  }

  private static TextPoint below(TextPoint point, int lines) {
    return new TextPoint(point.line() + lines, point.column());
  }

  /** Forgets the passage. */
  public void forget() {
    left =
        onPage && passage != null && control.getWidth() > 0
            ? Optional.of(new Left(passage.path(), caretInFile(), caretY(), foldedInFile()))
            : Optional.empty();
    clearNotice();
    passage = null;
    missing = null;
    another();
    images.clear();
    control.load("");
    layer.reset();
    compare();
  }

  /** Takes the preferences and the state of the file, not its text. */
  public void follow(SessionState state) {
    if (!preferences.equals(state.preferences())) {
      preferences = state.preferences();
      EditorPreferences editor = preferences.editor();
      layer.follow(editor);
      control.wrappingProperty().set(editor.wrap());
      control.setCaretBlinks(editor.caretBlink());
      control.setTabWritesSpaces(editor.tabWrites() == TabWrites.SPACES);
      control.setTextWidth(editor.textWidth());
      control.setPageTextWidth(preferences.ui().page().textWidth());
      control.setLineNumbers(editor.lineNumbers());
      control.setHighlightsCurrentLine(editor.highlightCurrentLine());
      control.setPairs(editor.autoPair());
      mode.setKeepsLineBreaks(preferences.ui().page().keepLineBreaks());
      mode.setPreferences(editor);
      mode.setSettings(this::settings);
    }
    dayNotes =
        preferences.notes().daily().tasks() == NotePreferences.DayTasks.SCHEDULE
            ? DayNotes.of(preferences.notes(), state.content().roots())
            : null;
    if (passage == null) {
      return;
    }
    images.follow(passage, state.content().roots(), preferences);
    control.setLinesBefore(passage.linesBefore());
    nameRefusal();
    FileSnapshot file = state.content().files().get(passage.path());
    // The file of a missing note may be there with other ones.
    boolean mayWrite =
        !onlyReads && (file == null ? missing != null : file.readOnlyReasons().isEmpty());
    writable.set(mayWrite);
    control.editableProperty().set(mayWrite);
    readOnly.setText(
        file == null || onlyReads
            ? ""
            : messages.text("file.read-only")
                + "\n"
                + file.readOnlyReasons().stream()
                    .map(reason -> ReadOnlyTexts.text(reason, messages))
                    .collect(Collectors.joining("\n")));
    describe(state);
  }

  private void describe(SessionState state) {
    String name = passage.path().getFileName().toString();
    String fileTitle =
        onlyReads
            // The one that it had then.
            ? passage
                .file()
                .settings()
                .title()
                .filter(text -> !text.isBlank())
                .orElseGet(() -> name.replaceFirst("\\.org$", ""))
            : OutlinePage.title(state, passage.path());
    title.setText(
        missing != null
            ? missing
            : switch (passage.extent()) {
              case SECTION, SUBTREE -> {
                String own = passage.entry().orElseThrow().title();
                yield own.isBlank() ? messages.text("note-editor.untitled") : own;
              }
              case BEFORE_FIRST_HEADLINE, WHOLE_FILE -> fileTitle;
            });
    String extent =
        messages.text(
            missing != null
                ? "note-editor.extent.missing"
                : switch (passage.extent()) {
                  case SECTION -> "note-editor.extent.section";
                  case SUBTREE -> "note-editor.extent.subtree";
                  case BEFORE_FIRST_HEADLINE -> "note-editor.extent.start";
                  case WHOLE_FILE -> "note-editor.extent.file";
                });
    place.setText(name + " · " + extent);
    // Its label is not shown on a page.
    control.setAccessibleText(title.getText());
    help =
        messages.text("note-editor.name", title.getText(), name)
            + ". "
            + messages.text("text.leave");
    if (completer == null || !completer.isOpen()) {
      control.setAccessibleHelp(help);
    }
  }

  /**
   * The settings of the text. A whole file says itself which keywords it has; another part gives
   * way to what the file says elsewhere.
   */
  private Settings settings(Document declarations) {
    return passage == null || passage.extent() == Extent.WHOLE_FILE
        ? new SettingsReader(preferences).settings(declarations)
        : passage.file().settings();
  }

  public Optional<Passage> passage() {
    return Optional.ofNullable(passage);
  }

  /** The name of what is open: the title of the entry, or that of the file. */
  public String title() {
    return title.getText();
  }

  /** The text as it would be saved, line endings included. */
  public String text() {
    return control.text();
  }

  /** Whether the text is another one than in the file. */
  public ReadOnlyBooleanProperty modifiedProperty() {
    return modified.getReadOnlyProperty();
  }

  public boolean isModified() {
    return modified.get();
  }

  /** Whether the file may be written. */
  public boolean isWritable() {
    return writable.get();
  }

  /** Whether the commands of the text may run: it has the keyboard, and can be written. */
  public ObservableBooleanValue takesCommands() {
    return control.focusedProperty().and(writable);
  }

  private void compare() {
    modified.set(
        passage != null
            && (control.document().length() != passage.text().length()
                || !control.text().equals(passage.text())));
    onText.run();
  }

  // --- The commands of the text ----------------------------------------------

  /** The place of the last change of state: another one there goes on from it. */
  private record Cycled(long revision, Selection selection) {}

  private final class Keys implements CommandKeys.Commands {
    @Override
    public boolean run(TextCommand command) {
      return isComposing() || maySay(command::on);
    }

    @Override
    public void runHere(TextCommand command) {
      OrgEditor.this.run(command);
    }

    @Override
    public void cycleState() {
      OrgEditor.this.cycleState();
    }

    @Override
    public void insertTimestamp(boolean active) {
      OrgEditor.this.insertTimestamp(active);
    }

    @Override
    public void insertDrawer() {
      OrgEditor.this.insertDrawer();
    }

    @Override
    public void followLink() {
      OrgEditor.this.followLink();
    }

    @Override
    public boolean followLinkByReturn() {
      return OrgEditor.this.followLinkByReturn();
    }

    @Override
    public void insertLink() {
      OrgEditor.this.insertLink();
    }

    @Override
    public void toggleImages() {
      OrgEditor.this.toggleImages();
    }
  }

  /** Runs a command at the caret or on what is selected, and says so if it cannot. */
  public void run(TextCommand command) {
    say(command::on);
  }

  /** Gives the entry of the caret its next state. */
  public void cycleState() {
    boolean again =
        cycled != null
            && cycled.equals(new Cycled(control.document().revision(), control.selection()));
    cycleState(again, new NoteInput.Unasked(), Repetition.CONTINUE);
  }

  private void cycleState(boolean again, NoteInput note, Repetition repetition) {
    long before = control.document().revision();
    Optional<Question> question =
        say(input ->
            input.keyword((text, selection) ->
                StructureCommands.cycleKeyword(
                    text, selection, again, questions.now(), note, repetition, entryDays())));
    if (question.isPresent()) {
      Consumer<Runnable> then = goingOn();
      if (question.get() == Question.MANY_REPETITIONS) {
        questions.confirm(
            question.get(),
            title(),
            () -> then.accept(() -> cycleState(again, note, Repetition.CONTINUE_FAR)));
      } else {
        questions.askNote(
            question.get(),
            title(),
            given -> then.accept(() -> cycleState(again, given, repetition)));
      }
    } else if (control.document().revision() != before) {
      cycled = new Cycled(control.document().revision(), control.selection());
    }
  }

  /** The day of the note that is open, if a task of it is to be scheduled for this day. */
  private EntryDays entryDays() {
    return dayNotes == null
        ? EntryDays.NONE
        : (file, entry) -> dayNotes.dayOf(new OrgFile(passage.path(), file, settings(file)), entry);
  }

  /**
   * Makes a task of the line of the caret: a headline of it, with the first keyword. A headline
   * that is there gets its next state.
   */
  public void makeTask() {
    if (!isReady()) {
      return;
    }
    if (mode.isHeadline(control.selection().caret().line())) {
      cycleState();
      return;
    }
    control
        .document()
        .asOneStep(() -> {
          say(TextCommand.MAKE_HEADING::on);
          TextPoint caret = control.selection().caret();
          // The box of an item has become a keyword already.
          if (mode.isHeadline(caret.line()) && !hasKeyword(control.document().line(caret.line()))) {
            cycleState();
          }
        });
  }

  private boolean hasKeyword(String headline) {
    return OrgParser.parse(SourceText.of(headline), passage.file().settings().syntax())
        .entries()
        .stream()
        .anyMatch(entry -> entry.headline().keyword().isPresent());
  }

  /** Writes the time that it is, as hours and minutes, in the place of what is selected. */
  public void insertTime() {
    String time = questions.now().format(TIME);
    say(input -> {
      int start = Math.min(input.selection().anchor(), input.selection().caret());
      int end = Math.max(input.selection().anchor(), input.selection().caret());
      return new Answer.Edits(
          List.of(new TextEdit(start, end, time)),
          orgami.engine.editing.structure.Selection.at(start + time.length()));
    });
  }

  /** Whether the text is being written, or the keyboard is in what lies at the top of its page. */
  public ObservableBooleanValue writing() {
    return control.focusWithinProperty().and(writable);
  }

  /** How much of the right of a page the mode of the keys takes; 0 without modes. */
  public ReadOnlyDoubleProperty modeWidth() {
    return modeWidth.getReadOnlyProperty();
  }

  /** Asks for a date, and writes it at the caret or in place of the one that is there. */
  public void insertTimestamp(boolean active) {
    if (!mayAsk()) {
      return;
    }
    TextPoint caret = control.selection().caret();
    Consumer<Runnable> then = goingOn();
    questions.askDate(
        title(),
        dateAt(control.document().line(caret.line()), caret.column()),
        control.caretPlace(),
        when ->
            then.accept(() ->
                say(input ->
                    input.structure((text, selection) ->
                        StructureCommands.timestamp(text, selection, active, when)))));
  }

  /** The date that a place of a line is in or next to, for the question to start from. */
  private static Optional<DateDraft> dateAt(String line, int column) {
    Matcher date = DATE.matcher(line);
    while (date.find()) {
      if (date.start() <= column && column <= date.end()) {
        return OrgTimestamp.parse(date.group())
            .flatMap(stamp -> stamp instanceof DateStamp one ? Optional.of(one) : Optional.empty())
            .flatMap(stamp -> stamp.date().toLocalDate().map(day -> DateDraft.of(stamp, day)));
      }
    }
    return Optional.empty();
  }

  /** Asks for a name, and writes a drawer at the caret or around the lines that are selected. */
  public void insertDrawer() {
    if (!mayAsk()) {
      return;
    }
    Consumer<Runnable> then = goingOn();
    questions.askDrawer(name ->
        then.accept(() ->
            say(input -> {
              Answer answer =
                  input.structure(
                      (text, selection) -> StructureCommands.insertDrawer(text, selection, name));
              // The words of the operation are about the drawer of the log.
              return answer.equals(new Answer.Refused(Refusal.INVALID_DRAWER_NAME.key()))
                  ? new Answer.Refused("editor.drawer.invalid")
                  : answer;
            })));
  }

  // --- Links -----------------------------------------------------------------

  /**
   * Goes where the link at the caret leads, or to the day of the timestamp there. The text may be
   * one that cannot be written.
   */
  public void followLink() {
    if (passage == null || isComposing()) {
      return;
    }
    if (!followAt(control.selection().caret())) {
      layer.tell(messages.text("editor.link.none"));
    }
  }

  /** Whether there is a link or a date at a place, which is followed then. */
  private boolean followAt(TextPoint point) {
    Optional<LinkText> link = mode.linkAt(point);
    if (link.isPresent()) {
      return follow(link.get());
    }
    Optional<LocalDate> day = mode.dayAt(point);
    day.ifPresent(links::goTo);
    return day.isPresent();
  }

  /**
   * What Enter does with {@code editor.return_follows_link}. As in Org, a row of a table goes
   * before, and at the end of the link Enter begins a line.
   */
  private boolean followLinkByReturn() {
    Selection selection = control.selection();
    if (!preferences.editor().returnFollowsLink()
        || passage == null
        || !selection.isEmpty()
        || mode.isInTable(selection.caret())) {
      return false;
    }
    return mode.linkAt(selection.caret())
        .filter(link -> selection.caret().compareTo(link.end()) < 0)
        .map(this::follow)
        .isPresent();
  }

  /** The link that has text on both sides of a place, so not one that a click is only next to. */
  private Optional<LinkText> linkAround(TextPoint point) {
    return passage == null
        ? Optional.empty()
        : mode.linkAt(point)
            .filter(link -> link.start().compareTo(point) < 0 && point.compareTo(link.end()) < 0);
  }

  private boolean follow(LinkText link) {
    int asked = opening;
    links.follow(
        passage,
        control.text(),
        link,
        why -> {
          if (asked == opening) {
            layer.tell(why);
          }
        });
    return true;
  }

  /** Says something under the text, until the next key. */
  public void tell(String text) {
    layer.tell(text);
  }

  /** Asks what to link to, and writes the link at the caret or in place of what is selected. */
  public void insertLink() {
    insertLink(links::ask);
  }

  /** Does the same with another question. */
  public void insertLink(LinkCommands.Asker asker) {
    if (!mayAsk()) {
      return;
    }
    Selection selection = control.selection();
    if (touchesLink(selection)) {
      layer.tell(messages.text("editor.link.inside"));
      return;
    }
    asker.ask(passage, this::isModified, selected(selection), new LinkPlace(selection, true));
  }

  private String selected(Selection selection) {
    return control.document().text(selection.start(), selection.end());
  }

  /** Whether a part of a link would be replaced, or have another one in it. */
  private boolean touchesLink(Selection selection) {
    boolean cut =
        Stream.of(selection.start(), selection.end())
            .anyMatch(point ->
                mode.linkAt(point)
                    .filter(link ->
                        link.start().compareTo(point) < 0 && point.compareTo(link.end()) < 0)
                    .isPresent());
    SourceText text = SourceText.of(selected(selection));
    return cut
        || !selection.isEmpty()
            && InlineParser.all(text, new Span(0, text.length())).stream()
                .anyMatch(Link.class::isInstance);
  }

  /**
   * The place of a new link while the user looks for what it leads to. What is typed meanwhile
   * moves it, and so do the lines that a save adds. If another text of the file is taken meanwhile,
   * it stays only if some lines were added there and nothing else has changed, as for the
   * identifier of another entry of this file; there is no link otherwise.
   */
  private final class LinkPlace implements LinkCommands.Place {
    private final int asked = opening;
    private final String selected;

    /** Whether what is typed exactly there comes before the link. */
    private final boolean after;

    private Mark start;
    private Mark end;

    /** Whether it is not known any more where it is. */
    private boolean lost;

    /** The revision of the text that was saved for it: once is enough for each. */
    private long saved = -1;

    LinkPlace(Selection selection, boolean after) {
      selected = selected(selection);
      this.after = after;
      mark(selection);
      linkPlaces.add(this);
    }

    private void mark(Selection selection) {
      TextDocument document = control.document();
      start = document.mark(selection.start(), after);
      end = document.mark(selection.end(), after && selected.isEmpty());
    }

    private Selection range() {
      return new Selection(control.document().pointOf(start), control.document().pointOf(end));
    }

    /** Goes elsewhere with the text, or nowhere if it is not certain where. */
    private void goTo(Optional<Selection> now) {
      lost |= now.isEmpty();
      now.ifPresent(range -> {
        unmark();
        mark(range);
      });
    }

    /** Whether the text can be saved for it now, without a question to the user. */
    boolean maySave() {
      return control.document().revision() != saved
          && asked == opening
          && isReady()
          && place().isPresent()
          && saving.isPossible();
    }

    @Override
    public boolean save(Consumer<Passage> then) {
      if (!maySave()) {
        return false;
      }
      save(then, this::leave);
      return true;
    }

    /**
     * @param refused gets what is still to be told if the text is not in the file
     */
    void save(Consumer<Passage> then, Consumer<String> refused) {
      saving.save((written, why) -> {
        if (asked != opening) {
          return;
        }
        if (written) {
          saved = control.document().revision();
          then.accept(passage);
        } else {
          refused.accept(why);
        }
      });
    }

    /** Where the link goes now, if that is certain. */
    private Optional<Selection> place() {
      return lost
          ? Optional.empty()
          : Optional.of(range()).filter(now -> selected(now).equals(selected));
    }

    @Override
    public Optional<String> obstacle(String link) {
      Optional<Selection> place = place();
      if (place.isEmpty()) {
        return Optional.of(messages.text("editor.link.moved"));
      }
      return link.contains("|")
              && Stream.of(place.get().start(), place.get().end()).anyMatch(mode::isInTable)
          ? Optional.of(messages.text("editor.link.bar"))
          : Optional.empty();
    }

    @Override
    public void insert(String link) {
      if (asked != opening) {
        return;
      }
      Optional<Selection> place = place();
      control.requestFocus();
      if (hasChoice) {
        layer.tell(messages.text("editor.command.choice"));
      } else if (!isReady() || place.isEmpty()) {
        layer.tell(messages.text("editor.link.moved"));
      } else {
        write(place.get(), link);
      }
      release();
    }

    /** Writes a text there. The caret goes after it, unless the user types elsewhere already. */
    private void write(Selection place, String text) {
      TextPoint from = place.start();
      TextPoint caret = control.selection().caret();
      boolean stays = caret.compareTo(from) < 0 || caret.compareTo(place.end()) > 0;
      // Those that were asked for later at the same place come after it.
      List<LinkPlace> next =
          linkPlaces.subList(linkPlaces.indexOf(this) + 1, linkPlaces.size()).stream()
              .filter(one -> one.range().equals(Selection.at(from)))
              .toList();
      boolean[] made = new boolean[1];
      control.document().asOneStep(() -> made[0] = control.replace(from, place.end(), text));
      // The editor has said why, if it was not.
      if (made[0]) {
        TextPoint end = from.after(text);
        next.forEach(one -> one.goTo(Optional.of(Selection.at(end))));
        if (!stays) {
          control.moveTo(end);
        }
      }
    }

    @Override
    public void leave(String why) {
      if (asked != opening) {
        return;
      }
      release();
      control.requestFocus();
      if (!why.isEmpty()) {
        layer.tell(why);
      }
    }

    private void release() {
      linkPlaces.remove(this);
      unmark();
    }

    private void unmark() {
      control.document().release(start);
      control.document().release(end);
    }
  }

  /**
   * Takes away what is typed of a link, and returns what writes the link there to what is chosen.
   */
  private Consumer<Optional<Suggestion>> complete(Selection typed) {
    if (!mayAsk()) {
      return _ -> {};
    }
    TypedPlace place = new TypedPlace(typed);
    chosenLinks.add(place);
    return chosen -> {
      place.next =
          chosen
              .<Runnable>map(one -> () -> one.action().take(passage, this::isModified, place))
              .orElse(() -> place.leave(""));
      writeChosenLink();
    };
  }

  /** Goes on with the first of the chosen links, if there is something to do for it. */
  private void writeChosenLink() {
    TypedPlace first = chosenLinks.peek();
    if (first != null && first.next != null && !isComposing()) {
      Runnable next = first.next;
      first.next = null;
      next.run();
    } else if (first == null && !afterLinks.isEmpty()) {
      List<Runnable> waiting = List.copyOf(afterLinks);
      afterLinks.clear();
      // Not now: the text may be about to be replaced.
      Platform.runLater(() -> waiting.forEach(Runnable::run));
    }
  }

  /** Whether a link was chosen and is not in the text yet, which has nothing in its place. */
  public boolean isWritingLink() {
    return !chosenLinks.isEmpty();
  }

  /** Runs something once the links that were chosen are in the text, or what was typed of them. */
  public void afterLinks(Runnable action) {
    afterLinks.add(action);
  }

  /**
   * The place of a link of which a part is typed. This part is taken away meanwhile: the user may
   * type on after it, and an identifier may have to be written in this file first, which is refused
   * while the file has another text than the editor. If more is not saved, that is saved once a
   * link needs it. What was typed comes back if there is no link.
   */
  private final class TypedPlace implements LinkCommands.Place {
    private final int asked = opening;
    private final String text;
    private final Selection typed;
    private LinkPlace place;

    /** The revision of the text without what was typed; negative if it was not taken away. */
    private long without = -1;

    /** What is to be done for it when it is its turn and no letter is being composed, or null. */
    private Runnable next;

    private boolean done;

    TypedPlace(Selection typed) {
      this.typed = typed;
      text = selected(typed);
      boolean[] made = new boolean[1];
      control.document().asOneStep(() -> made[0] = control.replace(typed.start(), typed.end(), ""));
      if (made[0]) {
        without = control.document().revision();
        // What is typed on comes after the link.
        place = new LinkPlace(Selection.at(typed.start()), false);
      } else {
        place = new LinkPlace(typed, false);
      }
    }

    @Override
    public boolean save(Consumer<Passage> then) {
      if (without < 0 || !place.maySave()) {
        return false;
      }
      place.save(then, this::leave);
      return true;
    }

    /** Whether nothing has changed since what was typed was taken away. */
    private boolean isUntouched() {
      return asked == opening && isReady() && control.document().revision() == without;
    }

    /** The same text as before, and the link as one step after it. */
    private void bringBack() {
      place.release();
      if (layer.keymap() == Keymap.VIM) {
        // All that is typed in its insert mode is one step, this too: an undo would take it all.
        control.replace(typed.start(), typed.start(), text);
      } else {
        control.undoText();
      }
      place = new LinkPlace(typed, false);
    }

    /** Does the last thing for it, once no letter is being composed: that is never interrupted. */
    private void end(Runnable last) {
      if (done || asked != opening) {
        return;
      }
      if (isComposing()) {
        next = () -> end(last);
        return;
      }
      done = true;
      last.run();
      chosenLinks.remove(this);
      writeChosenLink();
    }

    @Override
    public Optional<String> obstacle(String link) {
      return place.obstacle(link);
    }

    @Override
    public void insert(String link) {
      end(() -> {
        if (hasChoice || place.place().isEmpty()) {
          putBack(messages.text(hasChoice ? "editor.command.choice" : "editor.link.moved"));
          return;
        }
        if (isUntouched()) {
          bringBack();
        }
        place.insert(link);
      });
    }

    @Override
    public void leave(String why) {
      if (done && asked == opening && !why.isEmpty()) {
        layer.tell(why);
      }
      end(() -> putBack(why));
    }

    /** Leaves what was typed, without a list for it. */
    private void putBack(String why) {
      if (isUntouched()) {
        bringBack();
      } else if (without >= 0 && isReady()) {
        place.place().ifPresent(at -> place.write(at, text));
      }
      TextPoint start = place.range().start();
      place.leave(why);
      completer.dismiss(start);
    }
  }

  /**
   * Returns what a text becomes where it is pasted: an address over some words of one line is a
   * link with these words, if Org would read it as one there.
   */
  private String pasted(String text) {
    if (!preferences.editor().pasteAddressAsLink()) {
      return text;
    }
    Selection selection = control.selection();
    String words = selected(selection);
    Optional<String> address = WebAddress.alone(text);
    if (address.isEmpty()
        || passage == null
        || words.isBlank()
        || selection.start().line() != selection.end().line()
        || touchesLink(selection)) {
      return text;
    }
    // What is around the words stays around the link.
    String before = words.substring(0, words.indexOf(words.strip()));
    String after = words.substring(before.length() + words.strip().length());
    String link = LinkWriter.text(address.get(), words.strip());
    TextPoint start = selection.start().after(before);
    TextPoint end = start.after(words.strip());
    return mode.wouldRead(start, end, link) ? before + link + after : text;
  }

  /** Folds what is below a title whose triangle is clicked, or checks the box of an item. */
  private void signClicked(int line) {
    if (mode.isHeadline(line)) {
      mode.toggleFold(line);
      return;
    }
    Matcher item = BOX.matcher(control.document().line(line));
    if (item.lookingAt()) {
      // Drawn as on the page to read, it does what it does there, whatever the preferences say.
      toggleBox(new TextPoint(line, item.start(1) + 1));
    }
  }

  /**
   * Marks the task of a title done or opens it again, as elsewhere: in the file, whose text comes
   * back. So the text is saved first.
   */
  private void markClicked(int line) {
    if (!isReady() || !mode.isHeadline(line)) {
      return;
    }
    if (isModified() && !saving.isPossible()) {
      layer.tell(messages.text("page.task.save-first"));
      return;
    }
    int asked = opening;
    String text = control.document().line(line);
    int nth = headlinesBefore(line);
    saving.save((written, why) -> {
      if (asked != opening || passage == null) {
        return;
      }
      if (!written) {
        layer.tell(why);
        return;
      }
      // Its place among the headlines says which it is: a save adds lines, but no headline.
      List<EntryInfo> entries = passage.entries();
      if (nth < entries.size() && text.contains(entries.get(nth).title())) {
        onMark.accept(entries.get(nth));
      }
    });
  }

  private int headlinesBefore(int line) {
    return (int) IntStream.range(0, line).filter(mode::isHeadline).count();
  }

  /** Checks or unchecks the box that is clicked, unless the preferences want the caret there. */
  private boolean clicked(TextPoint point) {
    return preferences.editor().clickChecksBoxes() && toggleBox(point);
  }

  /** Checks or unchecks a box; the caret stays where it is in the text. */
  private boolean toggleBox(TextPoint point) {
    Matcher item = BOX.matcher(control.document().line(point.line()));
    if (!item.lookingAt()
        || point.column() <= item.start(1)
        || point.column() >= item.end(1)
        || !isReady()) {
      return false;
    }
    int offset = control.document().offsetOf(point);
    return maySay(input ->
        input.atCaret().list(list -> ListCommands.toggleCheckboxAt(list, offset, Change.TOGGLE)));
  }

  /**
   * Returns what runs a command once its question is answered. The answer is for the text as it is
   * now: if that has changed meanwhile, the command does nothing and says so.
   */
  private Consumer<Runnable> goingOn() {
    int asked = opening;
    long revision = control.document().revision();
    return command -> {
      if (asked != opening) {
        return;
      }
      control.requestFocus();
      // What an input method composes meanwhile is a change too, and is never interrupted.
      if (control.document().revision() == revision && !isComposing()) {
        command.run();
      } else {
        layer.tell(messages.text("editor.command.changed"));
      }
    };
  }

  /** What a command answers while the user is asked about the text: typing stays possible. */
  private Answer unlessAsked(Answer answer) {
    boolean changes =
        answer instanceof Answer.Edits(List<TextEdit> edits, _) && !edits.isEmpty()
            || answer instanceof Answer.Asks;
    return hasChoice && changes ? new Answer.Refused("editor.command.choice") : answer;
  }

  /** Whether a command may ask something now; says why if the text is in question itself. */
  private boolean mayAsk() {
    if (hasChoice && isReady()) {
      layer.tell(messages.text("editor.command.choice"));
    }
    return !hasChoice && isReady();
  }

  /** Whether an input method composes a text, which must not be interrupted. */
  public boolean isComposing() {
    return control.isComposing();
  }

  /** Whether the text can be changed now: what an input method composes is never interrupted. */
  private boolean isReady() {
    return passage != null && control.isEditable() && !isComposing();
  }

  /** Runs a command that the user has asked for by name. Returns what it asks first, if so. */
  private Optional<Question> say(Function<CommandInput, Answer> command) {
    if (!isReady()) {
      return Optional.empty();
    }
    Answer answer = unlessAsked(command.apply(input()));
    if (answer instanceof Answer.NothingToDo) {
      layer.tell(messages.text("editor.command.nothing"));
    }
    take(answer);
    return answer instanceof Answer.Asks(Question question)
        ? Optional.of(question)
        : Optional.empty();
  }

  /** Runs a command of a key that may mean something else; false if it does. */
  private boolean maySay(Function<CommandInput, Answer> command) {
    if (!isReady()) {
      return false;
    }
    Answer answer = unlessAsked(command.apply(input()));
    take(answer);
    return !(answer instanceof Answer.NothingToDo);
  }

  private CommandInput input() {
    TextDocument document = control.document();
    Selection selection = control.selection();
    return new CommandInput(
        passage,
        document.text(),
        new orgami.engine.editing.structure.Selection(
            document.offsetOf(selection.anchor()), document.offsetOf(selection.caret())),
        preferences);
  }

  private void take(Answer answer) {
    switch (answer) {
      case Answer.Edits(List<TextEdit> edits, var after) -> {
        if (edits.isEmpty()) {
          select(control.text(), after);
        } else {
          String result = new EditResult.Edits(edits, after).apply(control.text());
          if (replace(edits, result)) {
            select(result, after);
          }
        }
      }
      case Answer.Refused(String message) -> layer.tell(messages.text(message));
      case Answer.NothingToDo _, Answer.Asks _ -> {}
    }
  }

  /** Selects what a command answers; the lines may end otherwise than in its result. */
  private void select(String result, orgami.engine.editing.structure.Selection after) {
    control.select(pointAt(result, after.anchor()), pointAt(result, after.caret()));
  }

  private static TextPoint pointAt(String text, int offset) {
    int line = (int) text.chars().limit(offset).filter(c -> c == '\n').count();
    return new TextPoint(line, offset - text.lastIndexOf('\n', offset - 1) - 1);
  }

  /**
   * Makes the edits of a command as one step, and as one change: a list of thousands of items may
   * have an edit in each, and every change has the styles computed again. What was folded stays so,
   * unless the command has changed something in it.
   *
   * @param result the text after the edits
   * @return false if the editor does not make them
   */
  private boolean replace(List<TextEdit> edits, String result) {
    TextDocument document = control.document();
    KeptFolds folds = new KeptFolds(document, edits);
    String text = document.text();
    int start = edits.getFirst().start();
    int end = edits.getLast().end();
    String wanted = result;
    if (MixedEndings.isMixed(text)) {
      wanted = MixedEndings.restore(text, result);
      // With the break of the last line, which may be another one.
      int lineFeed = text.indexOf('\n', end);
      end = lineFeed < 0 ? text.length() : lineFeed + 1;
    }
    String changed = wanted.substring(start, wanted.length() - (text.length() - end));
    TextPoint from = document.pointAt(start);
    TextPoint to = document.pointAt(end);
    if (!control.replace(from, to, changed)) {
      return false;
    }
    mode.foldUnchanged(folds.hidden(document, from.after(changed)));
    return true;
  }

  /**
   * Makes changes in the text as if they were typed: one step, saved as what is typed is.
   *
   * @param edits in the order of the text, none on another one
   * @return false if the text cannot be changed now
   */
  public boolean type(List<TextEdit> edits) {
    if (passage == null || !isWritable() || !control.isEditable() || isComposing()) {
      return false;
    }
    StringBuilder result = new StringBuilder(text());
    for (TextEdit edit : edits.reversed()) {
      result.replace(edit.start(), edit.end(), edit.replacement());
    }
    control.document().seal();
    boolean typed = replace(edits, result.toString());
    control.document().seal();
    return typed;
  }

  // --- The text in the file is another one -----------------------------------

  /**
   * Takes the same passage from a later state of the file. The text that is typed stays; it may be
   * the same as in the file now.
   */
  public void rebase(Passage now) {
    passage = now;
    images.follow(passage);
    control.setLinesBefore(passage.linesBefore());
    mode.setSettings(this::settings);
    // What is typed from now on is undone without what the file has.
    control.document().seal();
    compare();
  }

  /**
   * Does the same after a save of this text, and takes the text as it was written, as one step that
   * can be undone. Only the lines that differ are replaced: the folds, the caret and what was
   * undone before stay.
   */
  public void take(Passage now) {
    take(now, now.text(), control.document()::asOneStep, true);
  }

  /**
   * Does the same when more was typed since: what is typed gets the lines that the save has added.
   *
   * @param typed with these lines
   */
  public void takeTyped(Passage now, String typed) {
    take(now, typed, control.document()::asOneStep, true);
  }

  /**
   * Does the same with a text that somebody else has written, at least in part. To undo it runs
   * what {@link #setOnReloadCrossed} was given: the text is then older than the file.
   *
   * @param now the passage as it is in the file
   */
  public void take(Passage now, String text) {
    take(now, text, control.document()::asReload, false);
  }

  /**
   * @param own whether it is this text, with no more than the lines that its save has added
   */
  private void take(Passage now, String text, Consumer<Runnable> step, boolean own) {
    rebase(now);
    if (text.equals(text())) {
      return;
    }
    Selection before = control.selection();
    TextDocument document = control.document();
    Map<Integer, String> folded = new TreeMap<>();
    document.foldHeaders().forEach(header -> folded.put(header, document.line(header)));
    String old = document.text();
    Map<LinkPlace, Selection> links = new LinkedHashMap<>();
    linkPlaces.forEach(link -> links.put(link, link.range()));
    int[][] offsets =
        links.values().stream()
            .map(at -> new int[] {document.offsetOf(at.start()), document.offsetOf(at.end())})
            .toArray(int[][]::new);
    int[][] places = new int[1][];
    crossing(
        () -> {
          step.accept(() -> places[0] = replaceLines(text));
          Selection after = moved(before, places[0]);
          if (!after.equals(control.selection())) {
            control.select(after.anchor(), after.caret());
          }
        },
        point -> moved(point, places[0]));
    Optional<InsertedLines> inserted =
        own || links.isEmpty() ? Optional.empty() : InsertedLines.between(old, text);
    int at = 0;
    for (var link : links.entrySet()) {
      int[] range = offsets[at++];
      link.getKey()
          .goTo(
              own
                  ? Optional.of(moved(link.getValue(), places[0]))
                  : inserted.flatMap(lines -> moved(range, lines)));
    }
    mode.foldAgain(
        folded.entrySet().stream()
            .filter(fold ->
                document
                    .line(places[0][fold.getKey()])
                    .stripTrailing()
                    .equals(fold.getValue().stripTrailing()))
            .map(fold -> places[0][fold.getKey()])
            .toList());
  }

  private Selection moved(Selection selection, int[] places) {
    return new Selection(moved(selection.anchor(), places), moved(selection.caret(), places));
  }

  private Optional<Selection> moved(int[] range, InsertedLines lines) {
    OptionalInt start = lines.now(range[0]);
    OptionalInt end = lines.now(range[1]);
    TextDocument document = control.document();
    return start.isEmpty() || end.isEmpty()
        ? Optional.empty()
        : Optional.of(
            new Selection(document.pointAt(start.getAsInt()), document.pointAt(end.getAsInt())));
  }

  private TextPoint moved(TextPoint point, int[] places) {
    return control.document().clamp(new TextPoint(places[point.line()], point.column()));
  }

  /**
   * Replaces the lines that differ.
   *
   * @return for each line there was, the one that is in its place
   */
  private int[] replaceLines(String wanted) {
    TextDocument document = control.document();
    int[] places = new int[document.lineCount()];
    List<LineDiff.Line> lines =
        LineDiff.between(SourceText.of(document.text()), SourceText.of(wanted)).lines();
    int old = 0;
    int now = 0;
    for (int at = 0; at < lines.size(); ) {
      if (lines.get(at).kind() == LineDiff.Kind.KEPT) {
        places[old++] = now++;
        at++;
        continue;
      }
      int removed = 0;
      int added = 0;
      StringBuilder text = new StringBuilder();
      for (; at < lines.size() && lines.get(at).kind() != LineDiff.Kind.KEPT; at++) {
        if (lines.get(at).kind() == LineDiff.Kind.REMOVED) {
          removed++;
        } else {
          added++;
          text.append(lines.get(at).text());
        }
      }
      for (int i = 0; i < removed; i++) {
        places[old + i] = now + Math.min(i, Math.max(added - 1, 0));
      }
      // A last line without a line break has no next one that it could end at.
      TextPoint end =
          now + removed < document.lineCount() ? new TextPoint(now + removed, 0) : document.end();
      // Not by the editor, which does not make every edit of a user: this is what the file has.
      document.replace(new TextPoint(now, 0), end, text.toString(), control.selection());
      old += removed;
      now += added;
    }
    if (old < places.length) {
      // The empty line after the last line break.
      places[old] = now;
    }
    return places;
  }

  // --- What must be known about the text -------------------------------------

  /** What can be done when the text in the file and the one that is typed have both changed. */
  public interface Choices {
    /** Puts the text of the file above the typed one, and saves both. */
    void keepBoth();

    /** Takes the text of the file. */
    void discard();
  }

  /**
   * Says that the text is another one in the file, and lets the user choose. It does not take the
   * keyboard: the user may be typing.
   *
   * @param inFile the passage as it is there now
   */
  public void tellConflict(Passage inFile, Choices choices) {
    List<NoteNotice.Action> actions = new ArrayList<>();
    if (CopyBelow.isPossible(inFile)) {
      actions.add(
          new NoteNotice.Action(messages.text("note-editor.conflict.both"), choices::keepBoth));
    }
    actions.add(
        new NoteNotice.Action(messages.text("note-editor.conflict.discard"), choices::discard));
    boolean compares = isComparing();
    actions.add(
        new NoteNotice.Action(
            messages.text(compares ? "note-editor.conflict.edit" : "note-editor.conflict.compare"),
            () -> {
              showComparison(!compares);
              tellConflict(inFile, choices);
              if (compares) {
                control.requestFocus();
              } else {
                notice.focus();
              }
            }));
    show(
        messages.text("note-editor.conflict.title"),
        messages.text(
            CopyBelow.isPossible(inFile)
                ? "note-editor.conflict.text"
                : "note-editor.conflict.text.file"),
        actions);
    hasChoice = true;
    if (compares) {
      differences.show(LineDiff.between(SourceText.of(inFile.text()), SourceText.of(text())));
    }
  }

  /**
   * Says that the entry is not in the file any more, or cannot be told from others.
   *
   * @param discard leaves the page; what is typed is lost
   */
  public void tellGone(Runnable discard) {
    showComparison(false);
    show(
        messages.text("note-editor.gone.title"),
        messages.text("note-editor.gone.text"),
        List.of(
            new NoteNotice.Action(messages.text("note-editor.gone.copy"), this::copyAll),
            new NoteNotice.Action(messages.text("note-editor.gone.discard"), discard)));
    hasChoice = true;
  }

  /**
   * Says why the text was not saved, and where the reason is in it.
   *
   * @param offset in {@link #text}
   * @param go whether the caret goes there: not if the user did not ask for the save
   */
  public void tellRefusal(String reason, int offset, boolean go) {
    TextPoint point = control.document().pointAt(offset);
    show(
        "",
        reason,
        List.of(
            new NoteNotice.Action(messages.text("note-editor.refused.show"), this::goToRefusal)));
    refused = control.document().mark(point, false);
    nameRefusal();
    if (go) {
      goToRefusal();
    }
  }

  private void nameRefusal() {
    if (refused != null) {
      int line = control.document().pointOf(refused).line();
      notice.setHeading(
          messages.text("note-editor.refused.title", messages.whole(control.numberOf(line))));
    }
  }

  /** Puts the caret where the text was refused, if it was; gives the text the keyboard. */
  public void goToRefusal() {
    if (refused != null) {
      control.moveTo(control.document().pointOf(refused));
    }
    control.requestFocus();
  }

  /** Puts the caret at a place of {@link #text}. */
  public void moveTo(int offset) {
    control.moveTo(control.document().pointAt(offset));
  }

  /** Selects a part of {@link #text}, and brings it into sight. */
  public void select(Span part) {
    control.select(
        control.document().pointAt(part.start()), control.document().pointAt(part.end()));
  }

  /** Puts the caret at the end of what is read on the page. */
  public void moveToEnd() {
    TextDocument document = control.document();
    int line = document.lineOfRow(document.rowCount() - 1);
    while (line > 0 && document.line(line).isBlank()) {
      line = document.lineOfRow(document.rowOfLine(line) - 1);
    }
    boolean folded = document.foldOf(line).isPresent();
    control.moveTo(
        folded || mode.isOfPage(line)
            ? document.endOf(line)
            : document.endOf(document.lineOfRow(document.rowCount() - 1)));
  }

  /** The place of the caret in the text of the file. */
  public int caretInFile() {
    return inFile(control.selection().caret());
  }

  private int inFile(TextPoint point) {
    int offset = control.document().offsetOf(point);
    return passage == null ? offset : passage.offsetInFile(offset);
  }

  /** Where the line of the caret is in {@link #node}, in sight or not. */
  public double caretY() {
    return control.getLayoutY() + control.caretY();
  }

  /**
   * Where the line of the caret is in the text in sight, for {@link #showCaretAt}; a third of the
   * way down if it is not in sight.
   */
  public double caretInText() {
    double y = control.caretY();
    return y >= 0 && y < control.getHeight() ? y : Math.floor(control.getHeight() / 3);
  }

  /** Where the page that was written last stood when it was left. */
  public Optional<Left> left() {
    return left;
  }

  /** Has the line of the caret at a height of the text, as far as the text can be scrolled. */
  public void showCaretAt(double y) {
    control.showCaretAt(y);
  }

  /** The titles whose sections are folded, by their places in the text of the file. */
  public Set<Integer> foldedInFile() {
    return mode.foldedHeadlines().stream()
        .map(line -> inFile(new TextPoint(line, 0)))
        .collect(Collectors.toSet());
  }

  /** Folds the sections whose titles are at places of {@link #text}. */
  public void foldAt(Collection<Integer> offsets) {
    mode.foldAgain(
        offsets.stream()
            .map(offset -> control.document().pointAt(offset).line())
            .filter(mode::isHeadline)
            .sorted(Comparator.reverseOrder())
            .toList());
  }

  /** Whether the user is told why the text was not saved, and that is still so. */
  public boolean isRefused() {
    return refused != null && passage != null && passage.problem(text(), preferences).isPresent();
  }

  /** Gives the keyboard to the choices that are offered. */
  public void focusNotice() {
    notice.focus();
  }

  public void clearNotice() {
    showComparison(false);
    forgetRefusal();
    hasChoice = false;
    notice.hide();
  }

  private void show(String heading, String text, List<NoteNotice.Action> actions) {
    forgetRefusal();
    hasChoice = false;
    notice.show(heading, text, actions);
  }

  private void forgetRefusal() {
    if (refused != null) {
      control.document().release(refused);
      refused = null;
    }
  }

  private void copyAll() {
    ClipboardContent content = new ClipboardContent();
    // With the plain line breaks that other applications expect, as for a selection.
    content.putString(text().replace("\r\n", "\n"));
    Clipboard.getSystemClipboard().setContent(content);
  }

  /** What differs between the text in the file and the one that is typed, and which is which. */
  private VBox comparison() {
    String inFile = messages.text("note-editor.compare.file");
    String mine = messages.text("note-editor.compare.mine");
    differences.setSides(messages.text("note-editor.compare"), inFile, mine);
    VBox.setVgrow(differences, Priority.ALWAYS);
    Label removed = new Label("\u2212 " + inFile);
    removed.getStyleClass().add("note-side-file");
    Label added = new Label("+ " + mine);
    added.getStyleClass().add("note-side-mine");
    VBox both = new VBox(new HBox(removed, added), differences);
    both.getStyleClass().add("note-comparison");
    // The list of the lines would keep it for itself.
    both.addEventFilter(KeyEvent.KEY_PRESSED, this::closeOnEscape);
    return both;
  }

  private boolean isComparing() {
    return page.getChildren().contains(comparison);
  }

  private void showComparison(boolean show) {
    if (show != isComparing()) {
      page.getChildren().set(page.getChildren().size() - 1, show ? comparison : control);
    }
  }

  // --- The keyboard ----------------------------------------------------------

  public void requestFocus() {
    control.requestFocus();
  }

  /** Whether the text has the keyboard. */
  public ReadOnlyBooleanProperty focusedProperty() {
    return control.focusedProperty();
  }

  public boolean canUndo() {
    return control.canUndo();
  }

  public boolean canRedo() {
    return control.canRedo();
  }

  public void undo() {
    control.undo();
  }

  public void redo() {
    control.redo();
  }
}
