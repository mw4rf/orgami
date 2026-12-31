package orgami.app.journal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.HPos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.controls.ShorterLabel;
import orgami.app.i18n.Messages;
import orgami.app.model.DayMarks;
import orgami.app.model.PropertyTotal;
import orgami.app.model.SignWords;
import orgami.engine.journal.JournalPeriod;
import orgami.engine.journal.PeriodJournal;
import orgami.engine.preferences.NotePeriod;
import orgami.engine.preferences.Preferences;

/**
 * The column of a week, a month or a year (plan/UI.md §3, Week, Month, Year): its name and its
 * totals, a row for each day, week or month of it, and what the properties of its days come to.
 * What is shown is all from a {@link PeriodJournal}. It is in the place of the {@link DayColumn}.
 *
 * <p>The rows are one stop for the Tab key: Up, Down, Home and End choose one, Enter or Space opens
 * it, as a click does. Used on the JavaFX Application Thread.
 */
final class PeriodColumn extends VBox {
  private static final PseudoClass STACKED = PseudoClass.getPseudoClass("stacked");

  private final Messages messages;
  private final Consumer<LocalDate> open;
  private final ShorterLabel name = new ShorterLabel("period-name");
  private final ShorterLabel detail = new ShorterLabel("period-detail");
  private final Label summary = new Label();

  /** Which week the note is of, if it is another one than the week that is shown. */
  private final Label noteWeek = new Label();

  private final HBox top = new HBox();
  private final Rows rows;
  private final VBox totals = new VBox();
  private final ScrollPane scroll;
  private List<PeriodRow> shown = List.of();
  private DayMarks marks = DayMarks.NONE;

  /** The row that the keys are for. */
  private int current;

  private boolean stacked;

  /** Whether the row that has the keys is to be scrolled into sight once it has its place. */
  private boolean unseen;

  /**
   * @param open is asked for what a row is of, with a day of it
   */
  PeriodColumn(Messages messages, Consumer<LocalDate> open) {
    this.messages = messages;
    this.open = open;
    rows = new Rows();
    getStyleClass().addAll("day-column", "period-column");
    top.getStyleClass().add("period-head");
    summary.getStyleClass().add("day-column-summary");
    summary.setWrapText(true);
    noteWeek.getStyleClass().add("period-note-week");
    noteWeek.setWrapText(true);
    totals.getStyleClass().add("period-totals");
    VBox content = new VBox(rows, totals);
    content.getStyleClass().add("period-content");
    scroll = new ScrollPane(content);
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    scroll.setFocusTraversable(false);
    scroll.getStyleClass().add("day-column-scroll");
    // It takes the keyboard whenever it is pressed, and has no use for it.
    scroll
        .focusedProperty()
        .subscribe(focused -> {
          if (focused) {
            rows.requestFocus();
          }
        });
    VBox.setVgrow(scroll, Priority.ALWAYS);
    Region rule = new Region();
    rule.getStyleClass().add("day-column-rule");
    getChildren().addAll(top, noteWeek, rule, scroll);
    placeHead();
  }

  /** One above the other, or on one row where height is what is missing. */
  private void placeHead() {
    getChildren().remove(summary);
    if (stacked) {
      top.getChildren().setAll(name, detail, summary);
    } else {
      VBox names = new VBox(name, detail);
      names.setMinWidth(0);
      HBox.setHgrow(names, Priority.ALWAYS);
      top.getChildren().setAll(names);
      getChildren().add(1, summary);
    }
  }

  void setStacked(boolean value) {
    if (value != stacked) {
      stacked = value;
      pseudoClassStateChanged(STACKED, value);
      placeHead();
    }
  }

  // --- Content ---------------------------------------------------------------

  /**
   * Shows which period it is. What it has may come later.
   *
   * @param filters what the figures are limited to
   */
  void showPeriod(JournalPeriod period, LocalDate today, List<String> filters, boolean hasNote) {
    PeriodWords words = new PeriodWords(messages, today);
    name.setForms(words.names(period));
    List<String> details = words.details(period);
    List<String> forms =
        (details.isEmpty() ? List.of("") : details)
            .stream()
                .map(one ->
                    Stream.concat(Stream.of(one), filters.stream())
                        .filter(text -> !text.isEmpty())
                        .collect(Collectors.joining(" · ")))
                .toList();
    detail.setForms(forms);
    detail.setVisible(!forms.getFirst().isEmpty());
    detail.setManaged(detail.isVisible());
    rows.setAccessibleText(messages.text("journal.period.rows", words.full(period)));
    boolean other = hasNote && period.kind() == NotePeriod.WEEK && !period.isIsoWeek();
    noteWeek.setVisible(other);
    noteWeek.setManaged(other);
    if (other) {
      noteWeek.setText(messages.text("journal.period.note-week", PeriodWords.number(period)));
    }
  }

