package orgami.app.views;

import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.MessagePane;
import orgami.app.i18n.Messages;
import orgami.app.journal.SearchSaving;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.GroupBy;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.preferences.ViewPreferences.PropertyGroup;
import orgami.engine.query.ParsedQuery;
import orgami.engine.query.QueryError;
import orgami.engine.query.QueryParser;
import orgami.engine.view.Views;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * What a query finds (plan/UI.md §4): a list as those of the views, under a line that tells how
 * many entries there are, groups them, and saves the search as a view. As long as a query is not
 * valid, the results of the last valid one stay, faded. Used on the JavaFX Application Thread.
 */
public final class SearchPage {
  private static final Log LOG = Log.of(SearchPage.class);

  /** In a page that is wider, the count is cut before the line is folded. */
  private static final double ONE_LINE = 400;

  private static final PseudoClass STALE = PseudoClass.getPseudoClass("stale");

  private final Messages messages;
  private final Background.Slot slot;
  private final ListPage results;
  private final Label count = new Label();
  private final MenuButton grouping = new MenuButton();
  private final ToggleGroup groups = new ToggleGroup();
  private final GridPane bar;
  private final SearchSaving saving;
  private final Node help;
  private final VBox page;
  private final ReadOnlyBooleanWrapper savable = new ReadOnlyBooleanWrapper(this, "savable");

  private Consumer<Optional<QueryError>> onParsed = _ -> {};
  private Runnable onLeave = () -> {};
  private BiConsumer<ViewPreferences, Consumer<String>> onSave = (_, _) -> {};

  /** The last valid query with what it was asked of; null before there is one. */
  private Asked asked;

  private GroupBy group = NamedGroup.NONE;

  /** Whether the results get the focus as soon as they are there. */
  private boolean focusWanted;

  private record Asked(String text, Filter filter, SessionState state) {
    /** The text may come from the files (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Asked[length=" + text.length() + "]";
    }
  }

  /**
   * @param handler receives the intents that concern entries
   */
  public SearchPage(Background background, Messages messages, RowIntent.Handler handler) {
    this.messages = messages;
    this.slot = background.slot();
    this.results = new ListPage(background, messages, handler);
    list().setEmptyText(messages.text("search.empty"));
    results.node().getStyleClass().add("search-results");

    count.setMaxWidth(Double.MAX_VALUE);
    count.setMinWidth(0);
    GridPane.setHgrow(count, Priority.ALWAYS);
    for (NamedGroup choice :
        List.of(
            NamedGroup.NONE,
            NamedGroup.DAY,
            NamedGroup.MONTH,
            NamedGroup.CATEGORY,
            NamedGroup.KEYWORD,
            NamedGroup.TAG,
            NamedGroup.PARENT,
            NamedGroup.FILE)) {
      grouping.getItems().add(choice(name(choice), choice));
    }
    grouping.setMinWidth(Region.USE_PREF_SIZE);
    Button save = button("search.save", this::startSaving);
    save.disableProperty().bind(savable.not());
    bar = new GridPane();
    bar.getStyleClass().add("search-bar");
    bar.setMinWidth(0);
    bar.getChildren().addAll(count, grouping, save);
    // A narrow page has no room for all of it in one line.
    Runnable place =
        () -> {
          bar.applyCss();
          double needed =
              count.prefWidth(-1)
                  + bar.getHgap()
                  + grouping.prefWidth(-1)
                  + bar.getHgap()
                  + save.prefWidth(-1)
                  + bar.snappedLeftInset()
                  + bar.snappedRightInset();
          boolean folded = bar.getWidth() > 0 && bar.getWidth() < Math.min(needed, ONE_LINE);
          GridPane.setConstraints(count, 0, 0);
          GridPane.setConstraints(save, folded ? 1 : 2, 0);
          GridPane.setConstraints(grouping, folded ? 0 : 1, folded ? 1 : 0, folded ? 2 : 1, 1);
        };
    bar.widthProperty().subscribe(place);
    grouping.textProperty().subscribe(place);
    count.textProperty().subscribe(place);

    saving = new SearchSaving(messages, savable, () -> list().requestFocus());
    saving.setTaken(name ->
        Views.of(asked.state().preferences()).stream().anyMatch(view -> view.name().equals(name)));
    saving.setOnSave(this::save);
    saving.visibleProperty().subscribe(value -> show(bar, !value));

    help = new MessagePane(messages.text("search.help.title"), messages.text("search.help.text"));
    StackPane content = new StackPane(results.node(), help);
    content.setMinSize(0, 0);
    VBox.setVgrow(content, Priority.ALWAYS);
    page = new VBox(bar, saving, content);
    page.getStyleClass().add("search-page");
    page.addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);

    list().listProperty().addListener((_, _, _) -> showCount());
    list()
        .statusProperty()
        .addListener((_, _, status) -> {
          showCount();
          if (status == AgendaListView.Status.READY && focusWanted) {
            focusList();
          }
        });
    start(SearchPreferences.DEFAULTS);
  }

  public Node node() {
    return page;
  }

  public AgendaListView list() {
    return results.list();
  }

  /** Receives what is wrong with each query that was to be shown, or nothing if it is valid. */
  public void setOnParsed(Consumer<Optional<QueryError>> action) {
    onParsed = action;
  }

  /** The user goes from the results back to the query. */
  public void setOnLeave(Runnable action) {
    onLeave = action;
  }

  /**
   * Receives the view to add to the preferences, and what to tell why this was not possible. Once
   * it is saved, the page of the view is for others to show.
   */
  public void setOnSave(BiConsumer<ViewPreferences, Consumer<String>> action) {
    onSave = action;
  }

