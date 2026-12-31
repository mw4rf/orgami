package orgami.app.journal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.IntStream;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import orgami.app.command.Command;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.theme.Icon;

/**
 * The seven days of a week, with the day that is shown and today marked, between the buttons that
 * go to the weeks around it and to today. The days are one stop for the Tab key: Left and Right
 * choose a day, Page Up and Page Down go by a week, Home goes to today.
 *
 * <p>No name is cut: where the seven days have no room, the word of the button that goes to today
 * is a shorter one, then all seven names are.
 */
final class WeekRow extends HBox {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");

  /** How a day is named, the longest first. */
  private enum Form {
    /** The short name and the number. */
    NAME,
    /** The initial and the number. */
    INITIAL,
    NUMBER
  }

  /**
   * What the row says.
   *
   * @param today the word of the button that goes to today
   */
  private record Shown(Form form, String today) {}

  private final Messages messages;
  private final Consumer<LocalDate> choose;
  private final Days days;
  private final Button toToday;

  /** The words of that button, the longest first. */
  private final List<String> todayWords;

  /** The room that the widest day takes in each form, in {@link #measured}. */
  private final Map<Form, Double> widest = new EnumMap<>(Form.class);

  private Font measured;
  private LocalDate today = LocalDate.EPOCH;
  private LocalDate day = LocalDate.EPOCH;

  /**
   * @param choose is asked for a day; {@link #show} then says which one it is
   */
  WeekRow(
      Messages messages,
      Command previous,
      Command next,
      Command goToday,
      Consumer<LocalDate> choose) {
    this.messages = messages;
    this.choose = choose;
    this.days = new Days();
    getStyleClass().add("week-row");
    HBox.setHgrow(days, Priority.ALWAYS);
    todayWords = List.of(messages.text("header.today"), messages.text("header.today.short"));
    toToday = new Button(todayWords.getFirst());
    toToday.getStyleClass().add("quiet-button");
    toToday.setMinWidth(USE_PREF_SIZE);
    bind(toToday, goToday);
    getChildren().addAll(button(previous, Icon.BACK), days, button(next, Icon.FORWARD), toToday);
  }

