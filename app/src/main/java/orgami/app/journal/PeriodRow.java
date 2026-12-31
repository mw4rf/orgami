package orgami.app.journal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Polygon;
import orgami.app.controls.DaySigns;
import orgami.app.controls.ShorterLabel;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.DayMarks;
import orgami.app.model.SignWords;
import orgami.engine.journal.DayJournal.DayName;
import orgami.engine.journal.DayJournal.Summary;
import orgami.engine.journal.JournalPeriod;
import orgami.engine.journal.PeriodJournal.DayCell;
import orgami.engine.journal.PeriodJournal.Part;

/**
 * A row of the {@link PeriodColumn}: a day of a week, a week of a month with its days in small, or
 * a month of a year. At its left is what it is, at its right its tasks and the time clocked, in two
 * columns that all rows have in common.
 */
final class PeriodRow extends Region {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");
  private static final double GAP = 10;

  /** Between the name and the sign of a note. */
  private static final double SIGN_GAP = 5;

  private final Messages messages;

  /** The day that is asked for with the row. */
  private final LocalDate target;

  private final LocalDate first;
  private final LocalDate last;

  /** The number of a day with its signs; null for a longer time. */
  private SmallDay number;

  private final ShorterLabel name = new ShorterLabel("period-row-name");

  /** The turned corner of a note of its own; null without one, and for a day. */
  private Polygon corner;

  private final Label done = figure();
  private final Label clocked = figure();

  /** The names of a day; empty and unseen if there are none. */
  private final Label names = new Label();

  /** The days of a week of a month, a place each; null where the day is of another month. */
  private final List<SmallDay> days = new ArrayList<>();

  /** What is said of the row, without the marks of its day. */
  private final String spoken;

  /** What the marks of a day are said after. */
  private final String title;

  private Runnable open = () -> {};
  private double doneWidth;
  private double clockedWidth;

  private PeriodRow(
      Messages messages,
      LocalDate target,
      LocalDate first,
      LocalDate last,
      List<String> names,
      String title,
      String dayNames,
      Summary summary,
      SignWords words,
      LocalDate today) {
    this.messages = messages;
    this.target = target;
    this.first = first;
    this.last = last;
    this.title = title;
    getStyleClass().add("period-row");
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    pseudoClassStateChanged(TODAY, !today.isBefore(first) && !today.isAfter(last));
    name.setForms(names);
    this.names.getStyleClass().add("period-row-names");
    this.names.setWrapText(true);
    this.names.setText(dayNames);
    this.names.setVisible(!dayNames.isEmpty());
    if (summary.tasks() > 0) {
      done.setText(
          messages.text(
              "journal.period.done",
              messages.whole(summary.done()),
              messages.whole(summary.tasks())));
    }
    if (summary.clockedMinutes() > 0) {
      clocked.setText(words.duration(summary.clockedMinutes()));
    }
    spoken =
        Stream.of(dayNames, DaySummary.of(summary, words, messages).said())
            .filter(text -> !text.isEmpty())
            .collect(Collectors.joining(", "));
    getChildren().addAll(name, this.names, done, clocked);
    say(title);
  }

  /** A day of a week. Its marks come later: see {@link #mark}. */
  static PeriodRow ofDay(DayCell day, Messages messages, SignWords words, LocalDate today) {
    DateWords dates = new DateWords(messages, today);
    LocalDate date = day.date();
    PeriodRow row =
        new PeriodRow(
            messages,
            date,
            date,
            date,
            List.of(dates.dayName(date), dates.shortDayName(date)),
            dates.title(date),
            day.names().stream().map(DayName::text).collect(Collectors.joining(" · ")),
            day.summary(),
            words,
            today);
    row.number = new SmallDay(date, today);
    row.getChildren().add(row.number);
    return row;
  }

  /**
   * A week of a month, or a month of a year.
   *
   * @param withDays whether its days are shown in small, those that count
   */
  static PeriodRow of(
      Part part,
      JournalPeriod whole,
      boolean withDays,
      Messages messages,
      SignWords words,
      LocalDate today) {
    PeriodWords periods = new PeriodWords(messages, today);
    JournalPeriod period = part.period();
    LocalDate first = period.first().isBefore(whole.first()) ? whole.first() : period.first();
    LocalDate last = period.last().isAfter(whole.last()) ? whole.last() : period.last();
    boolean now = !today.isBefore(first) && !today.isAfter(last);
    String title = periods.full(period);
    PeriodRow row =
        new PeriodRow(
            messages,
            now ? today : first,
            first,
            last,
            periods.names(period),
            part.hasNote() ? messages.text("month.day-with-note", title) : title,
            "",
            part.totals().summary(),
            words,
            today);
    if (part.hasNote()) {
      row.corner = new Polygon(0, 0, 5, 0, 5, 5);
      row.corner.getStyleClass().add("day-corner");
      row.corner.setManaged(false);
      row.getChildren().add(row.corner);
    }
    if (withDays) {
      period
          .first()
          .datesUntil(period.next().first())
          .forEach(day -> {
            SmallDay small =
                day.isBefore(first) || day.isAfter(last) ? null : new SmallDay(day, today);
            row.days.add(small);
            if (small != null) {
              row.getChildren().add(small);
            }
          });
    }
    return row;
  }

  private static Label figure() {
    Label label = new Label();
    label.getStyleClass().add("period-row-figure");
    label.setMinWidth(USE_PREF_SIZE);
    return label;
  }

  private void say(String what) {
    setAccessibleText(spoken.isEmpty() ? what : what + ", " + spoken);
  }

  /** The day that is asked for with the row. */
  LocalDate target() {
    return target;
  }

