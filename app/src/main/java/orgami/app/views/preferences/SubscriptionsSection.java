package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.controls.CalendarBoxes;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.model.CalendarLines;
import orgami.app.model.CalendarLines.Group;
import orgami.app.model.SubscriptionWords;
import orgami.app.session.EditOutcome;
import orgami.app.theme.Icon;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.engine.calendars.SubscriptionState;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferenceProblem;
import orgami.engine.preferences.PreferencesChange;
import orgami.engine.preferences.PreferencesDocument;

/**
 * The calendars by address, all of them in sight: for each its fields, how it stands, and its box.
 * One that is added is on the page only until it has an address (see {@link NewSubscription}).
 */
final class SubscriptionsSection implements Section {
  private static final String LIST = "preferences.list.subscription";
  private static final PreferencePath ARRAY = PreferencePath.of("calendar", "subscription");

  /**
   * The part of a page.
   *
   * @param fields in the order in which a calendar shows them
   */
  record Kind(List<Field> fields) implements Part {
    @Override
    public Optional<String> titleKey() {
      return Optional.of(LIST);
    }

    @Override
    public Section section(Context context, PreferencePath table, boolean titled) {
      return new SubscriptionsSection(context, fields);
    }

    /** The address first: a search for a calendar of this kind leads to it. */
    @Override
    public Stream<Entry> entries(Host host, String table) {
      return fields.stream()
          .sorted(Comparator.comparing(field -> !isAddress(field)))
          .map(field -> Entry.of("calendar.subscription[]." + field.key(), field.on(host)));
    }
  }

  private static final PseudoClass FIRST = PseudoClass.getPseudoClass("first");

  /** A calendar on the page. */
  private final class Row {
    private final Optional<NewSubscription> added;
    private final Form form;
    private final Label title = new Label();
    private final Button up = button(Icon.UP);
    private final Button down = button(Icon.DOWN);
    private final Button remove = button(Icon.REMOVE);
    private final Label state = new Label();
    private final CalendarBoxes shown = SystemSourceSection.boxes(context);
    private final VBox node;

    Row(int index, Optional<NewSubscription> added) {
      this.added = added;
      form =
          new Form(
              context,
              fields.stream()
                  .map(field -> new Form.Place(field, ARRAY.item(index).key(field.key())))
                  .toList(),
              new Form.Manner(
                  added.<Form.Values>map(one -> one).orElse(context.store()),
                  _ -> false,
                  // That one is a warning; the others would be there as often as there are
                  // calendars.
                  field -> field.key().equals("allow_http"),
                  this::refusal));
      title.getStyleClass().add("preference-name");
      title.setMinWidth(0);
      title.setMaxWidth(Double.MAX_VALUE);
      HBox.setHgrow(title, Priority.ALWAYS);
      up.setOnAction(_ -> exchange(this, -1));
      down.setOnAction(_ -> exchange(this, 1));
      remove.setOnAction(_ -> SubscriptionsSection.this.remove(this));
      HBox head = new HBox(title, up, down, remove);
      head.getStyleClass().add("preference-subscription-head");
      state.getStyleClass().add("preference-text");
      state.setWrapText(true);
      node = new VBox(head, form.node(), state, shown);
      node.getStyleClass().add("preference-subscription");
    }

    /** Whether it is on the page only. */
    boolean isNew() {
      return added.filter(one -> !one.isSaved()).isPresent();
    }

    /** What is said of an address that is refused. */
    private Optional<String> refusal(Field field, PreferenceProblem problem) {
      if (!isAddress(field)) {
        return Optional.empty();
      }
      String why =
          problem.what().kind() == Phrase.Kind.ADDRESS_NOT_ENCRYPTED
              ? messages.text("preferences.subscription.not-encrypted")
              : Phrases.text(problem, messages);
      return Optional.of(isNew() ? why : messages.text("preferences.subscription.kept", why));
    }

