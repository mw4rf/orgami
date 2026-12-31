package orgami.app.journal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;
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
import orgami.app.controls.DaySigns;
import orgami.app.i18n.Messages;
import orgami.app.model.DayMarks;
import orgami.app.theme.Icon;
import orgami.engine.preferences.NotePeriod;

/**
 * The row over the page of the Journal: the choice of the level, if there is one, then the cells of
 * the level between the buttons that go to the ones around them, then the small month and today.
 * For a day the cells are the seven days of its week, with the day that is shown and today marked,
 * and the marks of the small month. The cells are one stop for the Tab key: Left and Right choose
 * one, Page Up and Page Down go by a row, Home goes to today.
 *
 * <p>No name is cut: where the cells have no room, the levels are in a menu, then the word of the
 * button that goes to today is a shorter one, then all their names are. Whether there is the menu
 * depends on the width alone, not on the level.
 */
final class WeekRow extends HBox {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");
  private static final PseudoClass TARGET = PseudoClass.getPseudoClass("target");

  /** What the ground of a cell leaves free at its sides, as in {@code .week-day}. */
  private static final double GAP = 2;

  /**
   * What the row says.
   *
   * @param form which of the names of the cells
   * @param today the word of the button that goes to today
   */
  private record Shown(int form, String today) {}

  private final Messages messages;
  private final Consumer<LocalDate> choose;
  private final LevelChoice<JournalLevel> levels;
  private final Cells cells;
  private final Button month;
  private final Button toToday;

  /** The words of that button, the longest first. */
  private final List<String> todayWords;

  /** The room that the widest cell takes in each form, in {@link #measured}. */
  private final List<Double> widest = new ArrayList<>();

  /**
   * What the days of a week and the shortest names of months take, with the words of the levels.
   */
  private double wanted;

  /** What the cells are; null before the first day is shown. */
  private RowLevel level;

  private WeekDays week;
  private DayOfWeek weekStart;
  private Font measured;
  private LocalDate today = LocalDate.EPOCH;
  private LocalDate day = LocalDate.EPOCH;
  private DayMarks marks = DayMarks.NONE;

