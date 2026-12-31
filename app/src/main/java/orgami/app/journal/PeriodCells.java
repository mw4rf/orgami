package orgami.app.journal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.engine.journal.JournalPeriod;
import orgami.engine.preferences.NotePeriod;

/** Weeks, months or years as cells: the one that is shown, with those around it. Immutable. */
final class PeriodCells implements RowLevel {
  /** How many there are of each side of the one that is shown. */
  private static final int AROUND = 3;

  private static final int CELLS = 2 * AROUND + 1;

  private final Messages messages;
  private final NotePeriod kind;
  private final DayOfWeek weekStart;

  PeriodCells(Messages messages, NotePeriod kind, DayOfWeek weekStart) {
    this.messages = messages;
    this.kind = kind;
    this.weekStart = weekStart;
  }

  /** Whether these are the cells of a level. */
  boolean isOf(NotePeriod wanted, DayOfWeek first) {
    return kind == wanted && weekStart == first;
  }

  private JournalPeriod of(LocalDate day) {
    return JournalPeriod.of(kind, day, weekStart);
  }

  /** A cell asks for the day that is as far from the one that is shown as its period is. */
  @Override
  public List<Cell> cells(LocalDate shown, LocalDate today) {
    PeriodWords words = new PeriodWords(messages, today);
    return IntStream.rangeClosed(-AROUND, AROUND)
        .mapToObj(cell -> step(shown, cell))
        .map(day -> {
          JournalPeriod period = of(day);
          return new Cell(
              day,
              IntStream.range(0, forms()).mapToObj(form -> name(period, form)).toList(),
              words.full(period),
              period.contains(shown),
              period.contains(today));
        })
        .toList();
  }

  private String name(JournalPeriod period, int form) {
    return switch (kind) {
      case WEEK -> week(PeriodWords.number(period), form);
      case MONTH -> month(YearMonth.from(period.first()), form);
      case YEAR -> year(PeriodWords.year(period), form);
    };
  }

  private String week(String number, int form) {
    return form == 0 ? messages.text("journal.week.number", number) : number;
  }

  private String month(YearMonth month, int form) {
    DateWords words = new DateWords(messages, LocalDate.EPOCH);
    return form == 0 ? words.month(month) : words.shorterMonths(month).get(form - 1);
  }

  private String year(String year, int form) {
    return form == 0
        ? year
        : messages.text("journal.year.short", year.substring(Math.max(0, year.length() - 2)));
  }

  @Override
  public int forms() {
    return kind == NotePeriod.MONTH ? 3 : 2;
  }

  @Override
  public double widest(int form, ToDoubleFunction<String> width) {
    Stream<String> all =
        switch (kind) {
          case WEEK ->
              IntStream.rangeClosed(1, 53).mapToObj(week -> week(Integer.toString(week), form));
          case MONTH ->
              // Its figures are as wide as any.
              IntStream.rangeClosed(1, 12)
                  .mapToObj(month -> month(YearMonth.of(2000, month), form));
          case YEAR ->
              IntStream.rangeClosed(1, 9)
                  .mapToObj(figure -> year(Integer.toString(figure).repeat(4), form));
        };
    return all.mapToDouble(width).max().orElseThrow();
  }

  @Override
  public LocalDate step(LocalDate from, int cells) {
    return JournalLevel.of(kind).step(from, cells);
  }

  @Override
  public LocalDate page(LocalDate from, int rows) {
    return step(from, rows * CELLS);
  }

  /** The marks are those of days. */
  @Override
  public boolean isMarked() {
    return false;
  }

  /** The one that is shown is in the middle. */
  @Override
  public boolean isTrimmed() {
    return true;
  }

  @Override
  public boolean isExplained() {
    return kind == NotePeriod.WEEK;
  }

  @Override
  public String help() {
    return messages.text("journal.periods.help");
  }
}
