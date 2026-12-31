package orgami.app.views;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.geometry.Insets;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.i18n.Messages;
import orgami.app.model.EventSource;
import orgami.app.model.Filter;
import orgami.app.model.RowIntent;
import orgami.app.model.ViewNames;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.preferences.CalendarPreferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.view.Views;

/**
 * A list beside the calendar, whose entries are dragged onto it: the open tasks that no date is
 * planned for or what the preferences have in their place, or a view of the sidebar chosen in the
 * menu at the top. Used on the JavaFX Application Thread.
 */
public final class EntriesColumn {
  private final Messages messages;
  private final ChoiceButton menu;
  private final ListPage page;
  private final VBox node;

  /** The name of the view that is shown; empty for what is to be planned. */
  private Optional<String> chosen = Optional.empty();

  private Filter filter = Filter.NONE;
  private SessionState state;

  /**
   * @param handler receives the intents that concern entries
   */
  public EntriesColumn(Background background, Messages messages, RowIntent.Handler handler) {
    this.messages = messages;
    menu = new ChoiceButton(messages.text("calendar.column.view"));
    menu.getStyleClass().add("quiet-button");
    page = new ListPage(background, messages, handler);
    page.list().setAccessibleText(messages.text("calendar.column.list"));
    page.list().setEmptyText("");
    node = new VBox(menu, page.node());
    node.getStyleClass().add("entries-column");
    VBox.setVgrow(page.node(), Priority.ALWAYS);
    // The name of the list starts where its rows start.
    VBox.setMargin(menu, new Insets(0, 8, 0, 14));
  }

  public Region node() {
    return node;
  }

  /** The list, with the rows that the user has selected in it. */
  public ListPage page() {
    return page;
  }

  /** Sets where the events of the calendar of the system come from. */
  public void setEvents(EventSource value) {
    page.setEvents(value);
  }

  /** Shows what a session has open. A view that is not there any more gives way to the first. */
  public void show(Filter filter, SessionState state) {
    this.filter = filter;
    this.state = state;
    List<ViewPreferences> views = Views.of(state.preferences());
    Optional<ViewPreferences> view =
        chosen.flatMap(name -> views.stream().filter(one -> one.name().equals(name)).findFirst());
    chosen = view.map(ViewPreferences::name);
    String query = state.preferences().calendar().planQuery();
    // The name says what the entries are only as long as it is known.
    String first =
        messages.text(
            query.equals(CalendarPreferences.DEFAULTS.planQuery())
                ? "calendar.column.unscheduled"
                : "calendar.column.to-plan");
    List<Choice> choices = new ArrayList<>();
    choices.add(new Choice(first, view.isEmpty(), () -> choose(Optional.empty())));
    views.stream()
        .map(one ->
            new Choice(
                name(one),
                view.filter(one::equals).isPresent(),
                () -> choose(Optional.of(one.name()))))
        .forEach(choices::add);
    menu.show(view.map(this::name).orElse(first), choices);
    page.show(ListPage.Request.of(view.orElseGet(() -> toPlan(query)), filter, state));
  }

  /** Returns the view of the entries that wait for a date. */
  private static ViewPreferences toPlan(String query) {
    return new ViewPreferences(
        "to-plan",
        Optional.empty(),
        List.of(
            new ViewPreferences.Block(
                "",
                query,
                Optional.empty(),
                NamedGroup.NONE,
                List.of(),
                List.of(),
                Optional.empty())));
  }

  private String name(ViewPreferences view) {
    return ViewNames.of(view, state.preferences(), messages);
  }

  private void choose(Optional<String> name) {
    chosen = name;
    show(filter, state);
  }
}
