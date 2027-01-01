package orgami.app.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.MessagePane;
import orgami.app.history.PastResults;
import orgami.app.i18n.Messages;
import orgami.app.journal.SearchWords.Read;
import orgami.app.model.EntryMatches;
import orgami.app.model.Filter;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.theme.Icon;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.Backlinks;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.query.DateField;
import orgami.engine.query.DateTest;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.Query;
import orgami.engine.query.QueryError;
import orgami.engine.query.QueryParser;
import orgami.engine.view.Views;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The search page of the journal layout (plan/UI.md §3 and §4): the field with the query, the kinds
 * of results, the results by day, the selected one as a page, and the keys. The keyboard stays in
 * the field while the arrows choose a result, as in the palette. As long as a query is not valid,
 * the results of the last valid one stay, faded. Of the kind Past it shows what git finds, while
 * that page and that kind are in sight only. Used on the JavaFX Application Thread.
 */
public final class FoundPage {
  private static final Log LOG = Log.of(FoundPage.class);
  private static final PseudoClass STALE = PseudoClass.getPseudoClass("stale");

  /** The kinds with their commands, in the order of the page. */
  public static final Map<CommandId, SearchKind> KINDS = Collections.unmodifiableMap(kinds());

  private final Messages messages;
  private final Background.Slot slot;
  private final SearchWords words;
  private final SearchField query;
  private final ListView<FoundRow> list = new ListView<>();
  private final FoundPreview preview;
  private final PastResults past;
  private final SearchSaving saving;
  private final Choices choices = new Choices();
  private final Label count = new Label();
  private final Label escape = new Label();
  private final StackPane message = new StackPane();
  private final Node start;
  private final Node help;
  private final Node startOfPast;
  private final FoundPane pane;
  private final ObjectProperty<SearchKind> kind =
      new SimpleObjectProperty<>(this, "kind", SearchKind.ALL);
  private final ReadOnlyBooleanWrapper savable = new ReadOnlyBooleanWrapper(this, "savable");
  private final ReadOnlyObjectWrapper<Optional<FoundRow>> selected =
      new ReadOnlyObjectWrapper<>(this, "selected", Optional.empty());

  private Consumer<FoundRow> onOpen = _ -> {};
  private Consumer<String> onSearch = _ -> {};
  private Runnable onLeave = () -> {};
  private BiConsumer<FoundRow, Node> onMenu = (_, _) -> {};
  private BiConsumer<ViewPreferences, Consumer<String>> onSave = (_, _) -> {};

  /** The last valid query with what it was asked of; null before there is one. */
  private Asked asked;

  /** What the window has asked for last; null before, and after a new start. */
  private Shown shown;

  /** What was found for it. */
  private FoundRows found = FoundRows.NONE;

  private FoundWords said;

  /** Whether what is shown is not what was asked for yet. */
  private boolean busy;

  private boolean failed;

  /** Whether the user has chosen a line since the query was changed. */
  private boolean moved;

  /** Whether Enter was pressed before the results were there. */
  private boolean opens;

  /** Whether the query in the field has an error, which is said in place of the result. */
  private boolean wrong;

  /** Whether the selected result is shown as a page. */
  private boolean previews = true;

  private KeysLine.Key previewKey;
  private KeysLine keysLine;

  /** Whether the lines are being replaced, during which no line is chosen by the user. */
  private boolean replacing;

  /**
   * @param text the query, in the search language
   */
  private record Asked(String text, Filter filter, SessionState state) {
    /** The text may come from the files (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Asked[length=" + text.length() + "]";
    }
  }

  /**
   * @param text as it was typed
   */
  private record Shown(String text, Filter filter, SessionState state) {
    @Override
    public String toString() {
      return "Shown[length=" + text.length() + "]";
    }
  }

  /** The results with the place of the entry that was selected among them. */
  private record Answer(FoundRows rows, Optional<EntryInfo> selected) {}

