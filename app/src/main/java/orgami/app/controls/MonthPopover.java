package orgami.app.controls;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javafx.beans.value.ChangeListener;
import javafx.css.PseudoClass;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.DateInput;
import orgami.app.model.DateInput.Rejected;
import orgami.app.model.DateInput.Typed;
import orgami.app.model.DateWords;

/**
 * A month in little over the window, to go to a day; asked for a date, it has a field over the
 * month, which reads what is typed as every field of dates does and says what it has understood. It
 * lies beside what it is for, as the {@link DateTimePopover} does, and changes nothing by itself.
 *
 * <p>Keys: Enter takes the day of the field or of the month; Escape gives up, as a press beside the
 * popover does; Tab stays inside.
 */
public final class MonthPopover extends Region {
  private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
  private static final double GAP = 4;
  private static final double MARGIN = 8;

  /**
   * The days that it starts from.
   *
   * @param shown the day that the window shows
   * @param weekStart the first day of the weeks
   * @param shaded the days of the week that have a shade
   */
  public record Days(
      LocalDate today, LocalDate shown, DayOfWeek weekStart, Set<DayOfWeek> shaded) {}

  private final Messages messages;
  private final StackPane overlay;
  private final Days days;
  private final Consumer<LocalDate> choose;
  private final DateInput input;
  private final DateWords words;
  private final boolean typing;
  private final ChangeListener<Node> focus = (_, _, owner) -> focusMoved(owner);

  private final VBox card = new VBox();
  private final TextField typed = new SpokenField();
  private final Label reading = new Label();
  private final MiniMonth month;

  /** The day that the keyboard has gone to in the month; at first the one that is shown. */
  private LocalDate picked;

  private Runnable onClosed = () -> {};
  private Optional<Node> place = Optional.empty();
  private Node before;

  /**
   * @param overlay what lies over the content of the window
   * @param typing whether it has the field
   * @param choose called at most once, after the popover is closed; not if the user gives up
   */
  public MonthPopover(
      Messages messages, StackPane overlay, Days days, boolean typing, Consumer<LocalDate> choose) {
    this.messages = messages;
    this.overlay = overlay;
    this.days = days;
    this.typing = typing;
    this.choose = choose;
    this.picked = days.shown();
    this.input = new DateInput(messages, days.today(), days.shown());
    this.words = new DateWords(messages, days.today());
    this.month = new MiniMonth(messages, days.today());
    // The colours of the days are those of the choice of a date.
    getStyleClass().addAll("date-popover", "month-popover");
    month.setToday(days.today(), days.weekStart());
    month.setShaded(days.shaded());
    month.goTo(days.shown());
    month.setCurrent(days.shown());
    month.setOnDay(this::choose);
    month.setOnStep(this::step);
    build();
  }

