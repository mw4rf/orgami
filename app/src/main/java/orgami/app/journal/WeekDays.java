package orgami.app.journal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToDoubleFunction;
import java.util.stream.IntStream;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;

/**
 * The seven days of a week as cells: the short name of a day with its number, or its initial with
 * the number, or the number.
 */
final class WeekDays implements RowLevel {
  private static final int FORMS = 3;

  private final Messages messages;
  private final DayOfWeek first;

  WeekDays(Messages messages, DayOfWeek first) {
    this.messages = messages;
    this.first = first;
  }

  @Override
  public List<Cell> cells(LocalDate shown, LocalDate today) {
    DateWords words = new DateWords(messages, today);
    LocalDate start = shown.with(TemporalAdjusters.previousOrSame(first));
    return start
        .datesUntil(start.plusWeeks(1))
        .map(day ->
            new Cell(
                day,
                IntStream.range(0, FORMS)
                    .mapToObj(form -> name(form, day.getDayOfWeek(), day.getDayOfMonth()))
                    .toList(),
                words.title(day),
                day.equals(shown),
                day.equals(today)))
        .toList();
  }

  @Override
  public int forms() {
    return FORMS;
  }

  @Override
  public double widest(int form, ToDoubleFunction<String> width) {
    int number =
        IntStream.rangeClosed(1, 31)
            .boxed()
            .max(Comparator.comparingDouble(one -> width.applyAsDouble(Integer.toString(one))))
            .orElseThrow();
    return Arrays.stream(DayOfWeek.values())
        .mapToDouble(day -> width.applyAsDouble(name(form, day, number)))
        .max()
        .orElseThrow();
  }

  /** Returns what a day is called in a form. */
  private String name(int form, DayOfWeek day, int number) {
    String word =
        switch (form) {
          // Without the full stop of some abbreviations: the days stand in a row.
          case 0 -> messages.text("calendar.day." + day.getValue()).replace(".", "");
          case 1 -> messages.text("day.initial." + day.getValue());
          default -> "";
        };
    return word.isEmpty()
        ? Integer.toString(number)
        : messages.text(
            "journal.week.day",
            Character.toUpperCase(word.charAt(0)) + word.substring(1),
            Integer.toString(number));
  }

  @Override
  public LocalDate step(LocalDate from, int cells) {
    return from.plusDays(cells);
  }

  @Override
  public LocalDate page(LocalDate from, int rows) {
    return from.plusWeeks(rows);
  }

  @Override
  public String help() {
    return messages.text("journal.week.help");
  }
}
