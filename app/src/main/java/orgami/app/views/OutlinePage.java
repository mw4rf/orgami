package orgami.app.views;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.OutlineView;
import orgami.app.controls.QueryBox;
import orgami.app.controls.SpokenField;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.EntryMatches;
import orgami.app.model.Outline;
import orgami.app.model.RowIntent;
import orgami.app.model.ViewRows;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.Query;
import orgami.engine.query.QueryError;
import orgami.engine.query.QueryMatcher;
import orgami.engine.query.QueryParser;
import orgami.engine.query.TagGroups;
import orgami.store.FileSnapshot;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * The page of a file: its outline, and above it why the file cannot be written if it cannot. It
 * keeps what is unfolded in each file as long as the application runs.
 *
 * <p>A filter leaves the entries that a query finds, with those that they are in: the sparse tree
 * of Org. As long as a query is not valid, what the last valid one left stays, faded. A change of
 * the file keeps the filter, another file ends it. Used on the JavaFX Application Thread.
 */
public final class OutlinePage {
  private static final Log LOG = Log.of(OutlinePage.class);
  private static final PseudoClass STALE = PseudoClass.getPseudoClass("stale");

  /** What an outline is made from; the same ones make the same outline. */
  private record Request(
      Path path,
      FileOutline file,
      Preferences preferences,
      TagGroups tags,
      LocalDate today,
      boolean bodies,
      Optional<Query> filter) {
    boolean isSame(Request other) {
      return hasSameOutline(other) && filter.equals(other.filter) && tags.equals(other.tags);
    }

    /** Whether the outlines are the same before they are filtered. */
    boolean hasSameOutline(Request other) {
      return other != null
          && file == other.file
          && preferences.equals(other.preferences)
          && today.equals(other.today)
          && bodies == other.bodies;
    }

    /** How many lines of the text of each entry are shown. */
    int bodyLines() {
      return bodies ? preferences.ui().outline().bodyLines() : 0;
    }

    Request with(Optional<Query> query) {
      return new Request(path, file, preferences, tags, today, bodies, query);
    }

    Predicate<EntryInfo> condition(Query query) {
      return new QueryMatcher(query, preferences, tags, today);
    }

    @Override
    public String toString() {
      return "Request[" + path + "]";
    }
  }

  /** A file that was shown, whole, with what was unfolded in it. */
  private record Kept(Request request, Outline outline, BitSet unfolded) {}

  /**
   * @param shown the outline, or what the filter leaves of it
   */
  private record Made(Outline outline, Outline shown, int[] places, EntryMatches matches) {
    @Override
    public String toString() {
      return "Made[" + outline + "]";
    }
  }

  private final Messages messages;
  private final Pages pages;
  private final Background.Slot slot;
  private final OutlineView outline;
  private final Label banner = new Label();
  private final TextField query = new SpokenField();
  private final QueryBox box;
  private final Label count = new Label();
  private final HBox filterBar;
  private final StackPane page;
  private final Map<Path, Kept> kept = new HashMap<>();

  private boolean bodies;

  /** Whether the preferences want the texts at first, as they were read last. */
  private boolean bodiesAtFirst;

  private Path path;
  private Request wanted;

  /** The last valid query of the filter; nothing while there is none. */
  private Optional<Query> filter = Optional.empty();

  /** What the filter leaves, once it is shown. */
  private Optional<Outline> filtered = Optional.empty();

  /** Whether the entries found get the focus as soon as they are there. */
  private boolean focusWanted;

  /** The places in the text to go to as soon as the outline is there. */
  private List<Integer> sought = List.of();

  /** Whether the user goes there, so that a filter that hides the place ends. */
  private boolean soughtAnyway;