    void show(List<Map<?, ?>> items, int index) {
      Map<?, ?> item = isNew() || index >= items.size() ? Map.of() : items.get(index);
      Optional<SubscribedCalendar> one = subscribed(item);
      String name = name(item, one);
      title.setText(name);
      form.setOwner(name);
      say(up, "preferences.order.up", name);
      say(down, "preferences.order.down", name);
      say(remove, "preferences.subscription.remove", name);
      up.setDisable(isNew() || index == 0);
      down.setDisable(isNew() || index >= items.size() - 1);
      state.setText(isNew() ? messages.text("preferences.subscription.no-address") : standing(one));
      List<CalendarLines.Line> lines = one.flatMap(this::line).stream().toList();
      shown.show(
          lines.isEmpty()
              ? List.of()
              : List.of(new CalendarLines.Account(Optional.empty(), lines)));
      Section.show(shown, !lines.isEmpty());
    }

    private String name(Map<?, ?> item, Optional<SubscribedCalendar> one) {
      return Stream.of(
              Optional.of(Declaring.text(item, "name")),
              one.map(SubscribedCalendar::name),
              Optional.of(SecretAddress.host(Declaring.text(item, "url"))))
          .flatMap(Optional::stream)
          .filter(text -> !text.isBlank())
          .findFirst()
          .orElseGet(() -> messages.text("preferences.subscription.new"));
    }

    /**
     * Returns the line that the panel Calendars has for it. Two calendars may have one name, and
     * are then told apart by their order, which is that of the file.
     */
    private Optional<CalendarLines.Line> line(SubscribedCalendar one) {
      if (one.ownExport()) {
        return Optional.empty();
      }
      long before =
          context.calendars().subscriptions().getValue().stream()
              .takeWhile(other -> other != one)
              .filter(other -> !other.ownExport() && other.name().equals(one.name()))
              .count();
      List<CalendarLines.Line> same =
          context
              .calendars()
              .lines()
              .getValue()
              .source(Group.ADDRESSES)
              .map(CalendarLines.Source::lines)
              .orElse(List.of())
              .stream()
              .filter(line -> line.calendar().name().equals(one.name()))
              .toList();
      return same.isEmpty()
          ? Optional.empty()
          : Optional.of(same.get((int) Math.min(before, same.size() - 1)));
    }
  }

  private final Context context;
  private final Messages messages;
  private final List<Field> fields;
  private final List<Row> rows = new ArrayList<>();
  private final VBox list = new VBox();
  private final Label secret;
  private final Label message = new Label();
  private final Button add;
  private final VBox box;
  private final ChangeListener<Object> listener = (_, _, _) -> showRows();
  private boolean changedOnly;

  private SubscriptionsSection(Context context, List<Field> fields) {
    this.context = context;
    this.messages = context.messages();
    this.fields = fields.stream().map(field -> field.on(context.host())).toList();
    secret = new Label(messages.text("preferences.subscription.secret"));
    secret.getStyleClass().add("preference-hint");
    secret.setWrapText(true);
    message.getStyleClass().add("preference-message");
    message.pseudoClassStateChanged(PseudoClass.getPseudoClass("error"), true);
    message.setWrapText(true);
    message.managedProperty().bind(message.visibleProperty());
    message.visibleProperty().bind(message.textProperty().isNotEmpty());
    add = new Button(messages.text("preferences.subscription.add"));
    add.setMinWidth(Region.USE_PREF_SIZE);
    add.setOnAction(_ -> add());
    box = new VBox(secret, list, message, add);
    box.getStyleClass().add("preference-subscriptions");
    context.calendars().subscriptions().addListener(listener);
    context.calendars().lines().addListener(listener);
    refresh();
  }

  private static boolean isAddress(Field field) {
    return field.key().equals("url");
  }

