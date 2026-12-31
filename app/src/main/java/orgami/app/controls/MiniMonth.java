package orgami.app.controls;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Polygon;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.theme.Icon;

/**
 * A month in little: today, the day shown, a dot under the days that have entries and a turned
 * corner on those that have a note. A click on a day, or Enter, asks for it; the arrows go from day
 * to day, Page Up and Down from month to month. The days are one stop of the Tab key.
 */
public final class MiniMonth extends VBox {
  private static final int WEEKS = 6;
  private static final double CORNER = 5;
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");
  private static final PseudoClass CURRENT = PseudoClass.getPseudoClass("current");
  private static final PseudoClass CURSOR = PseudoClass.getPseudoClass("cursor");
  private static final PseudoClass OUTSIDE = PseudoClass.getPseudoClass("outside");

  private final Messages messages;
  private final Label title = new Label();
  private final Button previous;
  private final Days days = new Days();
  private final ReadOnlyObjectWrapper<YearMonth> month = new ReadOnlyObjectWrapper<>(this, "month");
  private Consumer<LocalDate> onDay = day -> {};
  private Consumer<LocalDate> onStep = day -> {};
  private LocalDate today;
  private DayOfWeek weekStart = DayOfWeek.MONDAY;
  private Set<DayOfWeek> shaded = Set.of();
  private LocalDate current;
  private LocalDate cursor;
  private Set<LocalDate> marked = Set.of();
  private Set<LocalDate> noted = Set.of();
  private boolean filtered;
  private boolean closed;

  public MiniMonth(Messages messages, LocalDate today) {
    this.messages = messages;
    this.today = today;
    this.cursor = today;
    this.month.set(YearMonth.from(today));
    getStyleClass().add("mini-month");
    title.getStyleClass().add("month-title");
    title.setMaxWidth(Double.MAX_VALUE);
    title.setMinWidth(0);
    HBox.setHgrow(title, Priority.ALWAYS);
    previous = step("month.previous", Icon.BACK, -1);
    HBox header = new HBox(title, previous, step("month.next", Icon.FORWARD, 1));
    header.getStyleClass().add("month-header");
    getChildren().addAll(header, days);
    show();
  }