  /**
   * @param handler receives the intents that concern entries
   */
  public OutlinePage(
      Background background, Messages messages, Pages pages, RowIntent.Handler handler) {
    this.messages = messages;
    this.pages = pages;
    this.slot = background.slot();
    outline = new OutlineView(messages);
    outline.setHandler(handler);
    outline.setOnFold(unfolded -> {
      // What is folded under a filter is forgotten with it.
      if (filtered.isEmpty()) {
        kept.computeIfPresent(
            path, (_, known) -> new Kept(known.request(), known.outline(), unfolded));
      }
    });
    banner.getStyleClass().add("file-banner");
    banner.setWrapText(true);
    banner.setMaxWidth(Double.MAX_VALUE);
    banner.setMinHeight(Label.USE_PREF_SIZE);
    query.setPromptText(messages.text("outline.filter"));
    query.setAccessibleText(messages.text("outline.filter.name"));
    HBox.setHgrow(query, Priority.ALWAYS);
    count.getStyleClass().add("filter-count");
    count.setMinWidth(Region.USE_PREF_SIZE);
    Button end = new Button(messages.text("outline.filter.end"));
    end.setMinWidth(Region.USE_PREF_SIZE);
    end.setOnAction(_ -> leaveFilter());
    filterBar = new HBox(query, count, end);
    filterBar.getStyleClass().addAll("search-bar", "outline-filter");
    showFilterBar(false);

    VBox.setVgrow(outline, Priority.ALWAYS);
    VBox content = new VBox(banner, filterBar, outline);
    content.getStyleClass().add("outline-page");
    page = new StackPane(content);
    page.setMinSize(0, 0);
    page.addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    box = new QueryBox(query, page, messages);
    box.setOnSearch(this::ask);
    box.setOnEnd(this::unfilter);
    box.setOnLeave(this::leaveFilter);
    box.setOnResults(() -> {
      // A query that is not valid has found nothing.
      focusWanted = !outline.getPseudoClassStates().contains(STALE);
      focusFound();
    });
    outline
        .list()
        .statusProperty()
        .addListener((_, _, _) -> {
          showCount();
          focusFound();
        });
  }

  public Node node() {
    return page;
  }

  public OutlineView outline() {
    return outline;
  }

  /** Returns the title of a file: the one that it gives itself, else its name. */
  public static String title(SessionState state, Path file) {
    return state
        .content()
        .outline(file)
        .flatMap(known -> known.file().settings().title())
        .orElse(file.getFileName().toString());
  }

  /**
   * Shows a file, or the same one after a change. The former outline stays until the new one is
   * ready; for the same file, so do its folding, its selection and its place.
   */
  public void show(SessionState state, FileSnapshot file) {
    boolean another = !file.path().equals(path);
    boolean wantsBodies = state.preferences().ui().outline().showText();
    if (wantsBodies != bodiesAtFirst) {
      // What the user has chosen since holds until the preferences say something else.
      bodiesAtFirst = wantsBodies;
      bodies = wantsBodies;
    }
    if (another) {
      path = file.path();
      outline.show(Outline.EMPTY, new BitSet(), EntryMatches.SAME_FILES);
      wanted = null;
      sought = List.of();
      filtered = Optional.empty();
      endFilter();
    }
    boolean readOnly = !file.readOnlyReasons().isEmpty();
    banner.setText(
        readOnly
            ? messages.text("file.read-only")
                + "\n"
                + file.readOnlyReasons().stream().map(pages::text).collect(Collectors.joining("\n"))
            : "");
    banner.setVisible(readOnly);
    banner.setManaged(readOnly);
    Optional<FileOutline> read = state.content().outline(path);
    // The banner says why there is none.
    outline.setVisible(read.isPresent());
    if (read.isEmpty()) {
      slot.cancel();
      wanted = null;
      return;
    }
    load(
        new Request(
            path,
            read.get(),
            state.preferences(),
            groups(state, read.get()),
            state.today(),
            bodies,
            filter));
  }

  // --- The filter --------------------------------------------------------------

  /** Opens the field of the filter with what it has. */
  public void filter() {
    showFilterBar(true);
    query.requestFocus();
    query.selectAll();
  }

  /**
   * Opens the field of the filter for a new query.
   *
   * @param start what the query starts with; it may be no query yet
   */
  public void filter(String start) {
    unfilter();
    showFilterBar(true);
    box.show("");
    box.show(start);
    query.requestFocus();
    query.end();
  }

  /** Reads the query in the field, and filters by it if it is valid. */
  private void ask(String text) {
    if (wanted == null) {
      return;
    }
    switch (QueryParser.parse(text, wanted.preferences().properties())) {
      case ParsedQuery.Valid(Query valid) -> {
        box.mark(Optional.empty());
        stale(false);
        filter = Optional.of(valid);
        load(wanted.with(filter));
      }
      case ParsedQuery.Invalid(QueryError error) -> {
        focusWanted = false;
        stale(true);
        box.mark(Optional.of(error));
      }
    }
  }

  /** Brings the whole outline back, as it was folded. The field stays. */
  private void unfilter() {
    box.stop();
    box.mark(Optional.empty());
    stale(false);
    focusWanted = false;
    filter = Optional.empty();
    if (wanted != null) {
      load(wanted.with(filter));
    }
  }

  private void leaveFilter() {
    endFilter();
    outline.list().requestFocus();
  }

  private void endFilter() {
    unfilter();
    box.show("");
    showFilterBar(false);
  }

  private void showFilterBar(boolean value) {
    filterBar.setVisible(value);
    filterBar.setManaged(value);
  }

  private void stale(boolean value) {
    outline.pseudoClassStateChanged(STALE, value);
    showCount();
  }