  /** Shows no rows and no figures until there are others. */
  void clear() {
    shown = List.of();
    marks = DayMarks.NONE;
    current = 0;
    DaySummary.NONE.showIn(summary);
    rows.getChildren().clear();
    totals.getChildren().clear();
    scroll.setVvalue(0);
  }

  /**
   * Shows what a period has.
   *
   * @param at the day whose row the keys are for at first; nothing to leave it where it is
   */
  void show(
      PeriodJournal value,
      List<PropertyTotal> properties,
      Preferences preferences,
      LocalDate today,
      Optional<LocalDate> at) {
    SignWords words = new SignWords(messages, preferences, today);
    DaySummary.of(value.totals().summary(), words, messages).showIn(summary);
    List<PeriodRow> all =
        value.parts().isEmpty()
            ? value.days().stream()
                .map(day -> PeriodRow.ofDay(day, messages, words, today))
                .toList()
            : value.parts().stream()
                .map(part ->
                    PeriodRow.of(
                        part,
                        value.period(),
                        part.period().kind() == NotePeriod.WEEK,
                        messages,
                        words,
                        today))
                .toList();
    for (PeriodRow row : all) {
      row.mark(marks);
      row.setOnOpen(() -> {
        goTo(shown.indexOf(row));
        open.accept(row.target());
      });
    }
    shown = all;
    rows.getChildren().setAll(all);
    current = Math.clamp(current, 0, Math.max(0, all.size() - 1));
    at.ifPresent(day -> {
      current = rowOf(day).orElse(0);
      unseen = true;
      requestLayout();
    });
    showCurrent();
    showProperties(properties);
    rows.notifyAccessibleAttributeChanged(AccessibleAttribute.ITEM_COUNT);
  }

  /** Marks the days that have entries or a note. */
  void setMarks(DayMarks value) {
    marks = value;
    shown.forEach(row -> row.mark(value));
  }

  private void showProperties(List<PropertyTotal> properties) {
    totals.getChildren().clear();
    totals.setVisible(!properties.isEmpty());
    totals.setManaged(!properties.isEmpty());
    if (properties.isEmpty()) {
      return;
    }
    GridPane table = new GridPane();
    table.getStyleClass().add("period-table");
    ColumnConstraints names = new ColumnConstraints();
    names.setHgrow(Priority.ALWAYS);
    ColumnConstraints figures = new ColumnConstraints();
    figures.setHalignment(HPos.RIGHT);
    figures.setMinWidth(USE_PREF_SIZE);
    table.getColumnConstraints().addAll(names, figures, figures);
    boolean sums = properties.stream().anyMatch(one -> one.total().isPresent());
    Label title = label(messages.text("journal.period.properties"), "day-column-title");
    title.setMinWidth(USE_PREF_SIZE);
    table.add(title, 0, 0);
    String total = messages.text("journal.period.total");
    String mean = messages.text("journal.period.mean");
    if (sums) {
      table.add(label(total, "period-table-head"), 1, 0);
      table.add(label(mean, "period-table-head"), 2, 0);
    }
    int row = 1;
    for (PropertyTotal one : properties) {
      Label label = label(one.name(), "period-table-name");
      label.setWrapText(true);
      table.add(label, 0, row);
      if (one.total().isPresent()) {
        table.add(figure(one.name(), total, one.total().get()), 1, row);
        table.add(figure(one.name(), mean, one.mean().orElse("")), 2, row);
      } else {
        table.add(label(one.days(), "period-table-days"), 1, row, 2, 1);
      }
      row++;
      if (!one.leftOut().isEmpty()) {
        Label out = label(one.leftOut(), "period-table-out");
        out.setWrapText(true);
        table.add(out, 0, row++, 3, 1);
      }
    }
    totals.getChildren().add(table);
  }