  /**
   * @param smallMonth shows the month in little beside {@link #monthButton}
   * @param choose is asked for a day; {@link #show} then says which one it is
   * @param chooseLevel is asked for a level; {@link #showLevel} then says which one it is
   */
  WeekRow(
      Messages messages,
      Command previous,
      Command next,
      Command smallMonth,
      Command goToday,
      Consumer<LocalDate> choose,
      Consumer<JournalLevel> chooseLevel) {
    this.messages = messages;
    this.choose = choose;
    this.cells = new Cells();
    getStyleClass().add("week-row");
    HBox.setHgrow(cells, Priority.ALWAYS);
    levels =
        new LevelChoice<>(
            messages.text("journal.levels"), one -> messages.text(one.messageKey()), chooseLevel);
    showLevel(JournalLevel.DAY);
    month = button(smallMonth, Icon.SCHEDULED);
    todayWords = List.of(messages.text("header.today"), messages.text("header.today.short"));
    toToday = new Button(todayWords.getFirst());
    toToday.getStyleClass().add("quiet-button");
    toToday.setMinWidth(USE_PREF_SIZE);
    bind(toToday, goToday);
    getChildren()
        .addAll(
            levels, button(previous, Icon.BACK), cells, button(next, Icon.FORWARD), month, toToday);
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

  /** Marks the level that the page shows. */
  void showLevel(JournalLevel shown) {
    levels.show(List.of(JournalLevel.values()), shown);
  }

  /** Shows the week of a day. */
  void show(LocalDate shown, LocalDate now, DayOfWeek first) {
    if (week == null || first != weekStart) {
      weekStart = first;
      week = new WeekDays(messages, first);
    }
    show(week, shown, now);
  }

  /** Shows the cells of a level around a day. The names are measured again for another level. */
  void show(RowLevel wanted, LocalDate shown, LocalDate now) {
    if (wanted != level) {
      level = wanted;
      measured = null;
      cells.setAccessibleHelp(wanted.help());
    }
    day = shown;
    today = now;
    showCells();
  }

  /** Marks the days that have entries or a note, whichever are in the row. */
  void setMarks(DayMarks value) {
    marks = value;
    if (level != null) {
      showCells();
    }
  }

  private DayMarks marked() {
    return level.isMarked() ? marks : DayMarks.NONE;
  }

  private void showCells() {
    cells.show(level.cells(day, today));
  }

  /** The first and the last day in the row. */
  List<LocalDate> range() {
    return List.of(cells.all.getFirst().shown.day(), cells.all.getLast().shown.day());
  }

  /** The cells, which have the keyboard as one. */
  Node days() {
    return cells;
  }

  /** The day of the cell at a place of the scene. */
  Optional<LocalDate> dayAt(double sceneX, double sceneY) {
    return cells.all.stream()
        .filter(cell -> cell.contains(cell.sceneToLocal(sceneX, sceneY)))
        .map(cell -> cell.shown.day())
        .findFirst();
  }

  /** Marks the day that something would be dropped on; nothing for none. */
  void setTarget(Optional<LocalDate> wanted) {
    cells.all.forEach(
        cell -> cell.pseudoClassStateChanged(TARGET, Optional.of(cell.shown.day()).equals(wanted)));
  }

  /** What the small month is opened beside. */
  Node monthButton() {
    return month;
  }

  // --- Layout ----------------------------------------------------------------

  /** The names are the same whatever the period and the day that is shown: those of the width. */
  @Override
  protected void layoutChildren() {
    if (level != null) {
      fit();
    }
    super.layoutChildren();
  }

  private void fit() {
    measure(cells.all.getFirst().name.getFont());
    List<Node> there = getManagedChildren();
    double others = snappedLeftInset() + snappedRightInset() + (there.size() - 1) * getSpacing();
    for (Node child : there) {
      if (child != cells && child != toToday && child != levels) {
        others += Math.ceil(child.prefWidth(-1));
      }
    }
    double room = getWidth() - others - cells.snappedLeftInset() - cells.snappedRightInset();
    boolean words =
        cells.all.size() * (cells.all.getFirst().insets() + wanted)
            <= room - levels.widthOfWords() - widthOfToday(todayWords.getLast());
    levels.setCompact(!words);
    room -= Math.ceil(levels.prefWidth(-1));
    Shown shown = longest(room);
    cells.trim(
        level.isTrimmed()
            && cells.all.size() * (cells.all.getFirst().insets() + widest.get(shown.form()))
                > room - widthOfToday(shown.today()));
    if (!toToday.getText().equals(shown.today())) {
      toToday.setText(shown.today());
    }
    for (CellNode cell : cells.all) {
      cell.use(shown.form());
    }
  }

  /** Returns the longest names that have room, with the longest word beside them. */
  private Shown longest(double room) {
    double insets = cells.all.getFirst().insets();
    for (int form = 0; form < widest.size(); form++) {
      for (String word : todayWords) {
        double each = Math.floor((room - widthOfToday(word)) / cells.all.size());
        if (insets + widest.get(form) <= each) {
          return new Shown(form, word);
        }
      }
    }
    return new Shown(widest.size() - 1, todayWords.getLast());
  }

  private double widthOfToday(String word) {
    Font font = toToday.getFont();
    double now = Math.ceil(toToday.prefWidth(-1));
    return word.equals(toToday.getText())
        ? now
        : Math.ceil(now - width(toToday.getText(), font) + width(word, font));
  }

  /** Finds the widest name of any period; the day that is shown and today are bold. */
  private void measure(Font font) {
    Font bold = Font.font(font.getFamily(), FontWeight.BOLD, font.getSize());
    if (bold.equals(measured)) {
      return;
    }
    measured = bold;
    wanted =
        Stream.of(
                    new WeekDays(messages, DayOfWeek.MONDAY).widest(0, text -> width(text, bold)),
                    new PeriodCells(messages, NotePeriod.MONTH, DayOfWeek.MONDAY)
                        .widest(2, text -> width(text, bold)))
                .mapToDouble(Math::ceil)
                .max()
                .orElseThrow()
            + 1;
    widest.clear();
    for (int form = 0; form < level.forms(); form++) {
      widest.add(Math.ceil(level.widest(form, text -> width(text, bold))) + 1);
    }
  }

  private static double width(String text, Font font) {
    Text words = new Text(text);
    words.setFont(font);
    return words.getLayoutBounds().getWidth();
  }

  /** One cell. */
  private final class CellNode extends StackPane {
    private final Label name = new Label();
    private final DaySigns signs = new DaySigns();
    private RowLevel.Cell shown;
    private int form;

    /** Null if there is nothing to explain. */
    private Tooltip tooltip;

    CellNode() {
      getStyleClass().add("week-day");
      setAccessibleRole(AccessibleRole.BUTTON);
      name.getStyleClass().add("week-day-name");
      name.setMinWidth(0);
      getChildren().add(name);
      getChildren().addAll(signs.nodes());
      setOnMouseClicked(_ -> choose());
    }

    void show(RowLevel.Cell value) {
      shown = value;
      use(form);
      setAccessibleText(spoken());
      explain(level.isExplained() ? value.spoken() : "");
      signs.show(marked(), value.day());
      pseudoClassStateChanged(SELECTED, value.current());
      pseudoClassStateChanged(TODAY, value.now());
    }

    private void explain(String text) {
      if (!text.isEmpty() && tooltip == null) {
        tooltip = new Tooltip();
        Tooltip.install(this, tooltip);
      } else if (text.isEmpty() && tooltip != null) {
        Tooltip.uninstall(this, tooltip);
        tooltip = null;
      }
      if (tooltip != null) {
        tooltip.setText(text);
      }
    }

    String spoken() {
      return marked().spoken(messages, shown.spoken(), shown.day());
    }

    void use(int value) {
      form = Math.min(value, shown.names().size() - 1);
      String text = shown.names().get(form);
      if (!name.getText().equals(text)) {
        name.setText(text);
      }
    }

    double insets() {
      return snappedLeftInset() + snappedRightInset();
    }

    private void choose() {
      cells.requestFocus();
      choose.accept(shown.day());
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (action == AccessibleAction.FIRE) {
        choose();
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }

    @Override
    protected void layoutChildren() {
      super.layoutChildren();
      signs.place(getWidth(), getHeight(), GAP);
    }
  }

  /** The cells, each as wide as the others. */
  private final class Cells extends Region {
    private final List<CellNode> all = new ArrayList<>();

    Cells() {
      getStyleClass().add("week-days");
      setFocusTraversable(true);
      setAccessibleRole(AccessibleRole.DATE_PICKER);
      setOnKeyPressed(this::pressed);
    }

    /** Leaves the first and the last one out, or not. */
    void trim(boolean value) {
      all.getFirst().setVisible(!value);
      all.getLast().setVisible(!value);
    }

    void show(List<RowLevel.Cell> wanted) {
      if (all.size() != wanted.size()) {
        all.clear();
        wanted.forEach(_ -> all.add(new CellNode()));
        getChildren().setAll(all);
      }
      for (int i = 0; i < all.size(); i++) {
        CellNode cell = all.get(i);
        cell.show(wanted.get(i));
        if (wanted.get(i).current()) {
          setAccessibleText(cell.spoken());
        }
      }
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
            case LEFT -> level.step(day, -1);
            case RIGHT -> level.step(day, 1);
            case PAGE_UP -> level.page(day, -1);
            case PAGE_DOWN -> level.page(day, 1);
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
      List<CellNode> there = all.stream().filter(Node::isVisible).toList();
      for (int i = 0; i < there.size(); i++) {
        double x = Math.round(left + i * width / there.size());
        double end = Math.round(left + (i + 1) * width / there.size());
        there.get(i).resizeRelocate(x, top, end - x, height);
      }
    }

    @Override
    protected double computeMinWidth(double height) {
      return 0;
    }

    @Override
    protected double computePrefHeight(double width) {
      double cell = all.isEmpty() ? 0 : all.getFirst().prefHeight(-1);
      return snappedTopInset() + cell + snappedBottomInset();
    }

    @Override
    protected double computeMinHeight(double width) {
      return computePrefHeight(width);
    }
  }
}