  private static Button button(Icon icon) {
    Button button = new Button(null, icon.node());
    button.getStyleClass().add("icon-button");
    // Else it is that of a text, which it has not, and is not the same each time.
    button.setMinHeight(Region.USE_PREF_SIZE);
    button.setTooltip(new Tooltip());
    return button;
  }

  private void say(Button button, String key, String name) {
    String text = messages.text(key, name);
    button.setAccessibleText(text);
    button.getTooltip().setText(text);
  }

  // --- How they stand ----------------------------------------------------------

  /** Returns what was read of an item of the file, which is known by its address. */
  private Optional<SubscribedCalendar> subscribed(Map<?, ?> item) {
    String key = SecretAddress.key(Declaring.text(item, "url"));
    return context.calendars().subscriptions().getValue().stream()
        .filter(one -> one.key().equals(key))
        .findFirst();
  }

  private String standing(Optional<SubscribedCalendar> found) {
    if (found.isEmpty()) {
      return sentence(messages.text("calendar.subscription.never-read"));
    }
    SubscribedCalendar one = found.get();
    SubscriptionWords words = context.calendars().words().get();
    if (one.ownExport()) {
      return words.standing(one);
    }
    String reason = words.reason(one).orElse("");
    return switch (one.state()) {
      case SubscriptionState.NeverRead _, SubscriptionState.Read _ -> sentence(words.standing(one));
      case SubscriptionState.NotReached _ ->
          capitalised(messages.text("calendar.subscriptions.reason", words.standing(one), reason));
      case SubscriptionState.NoCalendar _ -> sentence(reason);
    };
  }

  private static String sentence(String words) {
    return capitalised(words) + ".";
  }

  private static String capitalised(String words) {
    int first = words.offsetByCodePoints(0, 1);
    return words.substring(0, first).toUpperCase(Locale.ROOT) + words.substring(first);
  }

  // --- The section -------------------------------------------------------------

  @Override
  public Node node() {
    return box;
  }

  @Override
  public Stream<Section> all() {
    return Stream.concat(Stream.of(this), rows.stream().map(row -> row.form));
  }

  @Override
  public void refresh() {
    int size = context.store().items(ARRAY).size();
    // Those that are added and removed here are in their place already.
    while (saved() > size) {
      drop(rows.get(saved() - 1));
    }
    while (saved() < size) {
      rows.add(saved(), new Row(saved(), Optional.empty()));
    }
    arrange();
    rows.forEach(row -> row.form.refresh());
    showRows();
  }

  private int saved() {
    return (int) rows.stream().filter(row -> !row.isNew()).count();
  }

  /** Puts the rows in their order; what has the keyboard keeps it if the order is the same. */
  private void arrange() {
    List<Node> nodes = rows.stream().<Node>map(row -> row.node).toList();
    if (!nodes.equals(list.getChildren())) {
      list.getChildren().setAll(nodes);
    }
    for (int i = 0; i < rows.size(); i++) {
      rows.get(i).form.moveTo(ARRAY.item(i));
      rows.get(i).node.pseudoClassStateChanged(FIRST, i == 0);
    }
    Section.show(list, !rows.isEmpty());
    Section.show(secret, !rows.isEmpty());
  }

  private void showRows() {
    List<Map<?, ?>> items = context.store().items(ARRAY);
    for (int i = 0; i < rows.size(); i++) {
      rows.get(i).show(items, i);
    }
  }

  @Override
  public boolean filter(boolean changedOnly) {
    this.changedOnly = changedOnly;
    rows.forEach(row -> row.form.filter(changedOnly));
    boolean shown = !changedOnly || !rows.isEmpty();
    Section.show(box, shown);
    return shown;
  }

  @Override
  public Optional<Spot> spot(Setting setting) {
    if (!setting.isIn(ARRAY)) {
      return Optional.empty();
    }
    PreferencesDocument document = context.store().document();
    return IntStream.range(0, rows.size())
        .boxed()
        .sorted(
            Comparator.comparing(
                index -> changedOnly && !setting.isSetIn(ARRAY.item(index), document)))
        .flatMap(index -> rows.get(index).form.spot(setting).stream())
        .findFirst()
        .or(() -> Optional.of(new Spot(box, add)));
  }