  private void build() {
    if (typing) {
      Label title = new Label(messages.text("go-to-date.title"));
      title.getStyleClass().add("date-popover-title");
      title.setLabelFor(typed);
      typed.setPromptText(messages.text("popover.date.prompt.day"));
      typed.setAccessibleText(messages.text("go-to-date.typed"));
      typed.textProperty().addListener((_, _, _) -> read());
      reading.getStyleClass().add("date-reading");
      reading.setWrapText(true);
      reading.setMinHeight(USE_PREF_SIZE);
      card.getChildren().addAll(title, typed, reading);
      read();
    }
    card.getChildren().add(month);
    card.getStyleClass().add("date-card");
    card.setAccessibleRole(AccessibleRole.PARENT);
    card.setAccessibleText(messages.text(typing ? "go-to-date.title" : "small-month.name"));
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

  /** The month, whose marks are given by who opens it. */
  public MiniMonth month() {
    return month;
  }

  // --- What is typed ---------------------------------------------------------

  /**
   * Returns the day that is typed, if it is one; without a text the one that the keyboard has gone
   * to in the month, if it has.
   */
  private Optional<LocalDate> day() {
    if (typed.getText().isBlank()) {
      return Optional.of(picked).filter(day -> !day.equals(days.shown()));
    }
    return input.read(typed.getText()) instanceof Typed(Optional<LocalDate> day, var times)
            && times.isEmpty()
        ? day
        : Optional.empty();
  }

  /** Says what is understood, or what is wrong; the month goes to the day. */
  private void read() {
    String text = typed.getText().strip();
    Optional<String> problem =
        switch (input.read(text)) {
          case Rejected(DateInput.Problem why, String word) ->
              Optional.of(
                  switch (why) {
                    case UNKNOWN -> messages.text("go-to-date.unknown", word);
                    // There is no time to correct here.
                    case INVALID_TIME, SEVERAL_TIMES -> messages.text("period.sheet.no-time", text);
                    case NO_SUCH_DAY, SEVERAL_DAYS, AMBIGUOUS -> messages.text(why.key(), word);
                  });
          case Typed(_, var times) -> times.map(_ -> messages.text("period.sheet.no-time", text));
        };
    Optional<LocalDate> day = day();
    reading.setText(
        problem.or(() -> day.map(words::title)).orElseGet(() -> messages.text("go-to-date.empty")));
    reading.pseudoClassStateChanged(INVALID, problem.isPresent());
    typed.pseudoClassStateChanged(INVALID, problem.isPresent());
    typed.setAccessibleHelp(reading.getText());
    LocalDate marked = day.orElse(picked);
    month.goTo(marked);
    month.setCurrent(marked);
  }

  /** The keyboard has gone to a day of the month, in place of what is typed. */
  private void step(LocalDate day) {
    picked = day;
    // Without a text there is no change to follow.
    typed.clear();
    read();
  }

  // --- Opening and closing ---------------------------------------------------

  /** Opens beside a node of the window, or in the middle of the window without one. */
  public void open(Optional<Node> beside) {
    place = beside;
    Scene scene = overlay.getScene();
    before = scene.getFocusOwner();
    overlay.getChildren().add(this);
    applyCss();
    (typing ? typed : month.lastStop()).requestFocus();
    scene.focusOwnerProperty().addListener(focus);
  }

  public boolean isOpen() {
    return getParent() != null;
  }

  /** Sets what is done once it is closed, before the day that was chosen is told. */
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

  private void choose(LocalDate day) {
    if (isOpen()) {
      close();
      choose.accept(day);
    }
  }

  private void keyPressed(KeyEvent event) {
    if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
      return;
    }
    Node owner = getScene().getFocusOwner();
    switch (event.getCode()) {
      case ESCAPE -> close();
      case ENTER -> {
        switch (owner) {
          case Button button -> button.fire();
          case TextField _ -> day().ifPresent(this::choose);
          // The month takes the day that it is on.
          case null, default -> {
            return;
          }
        }
      }
      case TAB -> {
        // The keyboard goes round and does not leave. A traversal shows the focus.
        Node first = typing ? typed : month.firstStop();
        if (event.isShiftDown() && owner == first) {
          month
              .firstStop()
              .getParent()
              .getChildrenUnmodifiable()
              .getLast()
              .requestFocusTraversal(TraversalDirection.NEXT);
        } else if (!event.isShiftDown() && owner == month.lastStop()) {
          card.requestFocusTraversal(TraversalDirection.NEXT);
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

  private static boolean isIn(Node ancestor, Node owner) {
    Node node = owner;
    while (node != null && node != ancestor) {
      node = node.getParent();
    }
    return node != null;
  }

  /** Below what it is for, else above; always inside the window. */
  @Override
  protected void layoutChildren() {
    double width = Math.min(card.prefWidth(-1), getWidth() - 2 * MARGIN);
    double height = Math.min(card.prefHeight(width), getHeight() - 2 * MARGIN);
    Bounds anchor =
        place
            .filter(node -> node.getScene() == getScene())
            .map(node -> sceneToLocal(node.localToScene(node.getLayoutBounds())))
            .orElseGet(
                () -> new BoundingBox((getWidth() - width) / 2, (getHeight() - height) / 4, 0, 0));
    double x = anchor.getMinX();
    double y = anchor.getMaxY() + GAP;
    if (y + height > getHeight() - MARGIN) {
      y = anchor.getMinY() - GAP - height;
    }
    card.resizeRelocate(
        Math.round(Math.max(MARGIN, Math.min(x, getWidth() - MARGIN - width))),
        Math.round(Math.max(MARGIN, Math.min(y, getHeight() - MARGIN - height))),
        width,
        height);
  }
}
