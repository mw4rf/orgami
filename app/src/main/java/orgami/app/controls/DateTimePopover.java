package orgami.app.controls;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.controls.ChoiceButton.Choice;
import orgami.app.i18n.Messages;
import orgami.app.model.DateInput;
import orgami.app.model.DateInput.Rejected;
import orgami.app.model.DateInput.Typed;
import orgami.app.model.DateWords;
import orgami.app.write.DateDraft;
import orgami.app.write.DateDraft.Shift;
import orgami.app.write.DateDraft.Times;
import orgami.app.write.DateDraft.Wanted;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.preferences.DatePreferences;
import orgami.engine.preferences.DatePreferences.Clock;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.Interval;
import orgami.orgcore.timestamp.Repeater;

/**
 * The editor of a date (plan/UI.md §6): a field for what is typed, a month, the time, the repeater
 * and the warning. It lies over the window beside what it is for. It knows neither files nor
 * operations: it answers with a {@link DateDraft}, and is told by its {@link Request} what is
 * possible.
 *
 * <p>Keys: Enter sets the date, from every field and from the month; Escape gives up, as a press
 * beside the popover does; Tab stays inside.
 */
public final class DateTimePopover extends Region {
  /** What the date is for the entry. */
  public enum Kind {
    SCHEDULED,
    DEADLINE,
    /** A timestamp of the text, whose cookies cannot be changed. */
    TIMESTAMP;

    private String key() {
      return "popover.date." + name().toLowerCase(Locale.ROOT);
    }
  }

  /**
   * What the user is told of a draft.
   *
   * @param blocks whether it cannot be set
   */
  public record Advice(boolean blocks, String text) {}

  /**
   * What the popover opens on.
   *
   * @param about what the date belongs to, such as the title of the entry
   * @param removable whether there is a date to remove
   * @param several whether it is for entries that each may keep their own time and cookies
   * @param keepsCookie whether the repeater and the delay cannot both be taken away
   * @param timed whether the times can be changed
   * @param remark what is always told; may be empty
   */
  public record Request(
      Kind kind,
      String about,
      DateDraft draft,
      boolean removable,
      boolean several,
      boolean keepsCookie,
      boolean timed,
      String remark,
      Function<DateDraft, Optional<Advice>> advice) {
    /**
     * Returns a request for an entry that does not exist yet, whose date can be anything.
     *
     * @param proposed the day that is shown first if there is no date
     */
    public static Request forNewEntry(
        Kind kind, String about, Optional<PlannedDate> now, LocalDate proposed) {
      DateDraft draft =
          now.map(date ->
                  new DateDraft(
                      date.when().date().toLocalDate().orElse(proposed),
                      Wanted.of(
                          date.when().start().map(start -> new Times(start, date.when().end()))),
                      Wanted.of(date.repeater()),
                      Wanted.of(date.delay())))
              .orElseGet(() -> DateDraft.on(proposed));
      return new Request(
          kind, about, draft, now.isPresent(), false, false, true, "", _ -> Optional.empty());
    }

    /** Does not print the title. */
    @Override
    public String toString() {
      return "Request[" + kind + "]";
    }
  }

  /** What the user has decided. */
  public sealed interface Answer {}

  /** The date is to be this. */
  public record Chosen(DateDraft draft) implements Answer {}

  /** There is to be no date. */
  public record Removed() implements Answer {}

  private enum TimeChoice {
    OWN("popover.date.own"),
    NONE("popover.date.time.none"),
    GIVEN("popover.date.time.given");

    private final String key;

    TimeChoice(String key) {
      this.key = key;
    }
  }

  private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");

  /** The clock has two halves, whose names need room. */
  private static final PseudoClass HALVES = PseudoClass.getPseudoClass("halves");

  private static final Pattern NUMBER = Pattern.compile("\\d{1,9}");
  private static final double GAP = 4;
  private static final double MARGIN = 8;

  /** The month and the fields beside it, with their margins. */
  private static final double SIDE_BY_SIDE = 600;

  private final Messages messages;
  private final StackPane overlay;
  private final Request request;
  private final Consumer<Answer> answer;
  private final DateWords words;
  private final DateInput input;
  private final ChangeListener<Node> focus = (_, _, owner) -> focusMoved(owner);