  @Override
  public void close() {
    rows.forEach(row -> row.form.close());
    context.calendars().subscriptions().removeListener(listener);
    context.calendars().lines().removeListener(listener);
  }

  // --- What the user does ------------------------------------------------------

  /** Adds one on the page, or goes to the one that has no address yet. */
  private void add() {
    message.setText("");
    if (rows.stream().noneMatch(Row::isNew)) {
      rows.add(new Row(rows.size(), Optional.of(new NewSubscription(context.store(), ARRAY))));
      arrange();
      showRows();
    }
    rows.getLast()
        .form
        .editor(ARRAY.item(rows.size() - 1).key("url"))
        .ifPresent(editor -> editor.control().requestFocus());
  }

  private void drop(Row row) {
    row.form.close();
    rows.remove(row);
  }

  private void remove(Row row) {
    if (row.isNew()) {
      leave(row);
      return;
    }
    context
        .store()
        .whenIdle(() -> {
          int index = rows.indexOf(row);
          if (index >= 0) {
            change(new PreferencesChange.Remove(ARRAY.item(index)), () -> leave(row));
          }
        });
  }

  /** Takes a row off the page; the keyboard goes to the next one. */
  private void leave(Row row) {
    int index = rows.indexOf(row);
    drop(row);
    arrange();
    showRows();
    if (rows.isEmpty()) {
      add.requestFocus();
    } else {
      rows.get(Math.min(index, rows.size() - 1)).remove.requestFocus();
    }
  }

  private void exchange(Row row, int step) {
    context
        .store()
        .whenIdle(() -> {
          int index = rows.indexOf(row);
          int target = index + step;
          if (index < 0 || target < 0 || target >= saved()) {
            return;
          }
          change(
              new PreferencesChange.Exchange(ARRAY, Math.min(index, target)),
              () -> {
                rows.set(index, rows.get(target));
                rows.set(target, row);
                arrange();
                showRows();
                Button button = step < 0 ? row.up : row.down;
                (button.isDisabled() ? step < 0 ? row.down : row.up : button).requestFocus();
              });
        });
  }

  /** Changes the order or the number of the rows; nothing is written in them meanwhile. */
  private void change(PreferencesChange change, Runnable then) {
    message.setText("");
    list.setDisable(true);
    context
        .store()
        .submit(
            List.of(change),
            outcome -> {
              list.setDisable(false);
              switch (outcome) {
                case EditOutcome.Written _ -> then.run();
                case EditOutcome.Outdated _ -> {
                  context.notice().accept(messages.text("preferences.outdated"));
                  context.reload().run();
                }
                case EditOutcome.Refused(Phrase reason, List<PreferenceProblem> problems) ->
                    fail(problems.isEmpty() ? reason : problems.getFirst().what());
                case EditOutcome.Failed(Phrase reason) -> fail(reason);
              }
            });
  }

  private void fail(Phrase reason) {
    message.setText(messages.text("preferences.not-saved", Phrases.text(reason, messages)));
  }

  // --- For the tests -----------------------------------------------------------

  int size() {
    return rows.size();
  }

  Button addButton() {
    return add;
  }

  Button removeButton(int index) {
    return rows.get(index).remove;
  }

  Button upButton(int index) {
    return rows.get(index).up;
  }

  Button downButton(int index) {
    return rows.get(index).down;
  }

  String title(int index) {
    return rows.get(index).title.getText();
  }

  /** How one stands, in words. */
  String state(int index) {
    return rows.get(index).state.getText();
  }

  CalendarBoxes boxes(int index) {
    return rows.get(index).shown;
  }

  String message() {
    return message.getText();
  }
}