  private Button step(String key, Icon icon, int months) {
    Button button = new Button(messages.text(key), icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    button.setAccessibleText(messages.text(key));
    button.getStyleClass().add("icon-button");
    // Else it is that of the text, which is not shown and has not the same height each time.
    button.setMinHeight(Region.USE_PREF_SIZE);
    button.setOnAction(_ -> move(cursor.plusMonths(months)));
    return button;
  }

  /** The month shown, which the user changes. */
  public ReadOnlyObjectProperty<YearMonth> monthProperty() {
    return month.getReadOnlyProperty();
  }

  public void setOnDay(Consumer<LocalDate> action) {
    onDay = action;
  }

  /** Sets what is told the day that the keyboard goes to, before it is asked for. */
  public void setOnStep(Consumer<LocalDate> action) {
    onStep = action;
  }

  /** The day that the keyboard is on. */
  public LocalDate cursor() {
    return cursor;
  }

  /** Changes the day that is marked as today, and the first day of the weeks. */
  public void setToday(LocalDate day, DayOfWeek firstOfWeek) {
    boolean follows = cursor.equals(today);
    today = day;
    weekStart = firstOfWeek;
    if (follows) {
      cursor = day;
      month.set(YearMonth.from(day));
    }
    show();
  }

  /** Gives these days of the week a shade. */
  public void setShaded(Set<DayOfWeek> value) {
    if (!shaded.equals(value)) {
      shaded = Set.copyOf(value);
      show();
    }
  }

  /** Goes to a day, which gets no other mark. */
  public void goTo(LocalDate day) {
    move(day);
  }

  /** Marks the day that the content shows; null for none. */
  public void setCurrent(LocalDate day) {
    current = day;
    show();
  }

  /** Puts a dot under these days. Those of another month do no harm. */
  public void setMarked(Set<LocalDate> value) {
    setMarked(value, false, false);
  }

  /**
   * The same, for some of the entries only.
   *
   * @param isFiltered whether only the entries of a filter count
   * @param withClosed whether an entry counts on the day it was closed too
   */
  public void setMarked(Set<LocalDate> value, boolean isFiltered, boolean withClosed) {
    marked = Set.copyOf(value);
    filtered = isFiltered;
    closed = withClosed;
    show();
  }

  /** Marks the days that have a note. Those of another month do no harm. */
  public void setNoted(Set<LocalDate> value) {
    noted = Set.copyOf(value);
    show();
  }

  /** The days that are marked as having a note. */
  public Set<LocalDate> noted() {
    return noted;
  }

  /** Returns the first and the last day in sight, some of them in the months around. */
  public List<LocalDate> range() {
    LocalDate first = first();
    return List.of(first, first.plusDays(WEEKS * 7 - 1));
  }

  private LocalDate first() {
    return month.get().atDay(1).with(TemporalAdjusters.previousOrSame(weekStart));
  }

  private void move(LocalDate day) {
    cursor = day;
    month.set(YearMonth.from(day));
    show();
    days.notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
  }

  private void show() {
    DateWords words = new DateWords(messages, today);
    title.setText(words.month(month.get()));
    for (int i = 0; i < 7; i++) {
      days.names.get(i).setText(messages.text("day.initial." + weekStart.plus(i).getValue()));
    }
    LocalDate day = first();
    for (Day cell : days.cells) {
      cell.show(day, name(words.full(day), day));
      day = day.plusDays(1);
    }
    days.setAccessibleText(name(words.title(cursor), cursor));
  }

  private String name(String day, LocalDate date) {
    String name = withEntries(day, date);
    return noted.contains(date) ? messages.text("month.day-with-note", name) : name;
  }

  private String withEntries(String day, LocalDate date) {
    if (!marked.contains(date)) {
      return day;
    }
    return filtered
        ? messages.text(
            closed ? "month.day-with-entries.filtered-closed" : "month.day-with-entries.filtered",
            day)
        : messages.text(closed ? "month.day-with-entries.closed" : "month.day-with-entries", day);
  }

  /** The first of what the Tab key reaches. */
  Node firstStop() {
    return previous;
  }

  /** One day. */
  private final class Day extends StackPane {
    private final Region shade = new Region();
    private final Label number = new Label();
    private final Circle dot = new Circle(1.75);

    /** Neither the shape nor the place of the dot: a day may have both. */
    private final Polygon corner = new Polygon(0, 0, CORNER, 0, CORNER, CORNER);

    private LocalDate day;

    Day() {
      getStyleClass().add("month-day");
      setAccessibleRole(AccessibleRole.BUTTON);
      number.getStyleClass().add("day-number");
      dot.getStyleClass().add("day-dot");
      dot.setManaged(false);
      corner.getStyleClass().add("day-corner");
      corner.setManaged(false);
      shade.getStyleClass().add("weekend-shade");
      shade.setManaged(false);
      shade.setMouseTransparent(true);
      getChildren().addAll(shade, number, dot, corner);
      setOnMouseClicked(_ -> choose());
    }

    private void choose() {
      days.requestFocus();
      // This cell has another day as soon as another month is shown.
      LocalDate chosen = day;
      move(chosen);
      onDay.accept(chosen);
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (action == AccessibleAction.FIRE) {
        choose();
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }

    void show(LocalDate value, String name) {
      day = value;
      setAccessibleText(name);
      number.setText(Integer.toString(value.getDayOfMonth()));
      shade.setVisible(shaded.contains(value.getDayOfWeek()));
      dot.setVisible(marked.contains(value));
      corner.setVisible(noted.contains(value));
      pseudoClassStateChanged(TODAY, value.equals(today));
      pseudoClassStateChanged(CURRENT, value.equals(current));
      pseudoClassStateChanged(CURSOR, value.equals(cursor));
      pseudoClassStateChanged(OUTSIDE, !YearMonth.from(value).equals(month.get()));
    }

    @Override
    protected void layoutChildren() {
      super.layoutChildren();
      // From one week to the next without a gap.
      shade.resizeRelocate(0, 0, getWidth(), getHeight());
      dot.relocate(Math.round(getWidth() / 2) - dot.getRadius(), getHeight() - 5);
      corner.relocate(getWidth() - CORNER - 3, 3);
    }
  }

  /** The names of the days of the week, then six weeks, always, so that nothing below moves. */
  private final class Days extends Region {
    private final List<Label> names = new ArrayList<>();
    private final List<Day> cells = new ArrayList<>();

    Days() {
      getStyleClass().add("month-days");
      setFocusTraversable(true);
      setAccessibleRole(AccessibleRole.DATE_PICKER);
      for (int i = 0; i < 7; i++) {
        Label name = new Label();
        name.getStyleClass().add("day-name");
        names.add(name);
      }
      for (int i = 0; i < WEEKS * 7; i++) {
        cells.add(new Day());
      }
      getChildren().addAll(names);
      getChildren().addAll(cells);
      setOnKeyPressed(this::keyPressed);
    }

    private void keyPressed(KeyEvent event) {
      if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
        return;
      }
      switch (event.getCode()) {
        case LEFT -> step(cursor.minusDays(1));
        case RIGHT -> step(cursor.plusDays(1));
        case UP -> step(cursor.minusDays(7));
        case DOWN -> step(cursor.plusDays(7));
        case PAGE_UP -> step(cursor.minusMonths(1));
        case PAGE_DOWN -> step(cursor.plusMonths(1));
        case HOME -> step(today);
        case ENTER, SPACE -> onDay.accept(cursor);
        default -> {
          return;
        }
      }
      event.consume();
    }

    private void step(LocalDate day) {
      move(day);
      onStep.accept(day);
    }

    @Override
    protected void layoutChildren() {
      double row = rowHeight();
      for (int i = 0; i < 7; i++) {
        place(names.get(i), i, 0, row);
      }
      for (int i = 0; i < cells.size(); i++) {
        place(cells.get(i), i % 7, 1 + i / 7, row);
      }
    }

    private void place(Node node, int column, int line, double row) {
      double width = getWidth() / 7;
      double x = Math.round(column * width);
      node.resizeRelocate(x, line * row, Math.round((column + 1) * width) - x, row);
    }

    private double rowHeight() {
      return Math.ceil(names.getFirst().getFont().getSize() * 2.1);
    }

    @Override
    protected double computePrefHeight(double width) {
      return rowHeight() * (1 + WEEKS);
    }

    @Override
    protected double computeMinHeight(double width) {
      return computePrefHeight(width);
    }
  }
}