  /** Whether the query shown is one that can be saved. */
  public ReadOnlyBooleanProperty savableProperty() {
    return savable.getReadOnlyProperty();
  }

  /** Starts a search that has nothing in common with the last one. */
  public void start(SearchPreferences preferences) {
    cancel();
    results.clear();
    asked = null;
    savable.set(false);
    group = preferences.groupBy();
    showGroup();
    stale(false);
    help.setVisible(false);
    results.node().setVisible(true);
    saving.close();
  }

  /** Drops the results that are on their way. Those in sight stay. */
  public void cancel() {
    slot.cancel();
    results.cancel();
    focusWanted = false;
  }

  /** Shows what a query finds now. A query that is not valid is told to {@link #setOnParsed}. */
  public void show(String text, Filter filter, SessionState state) {
    boolean wanted = focusWanted;
    cancel();
    focusWanted = wanted;
    Asked now = new Asked(text.strip(), filter, state);
    if (asked != null && !asked.text().equals(now.text())) {
      // The name was for another query.
      saving.close();
    }
    slot.submit(
        () -> QueryParser.parse(text, state.preferences().properties()),
        parsed -> {
          switch (parsed) {
            case ParsedQuery.Valid _ -> found(now);
            case ParsedQuery.Invalid(QueryError error) -> refused(now, error);
          }
        },
        failure -> LOG.error("A query could not be read: {0}", LogValue.type(failure)));
  }

  private void found(Asked now) {
    asked = now;
    savable.set(true);
    stale(false);
    help.setVisible(false);
    results.node().setVisible(true);
    load();
    onParsed.accept(Optional.empty());
  }

  private void refused(Asked now, QueryError error) {
    focusWanted = false;
    savable.set(false);
    help.setVisible(asked == null);
    results.node().setVisible(asked != null);
    if (asked != null) {
      stale(true);
      asked = new Asked(asked.text(), now.filter(), now.state());
      load();
    }
    onParsed.accept(Optional.of(error));
  }

  private void load() {
    results.refine(ListPage.Request.of(view(asked.text()), asked.filter(), asked.state()));
  }

  private ViewPreferences view(String query) {
    return new ViewPreferences(
        "",
        Optional.empty(),
        List.of(
            new ViewPreferences.Block(
                "", query, Optional.empty(), group, List.of(), List.of(), Optional.empty())));
  }

  /** Gives the focus to the results, now or when they are there, with a row selected. */
  public void focusResults() {
    focusWanted = true;
  }

  private void focusList() {
    focusWanted = false;
    if (list().selectedRows().isEmpty()) {
      list().select(_ -> true);
    }
    list().requestFocus();
  }

  // --- The line above the results --------------------------------------------

  /** Groups the results; the selection stays. */
  public void groupBy(GroupBy choice) {
    group = choice;
    showGroup();
    if (asked != null) {
      load();
    }
  }

  private void showGroup() {
    if (group instanceof PropertyGroup(String key)
        && groups.getToggles().stream().noneMatch(item -> group.equals(item.getUserData()))) {
      // Only the preferences give one, and it can be chosen again.
      grouping.getItems().add(choice(key, group));
    }
    groups.getToggles().forEach(item -> item.setSelected(group.equals(item.getUserData())));
    grouping.setText(messages.text("search.group", name(group)));
    grouping.setAccessibleText(grouping.getText());
  }

  private String name(GroupBy choice) {
    return switch (choice) {
      case NamedGroup named -> messages.text("search.group." + named.word());
      case PropertyGroup(String key) -> key;
    };
  }

  private RadioMenuItem choice(String text, GroupBy choice) {
    RadioMenuItem item = new RadioMenuItem(text);
    item.setMnemonicParsing(false);
    item.setToggleGroup(groups);
    item.setUserData(choice);
    item.setOnAction(_ -> groupBy(choice));
    return item;
  }

  private void stale(boolean value) {
    results.node().pseudoClassStateChanged(STALE, value);
    showCount();
  }

  private void showCount() {
    boolean stale = results.node().getPseudoClassStates().contains(STALE);
    // One entry may be under several tags.
    long found =
        group == NamedGroup.TAG
            ? list().listProperty().get().items().stream()
                .filter(EntryRow.class::isInstance)
                .map(item -> ((EntryRow) item).entry())
                .distinct()
                .count()
            : list().listProperty().get().rows();
    count.setText(
        stale
            ? messages.text("search.stale")
            : list().statusProperty().get() == AgendaListView.Status.READY || found > 0
                ? messages.count("count.entries", found)
                : "");
  }

  // --- Saving ----------------------------------------------------------------

  /** Asks for the name of the view that the search becomes. */
  public void startSaving() {
    if (savable.get()) {
      saving.open("");
    }
  }

  private void save(String name, Consumer<String> failed) {
    // What the sidebar adds is in the query of the view: it shows what is seen here.
    ViewPreferences shown = asked.filter().in(results.arranged(), asked.state().preferences());
    onSave.accept(new ViewPreferences(name, Optional.empty(), shown.blocks()), failed);
  }

  private void keyPressed(KeyEvent event) {
    if (event.getCode() == KeyCode.ESCAPE) {
      if (saving.isOpen()) {
        saving.close();
        list().requestFocus();
      } else {
        onLeave.run();
      }
      event.consume();
    }
  }

  // --- Parts -----------------------------------------------------------------

  private Button button(String key, Runnable action) {
    Button button = new Button(messages.text(key));
    button.setMinWidth(Region.USE_PREF_SIZE);
    button.setOnAction(_ -> action.run());
    return button;
  }

  private static void show(Node node, boolean value) {
    node.setVisible(value);
    node.setManaged(value);
  }
}
