package orgami.engine.agenda;

import java.util.List;
import java.util.Optional;
import orgami.engine.agenda.DateSource.Diary;
import orgami.engine.agenda.UnevaluatedDate.Place;
import orgami.engine.index.EntryInfo;
import orgami.orgcore.diary.DateOrder;
import orgami.orgcore.diary.DiaryExpression;
import orgami.orgcore.diary.DiaryRule;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * A date of an entry that an expression of the diary gives, where the agenda finds it: for what
 * asks about the dates of an entry and not about a period.
 *
 * @param span the timestamp with its brackets, or the whole line for {@link Place#LINE}
 * @param expression nothing if it is not one of those that are read
 * @param text what follows it on its line; empty for a timestamp
 */
public record ComputedDate(
    Place place, Span span, Optional<DiaryExpression> expression, String text) {
  private static final String MARK = "%%(";

  /**
   * Returns the computed dates of an entry, without its children: the deadline, the scheduled date,
   * the timestamps, then the lines, each in text order.
   */
  public static List<ComputedDate> of(EntryInfo entry) {
    Span own = entry.entry().ownSpan();
    // Nearly no entry has one, and looking for the mark is fast.
    if (entry.file().document().source().text().indexOf(MARK, own.start(), own.end()) < 0) {
      return List.of();
    }
    return new DateFinder(entry)
        .sources().stream()
            .filter(Diary.class::isInstance)
            .map(Diary.class::cast)
            .map(
                date -> new ComputedDate(date.place(), date.span(), date.expression(), date.text()))
            .toList();
  }

  /** Returns the days, or nothing if only Emacs knows them. */
  public Optional<DiaryRule> rule(DateOrder order) {
    return expression.flatMap(read -> read.rule(order, text));
  }

  /**
   * Returns the time of day that is written with the date; that of the headline does not count.
   *
   * @param shown for a line, the text of a day; not used for a timestamp
   */
  public Optional<TimeOfDay> time(SourceText source, String shown) {
    return TimeText.find(
        "", place == Place.LINE ? DatedEntry.withoutTimestamps(shown) : after(source));
  }

  /** Returns what follows the expression in a timestamp. */
  private String after(SourceText source) {
    return DiaryExpression.parseAt(source.text(), span.start() + "<%%".length(), span.end() - 1)
        .map(found -> source.text(new Span(found.end(), span.end() - 1)))
        .orElse("");
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ComputedDate[place=" + place + ", span=" + span + "]";
  }
}