  private static Label label(String text, String style) {
    Label label = new Label(text);
    label.getStyleClass().add(style);
    return label;
  }

  private Label figure(String property, String column, String text) {
    Label label = label(text, "period-table-figure");
    label.setMinWidth(USE_PREF_SIZE);
    label.setAccessibleText(messages.text("journal.period.figure", property, column, text));
    return label;
  }

  // --- The rows ----------------------------------------------------------------

  /** The rows, as the keyboard has them. */
  Node rows() {
    return rows;
  }

  /** Gives the rows the keyboard as the Tab key does, so that the frame is there. */
  void focusRows() {
    top.requestFocusTraversal(TraversalDirection.NEXT);
    if (!rows.isFocused()) {
      rows.requestFocus();
    }
  }

  /** Has the keys for the row that a day is in, if it is there. */
  void goTo(LocalDate day) {
    rowOf(day).ifPresent(this::goTo);
  }

  private OptionalInt rowOf(LocalDate day) {
    return IntStream.range(0, shown.size()).filter(i -> shown.get(i).contains(day)).findFirst();
  }

  private void goTo(int wanted) {
    if (!shown.isEmpty()) {
      current = Math.clamp(wanted, 0, shown.size() - 1);
      showCurrent();
      reveal(shown.get(current));
    }
  }

  private void showCurrent() {
    for (int i = 0; i < shown.size(); i++) {
      shown.get(i).setSelected(i == current);
    }
    rows.notifyAccessibleAttributeChanged(AccessibleAttribute.FOCUS_ITEM);
  }

  @Override
  protected void layoutChildren() {
    super.layoutChildren();
    if (unseen && !shown.isEmpty()) {
      scroll.layout();
      if (scroll.getViewportBounds().getHeight() > 0) {
        unseen = false;
        reveal(shown.get(current));
      }
    }
  }

  /** Scrolls no more than it takes. */
  private void reveal(Node row) {
    Node content = scroll.getContent();
    Bounds place = content.sceneToLocal(row.localToScene(row.getLayoutBounds()));
    double view = scroll.getViewportBounds().getHeight();
    double rest = content.getLayoutBounds().getHeight() - view;
    if (rest <= 0) {
      return;
    }
    double from = scroll.getVvalue() * rest;
    double to = Math.min(place.getMinY(), Math.max(from, place.getMaxY() - view));
    scroll.setVvalue(Math.clamp(to / rest, 0.0, 1.0));
  }

  private final class Rows extends VBox {
    Rows() {
      getStyleClass().add("period-rows");
      setFocusTraversable(true);
      setAccessibleRole(AccessibleRole.LIST_VIEW);
      setAccessibleHelp(messages.text("journal.period.rows.help"));
      setOnKeyPressed(this::pressed);
      setOnMousePressed(_ -> requestFocus());
    }

    private void pressed(KeyEvent event) {
      if (event.isShortcutDown()
          || event.isAltDown()
          || event.isControlDown()
          || event.isShiftDown()
          || shown.isEmpty()) {
        return;
      }
      switch (event.getCode()) {
        case UP -> goTo(current - 1);
        case DOWN -> goTo(current + 1);
        case HOME -> goTo(0);
        case END -> goTo(shown.size() - 1);
        case ENTER, SPACE -> open.accept(shown.get(current).target());
        default -> {
          return;
        }
      }
      event.consume();
    }

    @Override
    protected void layoutChildren() {
      setColumns();
      super.layoutChildren();
    }

    @Override
    protected double computePrefHeight(double width) {
      setColumns();
      return super.computePrefHeight(width);
    }

    private void setColumns() {
      double done = widest(shown.stream().map(PeriodRow::doneWidth));
      double clocked = widest(shown.stream().map(PeriodRow::clockedWidth));
      shown.forEach(row -> row.setColumns(done, clocked));
    }

    private static double widest(Stream<Double> widths) {
      return widths.mapToDouble(one -> one).max().orElse(0);
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case ITEM_COUNT -> shown.size();
        case ITEM_AT_INDEX ->
            parameters[0] instanceof Integer index && index >= 0 && index < shown.size()
                ? shown.get(index)
                : null;
        case FOCUS_ITEM -> shown.isEmpty() ? null : shown.get(current);
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }
  }
}