  private final VBox card = new VBox();
  private final TextField typed = new SpokenField();
  private final Label reading = new Label();
  private final MiniMonth month;
  private final ChoiceButton time;
  private final TextField start = new SpokenField();
  private final TextField end = new SpokenField();
  private final HBox timeFields = new HBox();
  private final Cookie repeat;
  private final Cookie warning;
  private final FlowPane shortcuts = new FlowPane();
  private final Label limit = new Label();
  private final Label advice = new Label();
  private final Button set = new Button();
  private final Button remove = new Button();
  private final Button cancel = new Button();

  /** The day chosen, and the times, before what is typed now. */
  private LocalDate dayBefore;

  /** What becomes of the time of several entries; for one, its fields say it. */
  private TimeChoice timeChoice = TimeChoice.GIVEN;

  private TimeChoice timeBefore = TimeChoice.GIVEN;
  private String startBefore;
  private String endBefore;
  private LocalDate day;

  /** By how much the date of each of several entries moves, in place of the day. */
  private Optional<Shift> shift = Optional.empty();

  private Optional<Shift> shiftBefore = Optional.empty();

  /** Whether the controls are being filled, and not by the user. */
  private boolean filling;

  private Runnable onClosed = () -> {};
  private Node place;
  private Node before;
  private Bounds anchor;

  /**
   * @param overlay what lies over the content of the window
   * @param weekendDays the days of the weekend, for the button that goes to the next one
   * @param answer called at most once, after the popover is closed; not if the user gives up
   */
  public DateTimePopover(
      Messages messages,
      StackPane overlay,
      LocalDate today,
      DayOfWeek weekStart,
      List<DayOfWeek> weekendDays,
      Request request,
      Consumer<Answer> answer) {
    this.messages = messages;
    this.overlay = overlay;
    this.request = request;
    this.answer = answer;
    this.words = new DateWords(messages, today);
    this.input = new DateInput(messages, today, request.draft().day());
    this.month = new MiniMonth(messages, today);
    boolean deadline = request.kind() == Kind.DEADLINE;
    this.time = new ChoiceButton(messages.text("popover.date.time"));
    this.repeat = new Cookie("repeat", List.of("cumulate", "catch-up", "restart"), 1);
    this.warning = new Cookie(deadline ? "warning" : "delay", List.of("given"), 0);
    getStyleClass().add("date-popover");

    month.setToday(today, weekStart);
    month.setOnDay(this::choose);
    month.setOnStep(this::choose);
    addShortcuts(today, weekStart, weekendDays);
    build();
    fill(request.draft());
    listen();
    update();
  }

  // --- The parts -------------------------------------------------------------

