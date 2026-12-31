package orgami.app.journal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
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
import orgami.app.command.Command;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.theme.Icon;

/**
 * The seven days of a week, with the day that is shown and today marked, between the buttons that
 * go to the weeks around it and to today. The days are one stop for the Tab key: Left and Right
 * choose a day, Page Up and Page Down go by a week, Home goes to today.
 */
final class WeekRow extends HBox {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");

  private final Messages messages;
  private final Consumer<LocalDate> choose;
  private final Days days;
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
    Button toToday = new Button(messages.text("header.today"));
    toToday.getStyleClass().add("quiet-button");
    toToday.setMinWidth(USE_PREF_SIZE);
    bind(toToday, goToday);
    getChildren().addAll(button(previous, Icon.BACK), days, button(next, Icon.FORWARD), toToday);
  }

  private static Button button(Command command, Icon icon) {
    Button button = new Button("", icon.node());
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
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

  /** One day. */
  private final class Day extends StackPane {
    private final Label name = new Label();
    private LocalDate date;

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
      // Without the full stop of some abbreviations: the days stand in a row.
      String word =
          messages.text("calendar.day." + value.getDayOfWeek().getValue()).replace(".", "");
      name.setText(
          messages.text(
              "journal.week.day",
              Character.toUpperCase(word.charAt(0)) + word.substring(1),
              Integer.toString(value.getDayOfMonth())));
      setAccessibleText(words.title(value));
      pseudoClassStateChanged(SELECTED, value.equals(day));
      pseudoClassStateChanged(TODAY, value.equals(today));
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
