package orgami.app.history;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.model.FileNames;
import orgami.app.session.SessionState;
import orgami.app.theme.Icon;
import orgami.app.work.Background;
import orgami.engine.git.GitException;
import orgami.engine.git.Listing;
import orgami.engine.history.PastSearch;
import orgami.engine.preferences.SearchPreferences;
import orgami.orgcore.text.Span;
import orgami.store.WorkspaceSettings;

/**
 * The versions of the notes in which some words came or went, newest first: what the search page
 * shows of the kind Past. They come one by one while git looks for them. The keyboard stays where
 * the words are typed; that page calls {@link #move} and {@link #open}. Used on the JavaFX
 * Application Thread.
 *
 * <p>Invariants:
 *
 * <ul>
 *   <li>One search runs at most. Another one, {@link #clear} and {@link #stop} end its git at once,
 *       and nothing of it is shown afterwards.
 *   <li>The same words are looked for again only if the search was ended before its time, or if the
 *       preferences or the folder have changed.
 *   <li>What was found is in memory only.
 * </ul>
 */
public final class PastResults extends VBox {
  /**
   * What is looked for, and where.
   *
   * @param most how many results at most
   */
  private record Asked(
      String words, SearchPreferences letters, Optional<WorkspaceSettings> where, int most) {
    /** Without the words. */
    @Override
    public String toString() {
      return "Asked[length=" + words.length() + "]";
    }
  }

  /** One search, from its start in the background to its end. */
  private static final class Run {
    private final FolderPast past;
    private FolderPast.Search search;
    private boolean closed;

    Run(PastFolder folder) {
      past = new FolderPast(folder);
    }

    synchronized FolderPast.Search take(FolderPast.Search made) throws GitException {
      if (closed) {
        made.close();
        throw new GitException(GitException.Kind.INTERRUPTED);
      }
      search = made;
      return made;
    }

    synchronized void close() {
      closed = true;
      if (search != null) {
        search.close();
      }
      past.close();
    }
  }

  /** What the background says of a search: a result, or else its end. */
  private record Step(
      Optional<FolderPast.Hit> hit,
      Optional<FolderPast.Nothing> nothing,
      Optional<Listing.Stop> stopped) {}

  private final Messages messages;
  private final Clock clock;
  private final Function<SessionState, Optional<PastFolder>> folders;
  private final Background.Slot searching;
  private final Background.Slot opening;
  private final ListView<FolderPast.Hit> list = new ListView<>();
  private final StackPane message = new StackPane();
  private final Label limit = new Label();
  private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper(this, "running");
  private final ReadOnlyStringWrapper status = new ReadOnlyStringWrapper(this, "status", "");
  private final ReadOnlyStringWrapper spoken = new ReadOnlyStringWrapper(this, "spoken", "");

  private Consumer<PastTarget> onOpen = _ -> {};
  private Optional<Asked> asked = Optional.empty();
  private Optional<PastFolder> folder = Optional.empty();
  private List<Path> roots = List.of();
  private PastWords words;

  /** Null while none runs. */
  private Run run;

  /** Whether the first result is to be opened as soon as it is there. */
  private boolean opens;