  private void build() {
    Label heading = label(messages.text(request.kind().key()), "date-popover-title");
    Label about = label(request.about(), "date-popover-about");
    typed.setPromptText(
        messages.text(
            request.several() && request.removable()
                ? "popover.date.prompt.several"
                : request.timed() ? "popover.date.prompt" : "popover.date.prompt.day"));
    typed.setAccessibleText(messages.text("popover.date.typed"));
    start.setAccessibleText(messages.text("popover.date.start"));
    end.setAccessibleText(messages.text("popover.date.end"));
    for (TextField time : List.of(start, end)) {
      time.getStyleClass().add("time-field");
      time.pseudoClassStateChanged(HALVES, messages.dates().clock() == Clock.HOURS_12);
      time.setDisable(!request.timed());
    }
    reading.getStyleClass().add("date-reading");
    limit.getStyleClass().add("date-remark");
    advice.getStyleClass().add("date-remark");
    for (Label wrapped : List.of(reading, limit, advice)) {
      wrapped.setWrapText(true);
      wrapped.setMinHeight(USE_PREF_SIZE);
    }

    VBox fields = new VBox(typed, reading);
    if (!shortcuts.getChildren().isEmpty()) {
      fields.getChildren().add(shortcuts);
    }
    fields.getStyleClass().add("date-fields");
    GridPane.setHgrow(fields, Priority.ALWAYS);
    if (request.timed()) {
      timeFields.getStyleClass().add("date-row");
      timeFields.getChildren().addAll(start, label("–", "field-name"), end);
      HBox row = row("popover.date.time", timeFields);
      if (request.several()) {
        HBox.setHgrow(time, Priority.ALWAYS);
        row.getChildren().add(1, time);
      }
      fields.getChildren().add(row);
    }
    if (request.kind() != Kind.TIMESTAMP) {
      repeat
          .interval
          .getChildren()
          .addFirst(label(messages.text("popover.date.every"), "field-name"));
      HBox every = row("", repeat.interval);
      every.managedProperty().bind(repeat.interval.visibleProperty());
      every.visibleProperty().bind(repeat.interval.visibleProperty());
      fields
          .getChildren()
          .addAll(
              row("popover.date.repeat", repeat.kind),
              every,
              limit,
              row(
                  request.kind() == Kind.DEADLINE ? "popover.date.warning" : "popover.date.delay",
                  warning.kind,
                  warning.interval));
    }
    GridPane body = new GridPane();
    body.add(month, 0, 0);
    // A narrow window has no room for both in a line.
    boolean stacked = overlay.getWidth() > 0 && overlay.getWidth() < SIDE_BY_SIDE;
    body.add(fields, stacked ? 0 : 1, stacked ? 1 : 0);
    if (stacked) {
      GridPane.setHalignment(month, HPos.CENTER);
      GridPane.setFillWidth(month, false);
      fields.setMinWidth(0);
    }
    body.getStyleClass().add("date-body");

    set.setText(messages.text("popover.date.set"));
    set.getStyleClass().add("primary-button");
    set.setOnAction(_ -> commit());
    remove.setText(messages.text("popover.date.remove"));
    remove.setOnAction(_ -> answer(new Removed()));
    cancel.setText(messages.text("popover.date.cancel"));
    cancel.setOnAction(_ -> close());
    FlowPane actions = new FlowPane(set, cancel);
    if (request.removable()) {
      actions.getChildren().add(1, remove);
    }
    actions.getStyleClass().add("date-actions");

    Node content = body;
    if (stacked) {
      // One above the other, they may be higher than the window.
      ScrollPane scroll = new ScrollPane(body);
      scroll.getStyleClass().add("date-scroll");
      scroll.setFitToWidth(true);
      scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
      scroll.setFocusTraversable(false);
      scroll.setMinHeight(0);
      VBox.setVgrow(scroll, Priority.ALWAYS);
      content = scroll;
    }
    card.getChildren().addAll(heading, about, content, advice, actions);
    card.getStyleClass().add("date-card");
    card.setAccessibleRole(AccessibleRole.PARENT);
    card.setAccessibleText(messages.text(request.kind().key()) + ", " + request.about());
    getChildren().add(card);
    // What is pressed around the card is not meant for what lies under the popover.
    card.addEventHandler(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
    addEventHandler(
        MouseEvent.MOUSE_PRESSED,
        event -> {
          close();
          event.consume();
        });
    addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
  }

  /** Each takes its day in place of what is typed, as a day of the month does. */
  private void addShortcuts(LocalDate today, DayOfWeek weekStart, List<DayOfWeek> weekendDays) {
    shortcuts.getStyleClass().add("date-shortcuts");
    for (DatePreferences.Shortcut shortcut : messages.dates().shortcuts()) {
      shortcut
          .day(today, weekStart, weekendDays)
          .ifPresent(value -> {
            Button button = new Button(messages.text("popover.date.shortcut." + shortcut.word()));
            button.setAccessibleHelp(words.full(value));
            button.setOnAction(_ -> choose(value));
            shortcuts.getChildren().add(button);
          });
    }
  }

  private HBox row(String key, Node... nodes) {
    Label name = label(key.isEmpty() ? "" : messages.text(key), "field-name");
    name.getStyleClass().add("date-row-name");
    HBox row = new HBox(name);
    row.getChildren().addAll(nodes);
    row.getStyleClass().add("date-row");
    return row;
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    return label;
  }

  /** The choice of a repeater or of a delay, and its interval. */
  private final class Cookie {
    private static final String OWN = "own";
    private static final String NONE = "none";

    private final String key;
    private final List<String> kinds;
    private final int least;
    private final ChoiceButton kind;
    private final TextField amount = new SpokenField();
    private final ChoiceButton unit;
    private final HBox interval;
    private String chosen = NONE;
    private Interval.Unit chosenUnit = Interval.Unit.DAY;

    /**
     * @param kinds those that have an interval
     * @param least the smallest amount
     */
    Cookie(String name, List<String> kinds, int least) {
      this.key = "popover.date." + name;
      this.kinds = kinds;
      this.least = least;
      kind = new ChoiceButton(messages.text(key));
      unit = new ChoiceButton(messages.text(key + ".unit"));
      amount.setAccessibleText(messages.text(key + ".amount"));
      amount.getStyleClass().add("amount-field");
      amount.setText("1");
      interval = new HBox(amount, unit);
      interval.getStyleClass().add("date-row");
      HBox.setHgrow(kind, Priority.ALWAYS);
    }

    boolean isGiven() {
      return kinds.contains(chosen);
    }

    void fill(String value, Interval of) {
      chosen = value;
      amount.setText(Integer.toString(of.amount()));
      chosenUnit = of.unit();
    }

    private void choose(String value) {
      chosen = value;
      update();
    }

    /**
     * @param optional whether there may be none
     */
    void show(boolean optional) {
      List<String> offered = new ArrayList<>();
      if (request.several()) {
        offered.add(OWN);
      }
      if (optional || chosen.equals(NONE)) {
        offered.add(NONE);
      }
      offered.addAll(kinds);
      kind.show(
          text(chosen),
          offered.stream()
              .map(value -> new Choice(text(value), value.equals(chosen), () -> choose(value)))
              .toList());
      unit.show(
          unitName(chosenUnit),
          Stream.of(Interval.Unit.values())
              .map(value ->
                  new Choice(
                      unitName(value),
                      value == chosenUnit,
                      () -> {
                        chosenUnit = value;
                        update();
                      }))
              .toList());
      interval.setVisible(isGiven());
      interval.setManaged(isGiven());
    }

    private String text(String value) {
      return messages.text(value.equals(OWN) ? "popover.date.own" : key + "." + value);
    }

    /** Returns the interval, or nothing if the amount is no number that Org writes. */
    Optional<Interval> interval() {
      String text = amount.getText().strip();
      boolean valid = NUMBER.matcher(text).matches() && Integer.parseInt(text) >= least;
      amount.pseudoClassStateChanged(INVALID, isGiven() && !valid);
      return valid
          ? Optional.of(new Interval(Integer.parseInt(text), chosenUnit))
          : Optional.empty();
    }

    <T> Wanted<T> wanted(Function<Interval, T> maker) {
      return switch (chosen) {
        case OWN -> new Wanted.Own<>();
        case NONE -> new Wanted.None<>();
        default -> new Wanted.Given<>(maker.apply(interval().orElseThrow()));
      };
    }
  }

  private String unitName(Interval.Unit unit) {
    return messages.text("popover.date.unit." + unit.name().toLowerCase(Locale.ROOT));
  }

  // --- What the controls hold --------------------------------------------------

  private void fill(DateDraft draft) {
    filling = true;
    day = draft.day();
    showTimes(given(draft.time()));
    if (request.several()) {
      timeChoice =
          switch (draft.time()) {
            case Wanted.Own<Times> _ -> TimeChoice.OWN;
            case Wanted.None<Times> _ -> TimeChoice.NONE;
            case Wanted.Given<Times> _ -> TimeChoice.GIVEN;
          };
    }
    month.goTo(day);
    remember();
    switch (draft.repeater()) {
      case Wanted.Given<Repeater>(Repeater value) -> repeat.fill(kind(value), value.interval());
      case Wanted.Own<Repeater> _ -> repeat.chosen = Cookie.OWN;
      case Wanted.None<Repeater> _ -> {}
    }
    switch (draft.delay()) {
      case Wanted.Given<Delay>(Delay value) -> warning.fill("given", value.interval());
      case Wanted.Own<Delay> _ -> warning.chosen = Cookie.OWN;
      case Wanted.None<Delay> _ -> {}
    }
    filling = false;
  }

  private static String kind(Repeater repeater) {
    return switch (repeater.kind()) {
      case CUMULATE -> "cumulate";
      case CATCH_UP -> "catch-up";
      case RESTART -> "restart";
    };
  }

  private void showTimes(Optional<Times> times) {
    showTimes(times.map(Times::start), times.flatMap(Times::end));
  }

  private void showTimes(Optional<ClockTime> from, Optional<ClockTime> to) {
    start.setText(from.map(time -> words.time(time, Optional.empty())).orElse(""));
    end.setText(to.map(time -> words.time(time, Optional.empty())).orElse(""));
  }

  private void listen() {
    typed.textProperty().addListener((_, _, _) -> whenUser(this::type));
    for (TextField time : List.of(start, end)) {
      time.textProperty()
          .addListener((_, _, _) ->
              whenUser(() -> {
                if (input.read(typed.getText()) instanceof Typed) {
                  forgetTyped();
                } else {
                  startBefore = start.getText();
                  endBefore = end.getText();
                }
              }));
    }
    for (TextField amount : List.of(repeat.amount, warning.amount)) {
      amount.textProperty().addListener((_, _, _) -> whenUser(() -> {}));
    }
  }

  private void whenUser(Runnable change) {
    if (!filling) {
      filling = true;
      change.run();
      filling = false;
      update();
    }
  }

  /**
   * Takes what is typed, on top of what was there before: on the way to {@code 14:00} there is
   * {@code 14}, which is a day.
   */
  private void type() {
    day = dayBefore;
    shift = shiftBefore;
    timeChoice = timeBefore;
    start.setText(startBefore);
    end.setText(endBefore);
    if (input.read(typed.getText()) instanceof Typed(var typedDay, var times)) {
      if (typedDay.isPresent()) {
        // Each of several entries has a date of its own to count from.
        shift = request.several() ? DateInput.shift(typed.getText()) : Optional.empty();
        day = shift.isPresent() ? dayBefore : typedDay.get();
      }
      if (request.timed()) {
        times.ifPresent(value -> {
          timeChoice = TimeChoice.GIVEN;
          showTimes(times);
        });
      }
    }
    month.goTo(day);
  }

  /** Takes a day of the month in place of what is typed; the times stay. */
  private void choose(LocalDate value) {
    if (DateDraft.isWritable(value)) {
      whenUser(() -> {
        day = value;
        shift = Optional.empty();
        forgetTyped();
      });
    } else {
      month.goTo(day);
    }
  }

  private void forgetTyped() {
    typed.clear();
    remember();
  }

  private void remember() {
    dayBefore = day;
    shiftBefore = shift;
    timeBefore = timeChoice;
    startBefore = start.getText();
    endBefore = end.getText();
  }

  /** What the controls say, or why it says nothing. */
  private sealed interface Reading {}

  private record Read(DateDraft draft) implements Reading {}

  private record Problem(String text) implements Reading {}

  private Reading read() {
    boolean repeats = !repeat.isGiven() | repeat.interval().isPresent();
    boolean warns = !warning.isGiven() | warning.interval().isPresent();
    Optional<Optional<ClockTime>> from = time(start);
    Optional<Optional<ClockTime>> to = time(end);
    switch (input.read(typed.getText())) {
      case Rejected(DateInput.Problem problem, String word) -> {
        return new Problem(messages.text(problem.key(), word));
      }
      case Typed(_, var times) -> {
        if (times.isPresent() && !request.timed()) {
          return new Problem(messages.text("popover.date.problem.no-time"));
        }
      }
    }
    boolean timed = request.timed() && timeChoice == TimeChoice.GIVEN;
    if (timed && (from.isEmpty() || to.isEmpty())) {
      TextField wrong = from.isEmpty() ? start : end;
      return new Problem(messages.text(DateInput.Problem.INVALID_TIME.key(), wrong.getText()));
    }
    if (timed && from.get().isEmpty() && to.get().isPresent()) {
      return new Problem(messages.text("popover.date.problem.end-alone"));
    }
    if (timed && request.several() && from.get().isEmpty()) {
      // Nothing is taken from several entries but by the choice that says so.
      return new Problem(messages.text("popover.date.problem.no-start"));
    }
    if (!repeats || !warns) {
      return new Problem(messages.text("popover.date.problem.number"));
    }
    if (shift.isPresent() && !request.removable()) {
      return new Problem(messages.text("popover.date.problem.no-date"));
    }
    DateDraft draft =
        new DateDraft(
            day, wantedTime(from, to), repeat.wanted(this::repeater), warning.wanted(this::delay));
    return new Read(shift.map(draft::moving).orElse(draft));
  }

  private Wanted<Times> wantedTime(
      Optional<Optional<ClockTime>> from, Optional<Optional<ClockTime>> to) {
    if (!request.timed()) {
      return request.draft().time();
    }
    return switch (timeChoice) {
      case OWN -> new Wanted.Own<>();
      case NONE -> new Wanted.None<>();
      case GIVEN -> Wanted.of(from.orElseThrow().map(value -> new Times(value, to.orElseThrow())));
    };
  }

  /** Returns what a field has, which may be no time; nothing at all if it is wrong. */
  private static Optional<Optional<ClockTime>> time(TextField field) {
    Optional<ClockTime> time = DateInput.time(field.getText());
    boolean valid = field.getText().isBlank() || time.isPresent();
    field.pseudoClassStateChanged(INVALID, !valid);
    return valid ? Optional.of(time) : Optional.empty();
  }

  private Repeater repeater(Interval interval) {
    Repeater.Kind kind =
        switch (repeat.chosen) {
          case "cumulate" -> Repeater.Kind.CUMULATE;
          case "catch-up" -> Repeater.Kind.CATCH_UP;
          default -> Repeater.Kind.RESTART;
        };
    Repeater plain = new Repeater(kind, interval, Optional.empty());
    // The limit of a habit stays as long as the rest does; no operation is known to write another.
    return given(request.draft().repeater())
        .filter(old -> new Repeater(old.kind(), old.interval(), Optional.empty()).equals(plain))
        .orElse(plain);
  }

  private Delay delay(Interval interval) {
    return given(request.draft().delay())
        .filter(old -> old.interval().equals(interval))
        .orElseGet(() -> new Delay(false, interval));
  }

  private static <T> Optional<T> given(Wanted<T> wanted) {
    return wanted instanceof Wanted.Given<T>(T value) ? Optional.of(value) : Optional.empty();
  }

  /** Shows what the controls say, and what is wrong with it. */
  private void update() {
    Reading now = read();
    month.setCurrent(day);
    showTimeChoice();
    // Of the two, the one that is left cannot be taken away.
    repeat.show(!request.keepsCookie() || !warning.chosen.equals(Cookie.NONE));
    warning.show(!request.keepsCookie() || !repeat.chosen.equals(Cookie.NONE));
    Optional<Advice> told =
        now instanceof Read(DateDraft draft) ? request.advice().apply(draft) : Optional.empty();
    switch (now) {
      case Problem(String text) -> reading.setText(text);
      case Read(DateDraft draft) -> {
        String title = draft.shift().map(this::text).orElseGet(() -> words.title(draft.day()));
        reading.setText(
            given(draft.time())
                .map(times ->
                    messages.text("date.with-time", title, words.time(times.start(), times.end())))
                .orElse(title));
        Optional<Interval> longest = given(draft.repeater()).flatMap(Repeater::limit);
        limit.setText(
            longest
                .map(value ->
                    messages.text("popover.date.limit", length(value.amount(), value.unit())))
                .orElse(""));
      }
    }
    boolean wrong = now instanceof Problem;
    reading.pseudoClassStateChanged(INVALID, wrong);
    typed.pseudoClassStateChanged(INVALID, input.read(typed.getText()) instanceof Rejected);
    typed.setAccessibleHelp(reading.getText());
    visible(limit, !wrong && !limit.getText().isEmpty() && repeat.isGiven());
    advice.setText(told.map(Advice::text).orElse(request.remark()));
    advice.pseudoClassStateChanged(INVALID, told.filter(Advice::blocks).isPresent());
    visible(advice, !advice.getText().isEmpty());
    set.setDisable(wrong || told.filter(Advice::blocks).isPresent());
    set.setAccessibleHelp(
        Stream.of(reading.getText(), advice.getText())
            .filter(text -> !text.isEmpty())
            .reduce((one, other) -> one + ". " + other)
            .orElse(""));
  }

  private String text(Shift by) {
    Interval.Unit unit =
        switch (by.unit()) {
          case WEEKS -> Interval.Unit.WEEK;
          case MONTHS -> Interval.Unit.MONTH;
          case YEARS -> Interval.Unit.YEAR;
          default -> Interval.Unit.DAY;
        };
    return messages.text(
        by.amount() < 0 ? "popover.date.shift.earlier" : "popover.date.shift.later",
        length(Math.abs(by.amount()), unit));
  }

  private String length(long amount, Interval.Unit unit) {
    return messages.count("popover.date.length." + unit.name().toLowerCase(Locale.ROOT), amount);
  }

  private void showTimeChoice() {
    time.show(
        messages.text(timeChoice.key),
        Stream.of(TimeChoice.values())
            .map(value ->
                new Choice(
                    messages.text(value.key),
                    value == timeChoice,
                    () ->
                        whenUser(() -> {
                          timeChoice = value;
                          forgetTyped();
                        })))
            .toList());
    visible(timeFields, timeChoice == TimeChoice.GIVEN);
  }

  private static void visible(Node node, boolean visible) {
    node.setVisible(visible);
    node.setManaged(visible);
  }

  // --- Opening and closing -----------------------------------------------------

  /** Opens beside a node, which must be in the window. */
  public void open(Node beside) {
    place = beside;
    anchor = overlay.sceneToLocal(beside.localToScene(beside.getLayoutBounds()));
    Scene scene = overlay.getScene();
    before = scene.getFocusOwner();
    overlay.getChildren().add(this);
    // What scrolls has its content once it has its style.
    applyCss();
    typed.requestFocus();
    scene.focusOwnerProperty().addListener(focus);
  }

  public boolean isOpen() {
    return getParent() != null;
  }

  /** What it was opened beside: the keyboard has not left what contains that. */
  Node place() {
    return place;
  }

  public void setOnClosed(Runnable action) {
    onClosed = action;
  }

  /** Closes without an answer and gives the focus back. */
  public void close() {
    if (!isOpen()) {
      return;
    }
    Node back = before;
    remove();
    if (back != null && back.getScene() == overlay.getScene()) {
      back.requestFocus();
    } else {
      overlay.getScene().getRoot().requestFocus();
    }
  }

  private void remove() {
    overlay.getScene().focusOwnerProperty().removeListener(focus);
    overlay.getChildren().remove(this);
    before = null;
    onClosed.run();
  }

  private void focusMoved(Node owner) {
    // Nothing has the focus for a moment when a node goes.
    if (owner != null && !isIn(this, owner) && isOpen()) {
      remove();
    }
  }

  private void answer(Answer given) {
    if (isOpen()) {
      close();
      answer.accept(given);
    }
  }

  private void commit() {
    if (read() instanceof Read(DateDraft draft)
        && request.advice().apply(draft).filter(Advice::blocks).isEmpty()) {
      answer(new Chosen(draft));
    }
  }

  private void keyPressed(KeyEvent event) {
    if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
      return;
    }
    Node owner = getScene().getFocusOwner();
    switch (event.getCode()) {
      case ESCAPE -> close();
      case ENTER -> enter(owner);
      case TAB -> {
        // The keyboard goes round and does not leave. A traversal shows the focus.
        if (event.isShiftDown() && owner == month.firstStop()) {
          set.getParent()
              .getChildrenUnmodifiable()
              .reversed()
              .get(1)
              .requestFocusTraversal(TraversalDirection.NEXT);
        } else if (!event.isShiftDown() && owner == cancel) {
          month.requestFocusTraversal(TraversalDirection.NEXT);
        } else {
          return;
        }
      }
      default -> {
        return;
      }
    }
    event.consume();
  }

