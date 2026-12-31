package orgami.engine.journal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import orgami.engine.clock.ClockedTime;
import orgami.engine.clock.ClockedTime.Stretch;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.journal.DayJournal.Request;
import orgami.engine.journal.DayJournalBuilder.Answer;
import orgami.engine.journal.DayJournalBuilder.Head;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.ViewResult;

/**
 * The names and the summaries of consecutive days: those of the {@link DayJournal} of each, made by
 * the same code, but the agenda, the clocks and the queries are gone through once for all the days.
 * Today, which has more reasons than the other days, is a whole {@link DayJournal}.
 */
final class PeriodHeads {
  private final Request request;
  private final LocalDate first;
  private final LocalDate last;
  private final BooleanSupplier dropped;

  /**
   * @param request for any day. An inactive timestamp gives a day neither a name nor a task, so
   *     that they are not looked for
   * @param last included, after the first one
   * @param dropped asked between two days and between two files
   */
  PeriodHeads(Request request, LocalDate first, LocalDate last, BooleanSupplier dropped) {
    this.request = DayJournalBuilder.withoutInactive(request, request.earlier());
    this.first = first;
    this.last = last;
    this.dropped = dropped;
  }

  /** Returns the head of every day, in order; nothing if it was dropped. */
  Optional<Map<LocalDate, Head>> find() {
    Map<LocalDate, Head> heads = new TreeMap<>();
    if (dropped.getAsBoolean()) {
      return Optional.empty();
    }
    LocalDate today = request.today();
    if (!today.isBefore(first) && !today.isAfter(last)) {
      DayJournal journal = DayJournal.of(on(today));
      heads.put(today, new Head(journal.dates(), journal.summary()));
    }
    if (dropped.getAsBoolean()) {
      return Optional.empty();
    }
    List<AgendaItem> items = DayJournalBuilder.items(request, first, last);
    if (dropped.getAsBoolean()) {
      return Optional.empty();
    }
    Answer answer = new DayJournalBuilder(on(first.equals(today) ? last : first), items).ask();
    Optional<Map<LocalDate, Long>> minutes = minutes();
    if (minutes.isEmpty()) {
      return Optional.empty();
    }
    Map<Optional<LocalDate>, List<AgendaItem>> itemsOf = new HashMap<>();
    items.forEach(item -> itemsOf.computeIfAbsent(item.day(), _ -> new ArrayList<>()).add(item));
    Map<Optional<LocalDate>, List<ViewResult.Row>> rowsOf = new HashMap<>();
    answer
        .agenda()
        .forEach(row ->
            rowsOf
                .computeIfAbsent(row.item().orElseThrow().day(), _ -> new ArrayList<>())
                .add(row));
    for (LocalDate day : first.datesUntil(last.plusDays(1)).toList()) {
      if (dropped.getAsBoolean()) {
        return Optional.empty();
      }
      if (!day.equals(today)) {
        heads.put(
            day,
            new DayJournalBuilder(on(day), ofDay(itemsOf, day))
                .head(answer, ofDay(rowsOf, day), minutes.get().getOrDefault(day, 0L)));
      }
    }
    return Optional.of(heads);
  }

  /** Returns what is on a day, then what is on no day, which the agenda gives for each day. */
  private static <T> List<T> ofDay(Map<Optional<LocalDate>, List<T>> all, LocalDate day) {
    List<T> found = new ArrayList<>(all.getOrDefault(Optional.of(day), List.of()));
    found.addAll(all.getOrDefault(Optional.<LocalDate>empty(), List.of()));
    return found;
  }

  private Request on(LocalDate day) {
    return new Request(
        request.files(),
        request.agenda(),
        request.preferences(),
        day,
        request.today(),
        request.now(),
        request.filter(),
        request.earlier());
  }

  /** Returns the minutes clocked on each day that has some. */
  private Optional<Map<LocalDate, Long>> minutes() {
    ClockedTime.Period period = ClockedTime.Period.ofDays(first, last);
    Map<LocalDate, Long> minutes = new HashMap<>();
    for (FileOutline file : request.files()) {
      if (dropped.getAsBoolean()) {
        return Optional.empty();
      }
      for (EntryInfo entry : file.entries()) {
        if (DayJournalBuilder.isShown(request, entry)) {
          ClockedTime.stretches(entry, period).forEach(stretch -> share(stretch, period, minutes));
        }
      }
    }
    return Optional.of(minutes);
  }

  /** Gives each day its part of a clock. */
  private static void share(
      Stretch stretch, ClockedTime.Period period, Map<LocalDate, Long> minutes) {
    LocalDateTime from =
        stretch.start().isBefore(period.start()) ? period.start() : stretch.start();
    long left = stretch.minutes();
    while (left > 0) {
      LocalDate day = from.toLocalDate();
      long ofDay = Math.min(left, 24 * 60 - from.getHour() * 60L - from.getMinute());
      minutes.merge(day, ofDay, Long::sum);
      left -= ofDay;
      from = day.plusDays(1).atStartOfDay();
    }
  }
}