  boolean contains(LocalDate day) {
    return !day.isBefore(first) && !day.isAfter(last);
  }

  /** Shows the marks of its days. */
  void mark(DayMarks marks) {
    if (number != null) {
      number.signs.show(marks, first);
      say(marks.spoken(messages, title, first));
    }
    days.stream().filter(day -> day != null).forEach(day -> day.signs.show(marks, day.day));
  }

  /** Sets what a click on it does. */
  void setOnOpen(Runnable value) {
    open = value;
    setOnMouseClicked(event -> {
      if (event.getButton() == MouseButton.PRIMARY && event.isStillSincePress()) {
        value.run();
      }
    });
  }

  void setSelected(boolean value) {
    pseudoClassStateChanged(SELECTED, value);
  }

  @Override
  public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
    if (action == AccessibleAction.FIRE) {
      open.run();
    } else {
      super.executeAccessibleAction(action, parameters);
    }
  }

  /** The number of a day, with its signs. */
  private static final class SmallDay extends StackPane {
    private final LocalDate day;
    private final DaySigns signs = new DaySigns();

    SmallDay(LocalDate day, LocalDate today) {
      this.day = day;
      getStyleClass().add("period-day");
      pseudoClassStateChanged(TODAY, day.equals(today));
      Label number = new Label(Integer.toString(day.getDayOfMonth()));
      number.getStyleClass().add("period-day-number");
      number.setMinWidth(USE_PREF_SIZE);
      getChildren().add(number);
      getChildren().addAll(signs.nodes());
    }

    @Override
    protected void layoutChildren() {
      super.layoutChildren();
      signs.place(getWidth(), getHeight(), 0);
    }
  }

  // --- Layout --------------------------------------------------------------------------------

  double doneWidth() {
    return widthOf(done);
  }

  double clockedWidth() {
    return widthOf(clocked);
  }

  private static double widthOf(Label label) {
    return label.getText().isEmpty() ? 0 : Math.ceil(label.prefWidth(-1));
  }

  /** Sets how wide the two columns at the right are, the same for all rows. */
  void setColumns(double ofDone, double ofClocked) {
    if (doneWidth != ofDone || clockedWidth != ofClocked) {
      doneWidth = ofDone;
      clockedWidth = ofClocked;
      requestLayout();
    }
  }

  /** Places all in a width, or only measures. */
  private double place(double width, boolean really) {
    double left = snappedLeftInset();
    double right = width - snappedRightInset();
    double top = snappedTopInset();
    double sign = number == null ? 0 : Math.ceil(number.prefWidth(-1));
    double high = Math.ceil(name.prefHeight(-1));
    double line = number == null ? high : Math.max(high, Math.ceil(number.prefHeight(-1)));
    double from = left + (sign > 0 ? sign + GAP : 0);
    // A row without figures has the room for its name.
    double figures =
        doneWidth() + clockedWidth() == 0
            ? 0
            : (doneWidth > 0 ? doneWidth + GAP : 0) + (clockedWidth > 0 ? clockedWidth + GAP : 0);
    if (really) {
      if (number != null) {
        number.resizeRelocate(
            left,
            top + Math.round((line - number.prefHeight(-1)) / 2),
            sign,
            number.prefHeight(-1));
      }
      double room = right - figures - from - (corner == null ? 0 : SIGN_GAP + 5);
      double wide = Math.max(0, Math.min(room, Math.ceil(name.prefWidth(-1))));
      double y = top + Math.round((line - high) / 2);
      name.resizeRelocate(from, y, wide, high);
      if (corner != null) {
        double drawn = Math.min(wide, Math.ceil(name.prefWidth(-1)));
        corner.relocate(from + drawn + SIGN_GAP, y + 5);
      }
      double base = y + name.getBaselineOffset();
      put(clocked, right, base);
      put(done, right - (clockedWidth > 0 ? clockedWidth + GAP : 0), base);
    }
    double y = top + line;
    if (names.isVisible()) {
      double room = Math.max(0, right - from);
      double more = Math.ceil(names.prefHeight(room));
      if (really) {
        names.resizeRelocate(from, y, room, more);
      }
      y += more;
    }
    if (!days.isEmpty()) {
      double more = placeDays(left, right, y, really);
      y += more;
    }
    return y + snappedBottomInset();
  }

  private double placeDays(double left, double right, double y, boolean really) {
    double high = 0;
    for (int i = 0; i < days.size(); i++) {
      SmallDay day = days.get(i);
      if (day == null) {
        continue;
      }
      double x = Math.round(left + i * (right - left) / days.size());
      double end = Math.round(left + (i + 1) * (right - left) / days.size());
      double own = Math.ceil(day.prefHeight(-1));
      high = Math.max(high, own);
      if (really) {
        // Its marks are by its number, however wide the row is.
        double wide = Math.min(end - x, Math.ceil(day.prefWidth(-1)));
        day.resizeRelocate(x + Math.round((end - x - wide) / 2), y, wide, own);
      }
    }
    return high;
  }

  private static void put(Label figure, double right, double base) {
    double wide = widthOf(figure);
    figure.resizeRelocate(
        right - wide,
        Math.round(base - figure.getBaselineOffset()),
        wide,
        Math.ceil(figure.prefHeight(-1)));
  }

  @Override
  protected void layoutChildren() {
    place(getWidth(), true);
  }

  @Override
  protected double computeMinWidth(double height) {
    return 0;
  }

  @Override
  protected double computePrefWidth(double height) {
    return 200;
  }

  @Override
  protected double computePrefHeight(double width) {
    return place(width < 0 ? getWidth() : width, false);
  }

  @Override
  public Orientation getContentBias() {
    return Orientation.HORIZONTAL;
  }
}