  private static Button button(Command command, Icon icon) {
    Button button = new Button("", icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    // Else it is that of the text, which is not shown and has not the same height each time.
    button.setMinHeight(USE_PREF_SIZE);
    button.getStyleClass().add("icon-button");
    button.setMinWidth(USE_PREF_SIZE);
    bind(button, command);
    return button;
  }

  /** Makes a button that runs a command, and says what it is called. */
  private static void bind(Button button, Command command) {
    ObservableValue<Boolean> disabled = command.disabled();
    button.disableProperty().bind(disabled);
    button.setAccessibleText(command.title());
    button.setTooltip(new Tooltip(command.description()));
    button.setOnAction(_ -> command.run());
  }

  void show(LocalDate shown, LocalDate now, DayOfWeek first) {
    day = shown;
    today = now;
    DateWords words = new DateWords(messages, today);
    LocalDate at = day.with(TemporalAdjusters.previousOrSame(first));
    for (Day cell : days.cells) {
      cell.show(at, words);
      at = at.plusDays(1);
    }
    days.setAccessibleText(words.title(day));
  }

  Node days() {
    return days;
  }

  /** Returns what a day is called in a form. */
  private String name(Form form, DayOfWeek day, int number) {
    String word =
        switch (form) {
          // Without the full stop of some abbreviations: the days stand in a row.
          case NAME -> messages.text("calendar.day." + day.getValue()).replace(".", "");
          case INITIAL -> messages.text("day.initial." + day.getValue());
          case NUMBER -> "";
        };
    return word.isEmpty()
        ? Integer.toString(number)
        : messages.text(
            "journal.week.day",
            Character.toUpperCase(word.charAt(0)) + word.substring(1),
            Integer.toString(number));
  }

  // --- Layout ----------------------------------------------------------------

  /** The names are the same whatever the week and the day that is shown: those of the width. */
  @Override
  protected void layoutChildren() {
    measure(days.cells.getFirst().name.getFont());
    double others = snappedLeftInset() + snappedRightInset() + 3 * getSpacing();
    for (Node child : getChildren()) {
      if (child != days && child != toToday) {
        others += Math.ceil(child.prefWidth(-1));
      }
    }
    double room = getWidth() - others - days.snappedLeftInset() - days.snappedRightInset();
    Shown shown = longest(room);
    if (!toToday.getText().equals(shown.today())) {
      toToday.setText(shown.today());
    }
    for (Day cell : days.cells) {
      cell.use(shown.form());
    }
    super.layoutChildren();
  }

  /** Returns the longest names that have room, with the longest word beside them. */
  private Shown longest(double room) {
    double insets = days.cells.getFirst().insets();
    for (Form form : Form.values()) {
      for (String word : todayWords) {
        if (insets + widest.get(form) <= Math.floor((room - widthOfToday(word)) / 7)) {
          return new Shown(form, word);
        }
      }
    }
    return new Shown(Form.NUMBER, todayWords.getLast());
  }

  private double widthOfToday(String word) {
    Font font = toToday.getFont();
    double now = Math.ceil(toToday.prefWidth(-1));
    return word.equals(toToday.getText())
        ? now
        : Math.ceil(now - width(toToday.getText(), font) + width(word, font));
  }

  /** Finds the widest day of any week; the day that is shown and today are bold. */
  private void measure(Font font) {
    Font bold = Font.font(font.getFamily(), FontWeight.BOLD, font.getSize());
    if (bold.equals(measured)) {
      return;
    }
    measured = bold;
    int number =
        IntStream.rangeClosed(1, 31)
            .boxed()
            .max(Comparator.comparingDouble(one -> width(Integer.toString(one), bold)))
            .orElseThrow();
    for (Form form : Form.values()) {
      widest.put(
          form,
          Arrays.stream(DayOfWeek.values())
              .mapToDouble(one -> Math.ceil(width(name(form, one, number), bold)) + 1)
              .max()
              .orElseThrow());
    }
  }

  private static double width(String text, Font font) {
    Text words = new Text(text);
    words.setFont(font);
    return words.getLayoutBounds().getWidth();
  }

  /** One day. */
  private final class Day extends StackPane {
    private final Label name = new Label();
    private LocalDate date = LocalDate.EPOCH;
    private Form form = Form.NAME;

    Day() {
      getStyleClass().add("week-day");
      setAccessibleRole(AccessibleRole.BUTTON);
      name.getStyleClass().add("week-day-name");
      name.setMinWidth(0);
      getChildren().add(name);
      setOnMouseClicked(_ -> choose());
    }

    void show(LocalDate value, DateWords words) {
      date = value;
      use(form);
      setAccessibleText(words.title(value));
      pseudoClassStateChanged(SELECTED, value.equals(day));
      pseudoClassStateChanged(TODAY, value.equals(today));
    }

    void use(Form value) {
      form = value;
      String text = name(form, date.getDayOfWeek(), date.getDayOfMonth());
      if (!name.getText().equals(text)) {
        name.setText(text);
      }
    }

    double insets() {
      return snappedLeftInset() + snappedRightInset();
    }

    private void choose() {
      days.requestFocus();
      choose.accept(date);
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (action == AccessibleAction.FIRE) {
        choose();
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }
  }

  /** The days, each as wide as the others. */
  private final class Days extends Region {
    private final List<Day> cells = new ArrayList<>();

    Days() {
      getStyleClass().add("week-days");
      setFocusTraversable(true);
      setAccessibleRole(AccessibleRole.DATE_PICKER);
      setAccessibleHelp(messages.text("journal.week.help"));
      for (int i = 0; i < 7; i++) {
        cells.add(new Day());
      }
      getChildren().addAll(cells);
      setOnKeyPressed(this::pressed);
    }

    private void pressed(KeyEvent event) {
      if (event.isShortcutDown()
          || event.isAltDown()
          || event.isControlDown()
          || event.isShiftDown()) {
        return;
      }
      LocalDate wanted =
          switch (event.getCode()) {
            case LEFT -> day.minusDays(1);
            case RIGHT -> day.plusDays(1);
            case PAGE_UP -> day.minusWeeks(1);
            case PAGE_DOWN -> day.plusWeeks(1);
            case HOME -> today;
            default -> null;
          };
      if (wanted != null) {
        event.consume();
        choose.accept(wanted);
        notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
      }
    }

    @Override
    protected void layoutChildren() {
      double left = snappedLeftInset();
      double width = getWidth() - left - snappedRightInset();
      double top = snappedTopInset();
      double height = getHeight() - top - snappedBottomInset();
      for (int i = 0; i < cells.size(); i++) {
        double x = Math.round(left + i * width / 7);
        cells.get(i).resizeRelocate(x, top, Math.round(left + (i + 1) * width / 7) - x, height);
      }
    }

    @Override
    protected double computeMinWidth(double height) {
      return 0;
    }

    @Override
    protected double computePrefHeight(double width) {
      return snappedTopInset() + cells.getFirst().prefHeight(-1) + snappedBottomInset();
    }

    @Override
    protected double computeMinHeight(double width) {
      return computePrefHeight(width);
    }
  }
}