  /**
   * @param overlay what lies over the content of the window
   * @param past shows the kind Past
   */
  public FoundPage(
      Background background,
      Commands commands,
      StackPane overlay,
      PastResults past,
      Messages messages) {
    this.past = past;
    this.messages = messages;
    this.slot = background.slot();
    this.words = new SearchWords(messages);
    this.query = new SearchField(overlay, words, messages);
    this.preview = new FoundPreview(background, messages);
    this.saving = new SearchSaving(messages, savable, this::focusField);

    query.setOnTyping(() -> {
      past.stop();
      slot.cancel();
      busy = true;
      moved = false;
      opens = false;
    });
    query.setOnSearch(text -> onSearch.accept(text));
    query.field().textProperty().addListener((_, _, _) -> showEscape());

    makeChoices(commands);
    saving.setTaken(name ->
        Views.of(asked.state().preferences()).stream().anyMatch(view -> view.name().equals(name)));
    saving.setOnSave((name, refused) -> onSave.accept(view(name), refused));
    saving
        .visibleProperty()
        .subscribe(value -> {
          choices.setVisible(!value);
          showEscape();
        });

    list.getStyleClass().add("found-list");
    list.setAccessibleText(messages.text("search.page.results"));
    list.setFocusTraversable(false);
    list.setPlaceholder(new Region());
    list.setCellFactory(_ -> {
      FoundCell cell = new FoundCell(() -> said);
      cell.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> clicked(cell, event));
      cell.setOnContextMenuRequested(event -> {
        if (cell.getItem() != null) {
          onMenu.accept(cell.getItem(), cell);
          event.consume();
        }
      });
      return cell;
    });
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, _) -> {
          if (!replacing) {
            showSelected();
          }
        });

    this.start =
        new MessagePane(
            messages.text("search.page.help.title"), messages.text("search.page.help.text"));
    this.help =
        new MessagePane(messages.text("search.help.title"), messages.text("search.help.text"));
    this.startOfPast =
        new MessagePane(messages.text("past.help.title"), messages.text("past.help.text"));
    message.setMouseTransparent(true);
    StackPane results = new StackPane(list, message, past);
    results.setMinSize(0, 0);

    this.pane = new FoundPane(query, results, preview, choices, saving, keys());
    pane.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
    preview.focusWithinProperty().addListener((_, _, _) -> showEscape());
    preview.setOnOpen(row -> onOpen.accept(row));
    past.statusProperty().addListener((_, _, _) -> tellPast());
    past.spokenProperty().addListener((_, _, _) -> tellPast());
    start(SearchPreferences.DEFAULTS);
  }

  private static Map<CommandId, SearchKind> kinds() {
    Map<CommandId, SearchKind> all = new LinkedHashMap<>();
    all.put(CommandId.SEARCH_ALL, SearchKind.ALL);
    all.put(CommandId.SEARCH_AGENDA, SearchKind.AGENDA);
    all.put(CommandId.SEARCH_TASKS, SearchKind.TASKS);
    all.put(CommandId.SEARCH_NOTES, SearchKind.NOTES);
    all.put(CommandId.SEARCH_LINKS, SearchKind.LINKS);
    all.put(CommandId.SEARCH_JOURNAL, SearchKind.JOURNAL);
    all.put(CommandId.SEARCH_PAST, SearchKind.PAST);
    return all;
  }

  public Node node() {
    return pane;
  }

  /** The field with the query, as it is typed. */
  public TextField field() {
    return query.field();
  }

  /** The lines of the results. */
  public ListView<FoundRow> list() {
    return list;
  }

  // --- What the window does --------------------------------------------------

  /** Receives what was typed, also when it is blank; the window then calls {@link #show}. */
  public void setOnSearch(Consumer<String> action) {
    onSearch = action;
  }

  /** Sets what goes to a result where it lives. */
  public void setOnOpen(Consumer<FoundRow> action) {
    onOpen = action;
  }

  /**
   * Sets what goes to a result where it lives and has it edited there, from an offset of its file.
   */
  public void setOnEdit(BiConsumer<FoundRow, OptionalInt> action) {
    preview.setOnEdit(action);
  }

  /** Sets what goes to the file of a result. */
  public void setOnFile(Consumer<Path> action) {
    preview.setOnFile(action);
  }

  /** Sets what goes to a place that links to a result. */
  public void setOnGo(BiConsumer<Path, Optional<EntryInfo>> action) {
    preview.setOnGo(action);
  }

  /** Sets what follows a link of the preview. */
  public void setOnFollow(BiConsumer<FoundRow, PageRequest.Follow> action) {
    preview.setOnFollow(action);
  }

  /** Sets what goes to the day of a date of the preview. */
  public void setOnDay(Consumer<LocalDate> action) {
    preview.setOnDay(action);
  }

  /** The user leaves the search. */
  public void setOnLeave(Runnable action) {
    onLeave = action;
  }

  /** Sets what shows the menu of a result beside its line. */
  public void setOnMenu(BiConsumer<FoundRow, Node> action) {
    onMenu = action;
  }

  /** Receives the view to add to the preferences, and what to tell why this was not possible. */
  public void setOnSave(BiConsumer<ViewPreferences, Consumer<String>> action) {
    onSave = action;
  }

  /** Sets what knows the links to a place; see {@link #linksFound}. */
  public void setBacklinks(Function<WorkspaceContent, Optional<Backlinks>> value) {
    preview.setBacklinks(value);
  }

  /** The links of the files are found: those to the result are listed. */
  public void linksFound() {
    preview.listLinks();
  }

  /** Whether the query shown is one that can be saved. */
  public ReadOnlyBooleanProperty savableProperty() {
    return savable.getReadOnlyProperty();
  }

  /** What is shown of what is found. */
  public ObjectProperty<SearchKind> kindProperty() {
    return kind;
  }

  /** The result that Enter opens. */
  public ReadOnlyObjectProperty<Optional<FoundRow>> selectedProperty() {
    return selected.getReadOnlyProperty();
  }

  /** The line of that result, or the page if it is out of sight. */
  public Node selectedNode() {
    return list.lookupAll(".found-row").stream()
        .filter(node -> node instanceof FoundCell cell && cell.isSelected() && !cell.isEmpty())
        .findFirst()
        .orElse(pane);
  }

  /** Whether the results are those of the query in the field, and of the files. */
  public boolean isReady() {
    return !busy && !query.isPending() && !(isPast() && past.runningProperty().get());
  }

  /** Whether the results could not be found; the log says why. */
  public boolean hasFailed() {
    return failed;
  }

  /** Starts a search that has nothing in common with the last one. */
  public void start(SearchPreferences preferences) {
    slot.cancel();
    query.stop();
    past.clear();
    shown = null;
    asked = null;
    found = FoundRows.none("", found.links());
    kind.set(SearchKind.valueOf(preferences.kind().name()));
    moved = false;
    opens = false;
    busy = false;
    saving.close();
    list.getItems().clear();
    arrange();
    showSelected();
  }

  /** The page is left: git looks for nothing more. What it has found is there when it is back. */
  public void leave() {
    past.stop();
  }

  /** Gives the keyboard to the field, with all that is in it selected. */
  public void focusField() {
    field().requestFocus();
    field().selectAll();
  }

  /** Returns what was typed as the search language writes it, for a page that reads no other. */
  public String inLanguage(String text) {
    return words.read(text).query();
  }

  /** Shows what a query finds now. */
  public void show(String text, Filter filter, SessionState state) {
    query.show(text);
    slot.cancel();
    shown = new Shown(text, filter, state);
    previews = state.preferences().search().preview();
    keysLine.setInUse(previewKey, previews && !isPast());
    if (query.isPending()) {
      // Another one is being typed.
      return;
    }
    if (isPast()) {
      showPast(text, state);
      return;
    }
    Read read = words.read(text);
    if (text.isBlank()) {
      asked = null;
      said = new FoundWords(messages, state);
      found = FoundRows.none("", found.links());
      busy = false;
      wrong = false;
      savable.set(false);
      saving.close();
      query.mark(Optional.empty());
      showRows(Optional.empty());
      return;
    }
    busy = true;
    Asked now = new Asked(read.query(), filter, state);
    if (asked != null && !asked.text().equals(now.text())) {
      // The name was for another query.
      saving.close();
    }
    switch (QueryParser.parse(read.query(), state.preferences().properties())) {
      case ParsedQuery.Valid _ -> {
        asked = now;
        wrong = false;
        savable.set(true);
        query.mark(Optional.empty());
        load();
      }
      case ParsedQuery.Invalid(QueryError error) -> {
        opens = false;
        wrong = true;
        savable.set(false);
        query.mark(Optional.of(read.inTyped(error)));
        if (asked == null) {
          busy = false;
          said = new FoundWords(messages, state);
          showRows(Optional.empty());
        } else {
          asked = new Asked(asked.text(), filter, state);
          load();
        }
      }
    }
  }

  /** The words are no query here, so none is wrong, and none makes a view. */
  private void showPast(String text, SessionState state) {
    busy = false;
    wrong = false;
    savable.set(false);
    saving.close();
    query.mark(Optional.empty());
    said = new FoundWords(messages, state);
    past.search(text, state);
    arrange();
    showSelected();
    tellPast();
  }

  private boolean isPast() {
    return kind.get() == SearchKind.PAST;
  }

  /** Has the results in sight that the kind has. */
  private void arrange() {
    boolean isPast = isPast();
    past.setVisible(isPast);
    if (isPast) {
      list.setVisible(false);
      boolean blank = shown == null || shown.text().isBlank();
      message.getChildren().setAll(blank ? List.of(startOfPast) : List.of());
      past.setVisible(!blank);
    }
    keysLine.setInUse(previewKey, previews && !isPast);
  }

  private void tellPast() {
    if (isPast()) {
      count.setText(past.statusProperty().get());
      String spoken = past.spokenProperty().get();
      field().setAccessibleHelp(spoken.isEmpty() ? null : spoken);
    }
  }

  private void kindChanged(SearchKind before, SearchKind now) {
    saving.close();
    if (before != SearchKind.PAST && now != SearchKind.PAST) {
      showRows(selected.get().flatMap(FoundRow::entry));
      return;
    }
    if (now != SearchKind.PAST) {
      past.stop();
    }
    arrange();
    if (shown == null) {
      showSelected();
    } else {
      show(shown.text(), shown.filter(), shown.state());
    }
  }

  private void load() {
    Asked wanted = asked;
    FoundRows before = found;
    Optional<EntryInfo> entry = selected.get().flatMap(FoundRow::entry);
    slot.submit(
        () ->
            new Answer(
                FoundRows.find(wanted.text(), wanted.filter(), wanted.state(), messages, before),
                entry.flatMap(one ->
                    EntryMatches.between(
                            List.of(one),
                            wanted.state().content().outline(one.file().path()).stream().toList())
                        .now(one))),
        answer -> {
          busy = false;
          failed = false;
          found = answer.rows();
          said = new FoundWords(messages, wanted.state());
          showRows(answer.selected());
          if (saving.isOpen()) {
            saving.setNotice(ofView());
          }
          if (opens) {
            opens = false;
            open();
          }
        },
        failure -> {
          // The message of an exception may contain a text of a file.
          LOG.error("A search could not be made: {0}", LogValue.type(failure));
          busy = false;
          opens = false;
          failed = true;
        });
  }

  // --- The results -----------------------------------------------------------

  /**
   * Replaces the lines. The result that the user has chosen stays selected if it is still there;
   * else the first one is.
   *
   * @param entry what the selected entry is in the present files
   */
  private void showRows(Optional<EntryInfo> entry) {
    List<FoundRow> rows = found.of(kind.get());
    Optional<FoundRow> before = selected.get();
    int place = list.getSelectionModel().getSelectedIndex();
    int row = 0;
    if (moved && before.isPresent()) {
      Path file = before.get().file().file().path();
      row = Math.clamp(place, 0, Math.max(0, rows.size() - 1));
      for (int i = 0; i < rows.size(); i++) {
        FoundRow one = rows.get(i);
        if (before.get().entry().isPresent()
            ? one.entry().equals(entry)
            : one.entry().isEmpty() && one.file().file().path().equals(file)) {
          row = i;
          break;
        }
      }
    }
    replacing = true;
    list.getItems().setAll(rows);
    replacing = false;
    select(row);
    showSelected();
    list.pseudoClassStateChanged(STALE, wrong);
    boolean blank = asked == null && !wrong;
    message
        .getChildren()
        .setAll(
            blank
                ? List.of(start)
                : asked == null ? List.of(help) : rows.isEmpty() ? List.of(nothing()) : List.of());
    list.setVisible(!rows.isEmpty());
    count.setText(
        blank || asked == null
            ? ""
            : wrong
                ? messages.text("search.stale")
                : messages.count("search.page.count", rows.size()));
  }

  private Node nothing() {
    return new MessagePane(
        found.problems().isEmpty()
            ? messages.text("search.page.none")
            : String.join("\n", found.problems()),
        "");
  }

  private void showSelected() {
    FoundRow row = isPast() ? null : list.getSelectionModel().getSelectedItem();
    selected.set(Optional.ofNullable(row));
    preview.show(row, asked == null ? null : asked.state(), said);
    pane.setPreviewed(previews && row != null);
    if (!wrong && !isPast()) {
      // A screen reader stays in the field: it tells what Enter would open.
      field().setAccessibleHelp(row == null ? null : said.spoken(row));
    }
  }

  private void select(int index) {
    if (list.getItems().isEmpty()) {
      list.getSelectionModel().clearSelection();
      return;
    }
    int row = Math.clamp(index, 0, list.getItems().size() - 1);
    list.getSelectionModel().clearAndSelect(row);
    int lines = lines();
    int top = firstInSight();
    if (row < top || row >= top + lines) {
      list.scrollTo(row < top ? row : row - lines + 1);
    }
  }

  /** How many whole lines there is room for. */
  private int lines() {
    double height = list.getFixedCellSize();
    return height > 0 ? Math.max(1, (int) (list.getHeight() / height)) : 1;
  }

  private int firstInSight() {
    return list.lookupAll(".found-row").stream()
        .filter(node -> node instanceof FoundCell cell && !cell.isEmpty() && cell.getLayoutY() > -1)
        .mapToInt(node -> ((FoundCell) node).getIndex())
        .min()
        .orElse(0);
  }

  private void move(int step) {
    if (!list.getItems().isEmpty()) {
      moved = true;
      select(list.getSelectionModel().getSelectedIndex() + step);
    }
  }

  private void clicked(FoundCell cell, MouseEvent event) {
    if (cell.isEmpty() || event.getButton() != MouseButton.PRIMARY) {
      return;
    }
    moved = true;
    if (event.getClickCount() == 2) {
      open();
    }
  }

  private void open() {
    selected.get().ifPresent(row -> onOpen.accept(row));
  }

  // --- The keys --------------------------------------------------------------

  private void keyPressed(KeyEvent event) {
    if (event.isShortcutDown()
        || event.isAltDown()
        || event.isControlDown()
        || event.isShiftDown()) {
      return;
    }
    if (event.getCode() == KeyCode.ESCAPE) {
      escape();
    } else if (!field().isFocused() || !takeInField(event.getCode())) {
      return;
    }
    event.consume();
  }

  private boolean takeInField(KeyCode code) {
    switch (code) {
      case UP -> step(-1);
      case DOWN -> step(1);
      case PAGE_UP -> step(1 - (isPast() ? past.lines() : lines()));
      case PAGE_DOWN -> step((isPast() ? past.lines() : lines()) - 1);
      case ENTER -> {
        query.flush();
        if (isPast()) {
          past.open();
        } else if (busy) {
          opens = true;
        } else if (!wrong) {
          open();
        }
      }
      default -> {
        return false;
      }
    }
    return true;
  }

  private void step(int lines) {
    if (isPast()) {
      past.move(lines);
    } else {
      move(lines);
    }
  }

  private void escape() {
    if (saving.isOpen()) {
      saving.close();
      focusField();
    } else if (preview.isFocusWithin()) {
      field().requestFocus();
      field().end();
    } else if (!field().getText().isEmpty()) {
      field().requestFocus();
      field().clear();
    } else {
      onLeave.run();
    }
  }

  private void showEscape() {
    escape.setText(
        messages.text(
            saving.isOpen()
                ? "search.save.cancel"
                : preview.isFocusWithin()
                    ? "search.page.key.back"
                    : field().getText().isEmpty()
                        ? "search.page.key.leave"
                        : "search.page.key.clear"));
  }

  private Region keys() {
    showEscape();
    previewKey =
        new KeysLine.Key(
            List.of(cap("search.page.key.tab")),
            new Label(messages.text("search.page.key.preview")));
    keysLine =
        new KeysLine(
            List.of(
                new KeysLine.Key(
                    List.of(
                        cap(Icon.UP, "search.page.key.up"), cap(Icon.DOWN, "search.page.key.down")),
                    new Label(messages.text("search.page.key.browse"))),
                new KeysLine.Key(
                    List.of(cap("search.page.key.enter")),
                    new Label(messages.text("search.page.key.open"))),
                previewKey,
                new KeysLine.Key(List.of(cap("search.page.key.escape")), escape)),
            count);
    return keysLine;
  }

  private Label cap(Icon icon, String key) {
    Label cap = new Label("", icon.node());
    cap.setAccessibleText(messages.text(key));
    return cap;
  }

  private Label cap(String key) {
    return new Label(messages.text(key));
  }

  // --- The kinds, the view ---------------------------------------------------

  private void makeChoices(Commands commands) {
    choices.getStyleClass().add("found-choices");
    HBox kinds = new HBox();
    kinds.getStyleClass().add("found-kinds");
    kinds.setAccessibleRole(AccessibleRole.TOOL_BAR);
    kinds.setAccessibleText(messages.text("search.page.kinds"));
    List<ToggleButton> buttons = new ArrayList<>();
    KINDS.forEach((id, one) -> {
      Command command = commands.get(id);
      ToggleButton button = new ToggleButton(messages.text("search.page.kind." + id.action()));
      bind(button, command);
      // The page decides which button is selected, not the click.
      button.setOnAction(_ -> {
        button.setSelected(kind.get() == one);
        command.run();
      });
      kind.subscribe(now -> button.setSelected(now == one));
      buttons.add(button);
    });
    kinds.getChildren().setAll(buttons);
    kinds.setMinWidth(Region.USE_PREF_SIZE);
    kind.addListener((_, before, now) -> kindChanged(before, now));

    Button save = new Button(messages.text("search.page.save"), Icon.BOOKMARK.node());
    save.getStyleClass().add("quiet-button");
    bind(save, commands.get(CommandId.SAVE_SEARCH));
    save.setAccessibleText(messages.text("search.page.save"));
    Region between = new Region();
    HBox.setHgrow(between, Priority.ALWAYS);
    choices.save = save;
    choices.getChildren().addAll(kinds, between, save);
    Tooltip.install(save, new Tooltip(messages.text("search.page.save")));
    choices.widthProperty().subscribe(_ -> fit(kinds, save));
    kinds.widthProperty().subscribe(_ -> fit(kinds, save));
    save.fontProperty().subscribe(_ -> fit(kinds, save));
  }

  /**
   * Shows the words of the button while the kinds leave room for them, else its sign alone: its
   * words are then in its tooltip and in what a screen reader says. They are never cut.
   */
  private void fit(HBox kinds, Button save) {
    if (choices.getWidth() <= 0) {
      return;
    }
    save.setContentDisplay(ContentDisplay.LEFT);
    save.applyCss();
    double room =
        choices.getWidth()
            - choices.snappedLeftInset()
            - choices.snappedRightInset()
            - kinds.prefWidth(-1)
            - 2 * choices.getSpacing();
    if (save.prefWidth(-1) > room) {
      save.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    }
  }

  /** The kinds, then the button that saves, which has no words where they do not fit. */
  private static final class Choices extends HBox {
    private Button save;

    @Override
    protected void layoutChildren() {
      Text words = new Text(save.getText());
      words.setFont(save.getFont());
      double wide =
          save.snappedLeftInset()
              + save.getGraphic().prefWidth(-1)
              + save.getGraphicTextGap()
              + words.getLayoutBounds().getWidth()
              + save.snappedRightInset();
      double others =
          snappedLeftInset()
              + getChildren().getFirst().prefWidth(-1)
              + 2 * getSpacing()
              + snappedRightInset();
      save.setContentDisplay(
          Math.ceil(others) + Math.ceil(wide) <= getWidth()
              ? ContentDisplay.LEFT
              : ContentDisplay.GRAPHIC_ONLY);
      super.layoutChildren();
    }
  }

  private static void bind(ButtonBase button, Command command) {
    button.disableProperty().bind(command.disabled());
    button.setAccessibleText(command.title());
    button.setTooltip(new Tooltip(command.description()));
    button.setOnAction(_ -> command.run());
  }

  /** Shows the results of one kind; the query stays. */
  public void choose(SearchKind wanted) {
    kind.set(wanted);
  }

  /** Asks for the name of the view that the search becomes. */
  public void startSaving() {
    if (savable.get()) {
      saving.open(ofView());
    }
  }

  /** Says what the view will have if that is not all that is in sight. */
  private String ofView() {
    if (kind.get() == SearchKind.LINKS) {
      return messages.text("search.page.save.links");
    }
    List<FoundRow> rows = found.of(kind.get());
    long listed = rows.stream().filter(this::isListed).count();
    return listed == rows.size()
        ? ""
        : messages.text(listed == 0 ? "search.page.save.files.none" : "search.page.save.files");
  }

  /** Whether a view can have a result: neither a file nor what is in an area out of the lists. */
  private boolean isListed(FoundRow row) {
    return row.entry().isPresent()
        && asked.state().content().listed().file(row.file().file().path()).isPresent();
  }

  /**
   * Returns the view that has the entries in sight: that of the query, by day, with the filters of
   * the sidebar and what the kind says of an entry. A view has entries only, and no query says that
   * an entry has a link.
   */
  private ViewPreferences view(String name) {
    ViewPreferences view = FoundRows.view(narrowed());
    ViewPreferences filtered = asked.filter().in(view, asked.state().preferences());
    return new ViewPreferences(name, Optional.empty(), filtered.blocks());
  }

  private String narrowed() {
    if (!(QueryParser.parse(asked.text(), asked.state().preferences().properties())
        instanceof ParsedQuery.Valid(Query whole))) {
      return asked.text();
    }
    Optional<Query> of =
        switch (kind.get()) {
          case ALL, LINKS, PAST -> Optional.empty();
          case AGENDA -> Optional.of(dated(whole));
          case TASKS -> Optional.of(new Query.State(Query.State.Status.ANY));
          case NOTES -> inNotes();
          case JOURNAL -> inJournal();
        };
    if (of.isEmpty()) {
      return asked.text();
    }
    List<Query> parts =
        new ArrayList<>(whole instanceof Query.And(List<Query> all) ? all : List.of(whole));
    parts.add(of.get());
    return new Query.And(parts).print();
  }

  /** An entry has a day by an active date, or by another one that the query asks for. */
  private static Query dated(Query whole) {
    List<Query> dates =
        Stream.of(DateField.ACTIVE, DateField.CLOSED, DateField.INACTIVE)
            .filter(field -> field == DateField.ACTIVE || asksFor(whole, field))
            .<Query>map(field -> new Query.Dated(field, DateTest.Presence.ANY))
            .toList();
    return dates.size() == 1 ? dates.getFirst() : new Query.Or(dates);
  }

  /** The folders of the notes, by their names; the whole workspace needs no condition. */
  private Optional<Query> inNotes() {
    return inFolders(asked.state().preferences().notes().roots().stream());
  }

  /** The folders of the notes of the days and of the periods, and the files of their trees. */
  private Optional<Query> inJournal() {
    NotePreferences notes = asked.state().preferences().notes();
    List<String> folders = new ArrayList<>();
    List<String> files = new ArrayList<>();
    switch (notes.daily().mode()) {
      case OFF -> {}
      case FILE_PER_DAY -> folders.add(notes.daily().directory());
      case DATETREE -> files.add(notes.daily().datetreeFile());
    }
    for (NotePeriod period : NotePeriod.values()) {
      switch (notes.of(period).mode()) {
        case OFF -> {}
        case FILE -> folders.add(notes.of(period).directory());
        case DATETREE -> files.add(notes.of(period).datetreeFile());
      }
    }
    List<Query> all = new ArrayList<>(inFolders(folders.stream().distinct()).stream().toList());
    files.stream().distinct().map(Query.InFile::new).forEach(all::add);
    return all.size() < 2 ? all.stream().findFirst() : Optional.of(new Query.Or(all));
  }

  private static Optional<Query> inFolders(Stream<String> names) {
    List<Query> folders =
        names
            .map(root -> Path.of(root).normalize().toString().replace('\\', '/'))
            .<Query>map(root -> new Query.InFile(root.isEmpty() ? "*" : root + "/"))
            .toList();
    return folders.size() < 2 ? folders.stream().findFirst() : Optional.of(new Query.Or(folders));
  }

  private static boolean asksFor(Query query, DateField field) {
    return switch (query) {
      case Query.And(List<Query> parts) -> parts.stream().anyMatch(part -> asksFor(part, field));
      case Query.Or(List<Query> parts) -> parts.stream().anyMatch(part -> asksFor(part, field));
      case Query.Not(Query part) -> asksFor(part, field);
      case Query.Dated(DateField one, _) -> one == field;
      default -> false;
    };
  }
}