  /**
   * @param folders gives the folder to look in; empty if none is open
   */
  public PastResults(
      Background background,
      Messages messages,
      Clock clock,
      Function<SessionState, Optional<PastFolder>> folders) {
    this.messages = messages;
    this.clock = clock;
    this.folders = folders;
    this.searching = background.slot();
    this.opening = background.slot();
    this.words = new PastWords(messages, LocalDate.now(clock), clock.getZone());
    getStyleClass().add("past-results");
    list.getStyleClass().addAll("found-list", "past-list");
    list.setAccessibleText(messages.text("past.results"));
    list.setFocusTraversable(false);
    list.setPlaceholder(new Region());
    list.setCellFactory(_ -> {
      Cell cell = new Cell();
      cell.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> clicked(cell, event));
      return cell;
    });
    list.getSelectionModel()
        .selectedItemProperty()
        .subscribe(hit -> spoken.set(hit == null ? "" : spoken(hit)));
    message.setMouseTransparent(true);
    limit.getStyleClass().add("past-limit");
    limit.setWrapText(true);
    limit.setMinHeight(USE_PREF_SIZE);
    StackPane results = new StackPane(list, message);
    results.setMinSize(0, 0);
    VBox.setVgrow(results, Priority.ALWAYS);
    getChildren().addAll(results, limit);
    setMinSize(0, 0);
    showMessage("");
    sayLimit("");
  }

  /** Sets what opens a version that was found. */
  public void setOnOpen(Consumer<PastTarget> action) {
    onOpen = action;
  }

  /** Whether git still looks. */
  public ReadOnlyBooleanProperty runningProperty() {
    return running.getReadOnlyProperty();
  }

  /** How many results there are, in words, and whether more may come. */
  public ReadOnlyStringProperty statusProperty() {
    return status.getReadOnlyProperty();
  }

  /** The result that {@link #open} opens, for a screen reader; blank if there is none. */
  public ReadOnlyStringProperty spokenProperty() {
    return spoken.getReadOnlyProperty();
  }

  /** The lines, for tests. */
  ListView<?> list() {
    return list;
  }

  // --- The search ---------------------------------------------------------------

  /**
   * Looks for words exactly as they are, with the letters of the search page. Nothing happens if
   * they are those of the results that are there.
   *
   * @param text blank for nothing
   */
  public void search(String text, SessionState state) {
    if (text.isBlank()) {
      clear();
      return;
    }
    Optional<PastFolder> where = folders.apply(state);
    Asked wanted =
        new Asked(
            text.strip(),
            state.preferences().search(),
            where.map(PastFolder::settings),
            state.preferences().history().searchResults());
    if (asked.equals(Optional.of(wanted))) {
      return;
    }
    clear();
    if (where.isEmpty()) {
      return;
    }
    asked = Optional.of(wanted);
    folder = where;
    roots = state.content().roots();
    words = new PastWords(messages, state.today(), clock.getZone());
    run = new Run(where.get());
    running.set(true);
    showMessage(messages.text("past.searching"));
    say();
    PastSearch.Limits limits = PastSearch.Limits.of(state.preferences().history());
    Run started = run;
    searching.submit(
        () -> {
          Optional<FolderPast.Nothing> nothing = started.past.open();
          if (nothing.isPresent()) {
            return new Step(Optional.empty(), nothing, Optional.empty());
          }
          return next(started.take(started.past.search(wanted.words(), wanted.letters(), limits)));
        },
        step -> take(started, step),
        this::failed);
  }

  private static Step next(FolderPast.Search search) throws GitException {
    Optional<FolderPast.Hit> hit = search.next();
    return new Step(hit, Optional.empty(), hit.isPresent() ? Optional.empty() : search.stopped());
  }

  private void take(Run from, Step step) {
    if (step.hit().isEmpty()) {
      end();
      opens = false;
      say();
      showMessage(
          step.nothing().isPresent()
              ? messages.text(PastWords.key(step.nothing().get()))
              : list.getItems().isEmpty() ? messages.text("past.none") : "");
      sayLimit(step.stopped().map(this::limit).orElse(""));
      return;
    }
    list.getItems().add(step.hit().get());
    if (list.getItems().size() == 1) {
      showMessage("");
      list.getSelectionModel().select(0);
    }
    say();
    if (opens) {
      opens = false;
      open();
    }
    if (run == from) {
      searching.submit(() -> next(from.search), more -> take(from, more), this::failed);
    }
  }

  private void failed(Throwable failure) {
    PastWords.tell(failure);
    end();
    opens = false;
    // The same words are looked for again when they are asked for again.
    asked = Optional.empty();
    say();
    boolean none = list.getItems().isEmpty();
    showMessage(none ? messages.text("past.failed") : "");
    sayLimit(none ? "" : messages.text("past.failed"));
  }

  /** Ends the git of the search, and what it says no more. */
  private void end() {
    searching.cancel();
    if (run != null) {
      run.close();
      run = null;
    }
    running.set(false);
  }

  /** Ends the search that runs, if one does; what was found so far stays. */
  public void stop() {
    opening.cancel();
    opens = false;
    if (run != null) {
      end();
      asked = Optional.empty();
      if (list.getItems().isEmpty()) {
        showMessage("");
      }
      say();
    }
  }

  /** Ends the search and forgets what was found. */
  public void clear() {
    stop();
    asked = Optional.empty();
    folder = Optional.empty();
    list.getItems().clear();
    showMessage("");
    sayLimit("");
    say();
  }

  // --- What is said -------------------------------------------------------------

  private String limit(Listing.Stop stop) {
    return switch (stop) {
      case COUNT -> messages.count("past.limit.count", list.getItems().size());
      case TIME -> {
        String time = messages.count("past.limit.time", (int) PastSearch.TIME.toSeconds());
        yield asked.filter(one -> one.letters().ignoreAccents()).isPresent()
            ? time + " " + messages.text("past.limit.accents")
            : time;
      }
    };
  }

  private void say() {
    int found = list.getItems().size();
    status.set(
        asked.isEmpty() && found == 0
            ? ""
            : messages.text(
                running.get() ? "past.status.running" : "past.status.done",
                messages.count("search.page.count", found)));
  }

  private void showMessage(String text) {
    message.getChildren().setAll(text.isEmpty() ? List.of() : List.of(new MessagePane(text, "")));
    list.setVisible(text.isEmpty());
  }

  private void sayLimit(String text) {
    limit.setText(text);
    limit.setVisible(!text.isEmpty());
    limit.setManaged(!text.isEmpty());
  }

  private String spoken(FolderPast.Hit hit) {
    PastSearch.Found found = hit.found();
    return messages.text(
        "past.spoken",
        words.turn(found.turn()),
        words.when(found.commit().instant()),
        FileNames.of(roots, found.file()),
        found.passages().getFirst().line().strip());
  }

  // --- The results --------------------------------------------------------------

  /** Selects the result so many lines further. */
  public void move(int step) {
    int size = list.getItems().size();
    if (size > 0) {
      int row = Math.clamp(list.getSelectionModel().getSelectedIndex() + step, 0, size - 1);
      list.getSelectionModel().clearAndSelect(row);
      int top = firstInSight();
      if (row < top || row >= top + lines()) {
        list.scrollTo(row < top ? row : row - lines() + 1);
      }
    }
  }

  /** How many whole lines there is room for. */
  public int lines() {
    double height = list.getFixedCellSize();
    return height > 0 ? Math.max(1, (int) (list.getHeight() / height)) : 1;
  }

  private int firstInSight() {
    return list.lookupAll(".past-row").stream()
        .filter(node -> node instanceof Cell cell && !cell.isEmpty() && cell.getLayoutY() > -1)
        .mapToInt(node -> ((Cell) node).getIndex())
        .min()
        .orElse(0);
  }

  private void clicked(Cell cell, MouseEvent event) {
    if (!cell.isEmpty() && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
      open();
    }
  }

  /**
   * Opens the selected result, once it is known where the note is now. Without any result yet, the
   * first one is opened when it comes.
   */
  public void open() {
    FolderPast.Hit hit = list.getSelectionModel().getSelectedItem();
    if (hit == null || folder.isEmpty()) {
      opens = run != null;
      return;
    }
    PastFolder where = folder.get();
    opening.submit(
        () -> {
          try (FolderPast past = new FolderPast(where)) {
            past.open();
            return past.target(hit);
          }
        },
        target -> onOpen.accept(target),
        failure -> {
          PastWords.tell(failure);
          sayLimit(messages.text("past.not-opened"));
        });
  }

  /** A line of the results: the date, what became of the words, the passage and the note. */
  private final class Cell extends ListCell<FolderPast.Hit> {
    private final Label date = label("past-date");
    private final Label turn = label("past-turn");
    private final Excerpt excerpt = new Excerpt();
    private final Label file = label("found-file");
    private final HBox line;

    Cell() {
      getStyleClass().addAll("found-row", "past-row");
      Node arrow = Icon.GO.node();
      arrow.getStyleClass().add("found-arrow");
      arrow.visibleProperty().bind(selectedProperty());
      HBox result = new HBox(turn, excerpt, file, arrow);
      result.getStyleClass().add("found-result");
      result.setMinWidth(0);
      HBox.setHgrow(excerpt, Priority.ALWAYS);
      HBox.setHgrow(result, Priority.ALWAYS);
      line = new HBox(date, result);
      line.getStyleClass().add("found-line");
      setPrefWidth(0);
    }

    private static Label label(String style) {
      Label label = new Label();
      label.getStyleClass().add(style);
      return label;
    }

    @Override
    protected void updateItem(FolderPast.Hit hit, boolean empty) {
      super.updateItem(hit, empty);
      if (empty || hit == null) {
        setGraphic(null);
        setAccessibleText(null);
        return;
      }
      PastSearch.Found found = hit.found();
      date.setText(words.date(found.commit().instant()));
      turn.setText(words.turn(found.turn()));
      excerpt.show(found.passages().getFirst());
      file.setText(FileNames.of(roots, found.file()));
      setAccessibleText(spoken(hit));
      setGraphic(line);
    }
  }

  /**
   * A line of a note with some words marked, as much of it as there is room for. What is before the
   * first of them is cut if it is long, so that they are in sight.
   */
  static final class Excerpt extends Region {
    /** How many characters before the first words are shown at most. */
    private static final int BEFORE = 32;

    /** Beyond, there is no room on any screen. */
    private static final int LENGTH = 400;

    Excerpt() {
      getStyleClass().add("past-excerpt");
      setMinWidth(0);
      setPrefWidth(0);
    }

    void show(PastSearch.Passage passage) {
      String text = passage.line();
      Span first = passage.words().getFirst();
      int from = 0;
      while (from < first.start() && Character.isWhitespace(text.charAt(from))) {
        from++;
      }
      List<Label> parts = new ArrayList<>();
      if (first.start() - from > BEFORE) {
        int cut = first.start() - BEFORE;
        int space = text.indexOf(' ', cut);
        from = space >= 0 && space < first.start() - 1 ? space + 1 : cut;
        if (Character.isLowSurrogate(text.charAt(from))) {
          from++;
        }
        parts.add(part("… ", false));
      }
      int end = text.length();
      if (end - from > LENGTH) {
        end = Math.max(first.end(), from + LENGTH);
        if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) {
          end--;
        }
      }
      for (Span word : passage.words()) {
        if (word.end() > end) {
          break;
        }
        add(parts, text.substring(from, word.start()), false);
        add(parts, text.substring(word.start(), word.end()), true);
        from = word.end();
      }
      add(parts, text.substring(from, Math.max(from, end)), false);
      getChildren().setAll(parts);
    }

    private static void add(List<Label> parts, String text, boolean marked) {
      if (!text.isEmpty()) {
        parts.add(part(text, marked));
      }
    }

    private static Label part(String text, boolean marked) {
      Label label = new Label(text.replace('\t', ' '));
      label.getStyleClass().add(marked ? "past-word" : "past-text");
      return label;
    }

    @Override
    protected double computePrefHeight(double width) {
      return getManagedChildren().stream().mapToDouble(node -> node.prefHeight(-1)).max().orElse(0);
    }

    @Override
    protected void layoutChildren() {
      double x = 0;
      for (Node part : getManagedChildren()) {
        double width = Math.min(Math.ceil(part.prefWidth(-1)), Math.max(0, getWidth() - x));
        double height = part.prefHeight(-1);
        part.setVisible(width > 0);
        part.resizeRelocate(x, snapPositionY((getHeight() - height) / 2), width, height);
        x += width;
      }
    }
  }
}