  private void showCount() {
    count.setText(
        filter.isEmpty()
            ? ""
            : outline.getPseudoClassStates().contains(STALE)
                ? messages.text("outline.filter.stale")
                : filtered
                    .map(found -> messages.count("count.entries", found.matches()))
                    .orElse(""));
  }

  private void focusFound() {
    if (focusWanted
        && filtered.isPresent()
        && wanted != null
        && outline.list().statusProperty().get() == AgendaListView.Status.READY) {
      focusWanted = false;
      if (outline.selectedRows().isEmpty()) {
        outline.select(row -> row.branch().filter(place -> !place.context()).isPresent());
      }
      outline.list().requestFocus();
    }
  }

  private void keyPressed(KeyEvent event) {
    if (event.getCode() == KeyCode.ESCAPE && filterBar.isVisible()) {
      leaveFilter();
      event.consume();
    }
  }

  // --- Going to an entry -------------------------------------------------------

  /**
   * Selects the entry that has a place of the text of the file that is shown, once it is ready. A
   * filter that hides it ends.
   */
  public void goTo(int offset) {
    seek(List.of(offset), true);
  }

  /** Selects the entries that have some places of the text, but for those that a filter hides. */
  public void reveal(List<Integer> offsets) {
    seek(offsets, false);
  }

  private void seek(List<Integer> offsets, boolean anyway) {
    sought = List.copyOf(offsets);
    soughtAnyway = anyway;
    Kept shown = kept.get(path);
    if (wanted != null
        && shown != null
        && shown.outline().file().filter(file -> file == wanted.file()).isPresent()
        && outline.list().statusProperty().get() == AgendaListView.Status.READY) {
      goToSought(shown.outline());
    }
  }

  private void goToSought(Outline shown) {
    if (!sought.isEmpty()) {
      List<EntryInfo> entries =
          sought.stream().flatMap(offset -> shown.entryAt(offset).stream()).toList();
      if (filtered.isPresent()) {
        List<EntryInfo> left = entries.stream().filter(filtered.get()::contains).toList();
        if (soughtAnyway && left.size() < entries.size()) {
          // The whole outline comes, and then the entry.
          endFilter();
          return;
        }
        entries = left;
      }
      sought = List.of();
      if (entries.isEmpty()) {
        outline.clearSelection();
      } else {
        outline.reveal(entries);
      }
    }
  }

  /** Returns the groups of tags of the lists, and those of the file, which may be in no list. */
  private static TagGroups groups(SessionState state, FileOutline file) {
    List<FileOutline> files = new ArrayList<>(state.content().listedFiles());
    files.add(file);
    return TagGroups.of(files, state.preferences());
  }

  public boolean showsBodies() {
    return bodies;
  }

  /** Shows or hides the first lines of the text of each entry, in every file. */
  public void toggleBodies() {
    bodies = !bodies;
    if (wanted != null) {
      load(
          new Request(
              wanted.path(),
              wanted.file(),
              wanted.preferences(),
              wanted.tags(),
              wanted.today(),
              bodies,
              filter));
    }
  }

  private void load(Request request) {
    if (request.isSame(wanted)) {
      return;
    }
    wanted = request;
    Kept before = kept.get(request.path());
    AgendaListView list = outline.list();
    AgendaList shown = list.listProperty().get();
    list.follow(request.preferences().lists());
    list.statusProperty().set(AgendaListView.Status.LOADING);
    slot.submit(
        () -> {
          Outline next =
              before != null && request.hasSameOutline(before.request())
                  ? before.outline()
                  : Outline.of(
                      request.file(),
                      new ViewRows(request.preferences(), messages, request.today()),
                      messages,
                      request.bodyLines());
          return new Made(
              next,
              request
                  .filter()
                  .map(asked -> next.filtered(request.condition(asked), messages))
                  .orElse(next),
              before == null ? new int[0] : next.placesOf(before.outline()),
              EntryMatches.between(shown, List.of(request.file())));
        },
        made -> {
          // The user may have folded something meanwhile.
          Kept now = kept.get(request.path());
          BitSet unfolded =
              now == null
                  ? made.outline().initial()
                  : made.outline().carried(now.unfolded(), made.places());
          kept.put(request.path(), new Kept(request, made.outline(), unfolded));
          filtered = request.filter().map(_ -> made.shown());
          outline.show(
              made.shown(),
              filtered.isPresent() ? made.shown().everything() : unfolded,
              made.matches());
          showCount();
          focusFound();
          goToSought(made.outline());
        },
        failure -> {
          // Its message may hold content.
          LOG.error(
              "The outline of {0} could not be made: {1}",
              LogValue.hash(request.path()), LogValue.type(failure));
          wanted = null;
          list.statusProperty().set(AgendaListView.Status.FAILED);
        });
  }
}