  private void enter(Node owner) {
    switch (owner) {
      case Button button -> button.fire();
      case ChoiceButton choice -> choice.show();
      case null, default -> {
        if (isIn(month, owner)) {
          choose(month.cursor());
        }
        commit();
      }
    }
  }

  private static boolean isIn(Node ancestor, Node owner) {
    Node node = owner;
    while (node != null && node != ancestor) {
      node = node.getParent();
    }
    return node != null;
  }

  /** Below what it is for, else above, else at its side; always inside the window. */
  @Override
  protected void layoutChildren() {
    double width = Math.min(card.prefWidth(-1), getWidth() - 2 * MARGIN);
    double height = Math.min(card.prefHeight(width), getHeight() - 2 * MARGIN);
    double x = anchor.getMinX();
    double y = anchor.getMaxY() + GAP;
    if (y + height > getHeight() - MARGIN) {
      y = anchor.getMinY() - GAP - height;
      if (y < MARGIN) {
        double left = anchor.getMinX() - GAP - width;
        x = left >= MARGIN ? left : anchor.getMaxX() + GAP;
        y = anchor.getMinY();
      }
    }
    card.resizeRelocate(
        Math.round(Math.max(MARGIN, Math.min(x, getWidth() - MARGIN - width))),
        Math.round(Math.max(MARGIN, Math.min(y, getHeight() - MARGIN - height))),
        width,
        height);
  }
}
