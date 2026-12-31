package orgami.app.calendar;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ViewRows;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.CalendarMonth;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewResult;

/**
 * Asks for the weeks of a month. Each day has the lines that the agenda of the engine gives for it,
 * in its order: scheduled dates, deadlines, timestamps, and every range on each of its days. As in
 * the time grid, the reminders of today are left out except those of a repeat that is due today,
 * which are at its time or after the others, and so are the records of the log and the expressions
 * of the diary.
 *
 * @param files those that contribute to calendars, in the order of the workspace
 * @param closed whether the entries closed on a day are there too, as the log of Emacs shows them
 */
public record MonthGridRequest(
    YearMonth month,
    Filter filter,
    Preferences preferences,
    List<FileOutline> files,
    AgendaSource agenda,
    LocalDate today,
    boolean closed) {
  public MonthGridRequest {
    files = List.copyOf(files);
  }

  /** Asks without the entries closed on the days. */
  public MonthGridRequest(
      YearMonth month,
      Filter filter,
      Preferences preferences,
      List<FileOutline> files,
      AgendaSource agenda,
      LocalDate today) {
    this(month, filter, preferences, files, agenda, today, false);
  }

  /** Asks for the same days with the entries closed on them, or without. */
  public MonthGridRequest withClosed(boolean value) {
    return new MonthGridRequest(month, filter, preferences, files, agenda, today, value);
  }

  /** Asks for a month of what a session has open. */
  public static MonthGridRequest of(YearMonth month, Filter filter, SessionState state) {
    return new MonthGridRequest(
        month,
        filter,
        state.preferences(),
        state.content().listedFiles(),
        state.content().agenda(),
        state.today());
  }

  /** Computes what the grid shows. Not on the JavaFX Application Thread. */
  public MonthGridModel evaluate(Messages messages, EntryColors colors) {
    Background.requireBackground();
    MonthGridModel.Look look = MonthGridModel.Look.of(preferences);
    LocalDate first = first(look);
    int count = 7 * weeks(first, look);
    ViewResult result =
        CalendarItems.ask(
            first, first.plusDays(count - 1), filter, preferences, files, agenda, today, closed);
    // Without groups and titles, there is a line for each row of the result, in the same order.
    AgendaList list = ViewRows.whole(preferences, messages, today).of(result);
    List<AgendaItem> reasons = CalendarItems.reasons(result);
    CalendarItems texts =
        new CalendarItems(messages, colors, today, preferences.calendar().entries());
    List<List<GridItem>> items =
        Stream.<List<GridItem>>generate(ArrayList::new).limit(count).toList();
    for (int i = 0; i < reasons.size(); i++) {
      AgendaItem reason = reasons.get(i);
      if (CalendarItems.isOnItsDay(reason, closed)) {
        int day = (int) (reason.day().orElseThrow().toEpochDay() - first.toEpochDay());
        if (look.shows(first.plusDays(day), month)) {
          // By default the chip has the time without its end, for which a day has little room.
          boolean withEnd = look.month().showEndTime();
          items.get(day).add(texts.line(i, (EntryRow) list.items().get(i), reason, withEnd));
        }
      }
    }
    List<MonthDay> days = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      items.get(i).sort(Comparator.comparing(GridItem::reason, CalendarItems.order(preferences)));
      days.add(new MonthDay(first.plusDays(i), items.get(i)));
    }
    return new MonthGridModel(month, days, list, today, look);
  }

  /** Returns the first day of the first week. */
  private LocalDate first(MonthGridModel.Look look) {
    LocalDate day = month.atDay(1);
    while (look.month().weeks() == CalendarMonth.Weeks.NEEDED
        && look.hidden().contains(day.getDayOfWeek())) {
      // A week whose only days of the month have no column is not needed.
      day = day.plusDays(1);
    }
    return day.with(TemporalAdjusters.previousOrSame(preferences.agenda().weekStart()));
  }

  private int weeks(LocalDate first, MonthGridModel.Look look) {
    LocalDate last = month.atEndOfMonth();
    while (look.hidden().contains(last.getDayOfWeek())) {
      last = last.minusDays(1);
    }
    return switch (look.month().weeks()) {
      case SIX -> MonthGridModel.WEEKS;
      case NEEDED -> (int) (last.toEpochDay() - first.toEpochDay()) / 7 + 1;
    };
  }

  /** Describes the period only. */
  @Override
  public String toString() {
    return "MonthGridRequest[month=" + month + "]";
  }
}
