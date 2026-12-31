package orgami.app.journal;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.stream.IntStream;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;

/**
 * Months as cells, for days one under another: those that have one of these days, the ones around
 * the month that is in sight. A cell stands for the first day of its month in the order of the
 * page. Immutable.
 */
final class MonthCells implements RowLevel {
  /** How many cells there are at most. */
  private static final int CELLS = 7;

  /**
   * With the year, with a shorter name, without the year. In the last one a month of another year
   * than the one that is shown still says its year, in two figures.
   */
  private static final int FORMS = 3;

  private final Messages messages;
  private final List<LocalDate> days;

  /** In the order of time. */
  private final List<YearMonth> months;

  /**
   * @param days those of the page, in its order
   */
  MonthCells(Messages messages, List<LocalDate> days) {
    this.messages = messages;
    this.days = days;
    this.months = days.stream().map(YearMonth::from).distinct().sorted().toList();
  }

  /** Fewer if there are not so many months with a day. */
  @Override
  public List<Cell> cells(LocalDate shown, LocalDate today) {
    if (months.isEmpty()) {
      return List.of(cell(YearMonth.from(shown), shown, today));
    }
    int first = Math.clamp(indexOf(shown) - CELLS / 2, 0, Math.max(0, months.size() - CELLS));
    return months.stream()
        .skip(first)
        .limit(CELLS)
        .map(month -> cell(month, shown, today))
        .toList();
  }

  private Cell cell(YearMonth month, LocalDate shown, LocalDate today) {
    DateWords words = new DateWords(messages, today);
    return new Cell(
        firstOf(month),
        IntStream.range(0, FORMS)
            .mapToObj(form -> name(words, month, form, shown.getYear()))
            .toList(),
        words.month(month),
        month.equals(YearMonth.from(shown)),
        month.equals(YearMonth.from(today)));
  }

  /**
   * @param year that of the month that is shown
   */
  private static String name(DateWords words, YearMonth month, int form, int year) {
    return form == 0
        ? words.month(month)
        : form == FORMS - 1 && month.getYear() != year
            ? words.shortestMonthWithYear(month)
            : words.shorterMonths(month).get(form - 1);
  }

  private LocalDate firstOf(YearMonth month) {
    return days.stream()
        .filter(day -> YearMonth.from(day).equals(month))
        .findFirst()
        .orElseGet(() -> month.atDay(1));
  }

  /** The place of the month of a day, or of the next one that has a day, or of the last one. */
  private int indexOf(LocalDate day) {
    YearMonth month = YearMonth.from(day);
    return (int)
        Math.min(months.size() - 1, months.stream().filter(one -> one.isBefore(month)).count());
  }

  @Override
  public int forms() {
    return FORMS;
  }

  @Override
  public double widest(int form, ToDoubleFunction<String> width) {
    DateWords words = new DateWords(messages, LocalDate.EPOCH);
    return IntStream.rangeClosed(1, 12)
        .mapToDouble(month ->
            // Its figures are as wide as any.
            width.applyAsDouble(name(words, YearMonth.of(2000, month), form, 1999)))
        .max()
        .orElseThrow();
  }

  @Override
  public LocalDate step(LocalDate from, int cells) {
    return months.isEmpty()
        ? from
        : firstOf(months.get(Math.clamp(indexOf(from) + cells, 0, months.size() - 1)));
  }

  @Override
  public LocalDate page(LocalDate from, int rows) {
    return step(from, rows * CELLS);
  }

  @Override
  public boolean isMarked() {
    return false;
  }

  @Override
  public boolean isExplained() {
    return true;
  }

  @Override
  public String help() {
    return messages.text("journal.months.help");
  }
}
