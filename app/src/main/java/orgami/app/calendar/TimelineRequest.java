package orgami.app.calendar;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import orgami.app.i18n.Messages;
import orgami.app.model.AgendaList;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ViewRows;
import orgami.app.session.SessionState;
import orgami.app.work.Background;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.Preferences;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewResult;

/**
 * Asks for the days of a timeline. Each has the lines that a {@link MonthGridRequest} puts on it,
 * in the same order; the days without any are left out, but not today, unless the preferences want
 * them. So the reminders of today are left out too, except those of a late date whose repeat is due
 * today, shown as that repeat.
 *
 * @param files those that contribute to calendars, in the order of the workspace
 * @param closed whether the entries closed on a day are there too, as the log of Emacs shows them
 */
public record TimelineRequest(
    TimelinePeriod period,
    Filter filter,
    Preferences preferences,
    List<FileOutline> files,
    AgendaSource agenda,
    LocalDate today,
    boolean closed) {
  public TimelineRequest {
    files = List.copyOf(files);
  }

  /** Asks without the entries closed on the days. */
  public TimelineRequest(
      TimelinePeriod period,
      Filter filter,
      Preferences preferences,
      List<FileOutline> files,
      AgendaSource agenda,
      LocalDate today) {
    this(period, filter, preferences, files, agenda, today, false);
  }

  /** Asks for the same days with the entries closed on them, or without. */
  public TimelineRequest withClosed(boolean value) {
    return new TimelineRequest(period, filter, preferences, files, agenda, today, value);
  }

  /** Asks for days of what a session has open. */
  public static TimelineRequest of(TimelinePeriod period, Filter filter, SessionState state) {
    return new TimelineRequest(
        period,
        filter,
        state.preferences(),
        state.content().listedFiles(),
        state.content().agenda(),
        state.today());
  }

  /** Computes what the timeline shows. Not on the JavaFX Application Thread. */
  public TimelineModel evaluate(Messages messages, EntryColors colors) {
    Background.requireBackground();
    ViewResult result =
        CalendarItems.ask(
            period.first(), period.last(), filter, preferences, files, agenda, today, closed);
    // Without groups and titles, there is a line for each row of the result, in the same order.
    AgendaList list = ViewRows.whole(preferences, messages, today).of(result);
    List<AgendaItem> reasons = CalendarItems.reasons(result);
    CalendarItems texts =
        new CalendarItems(messages, colors, today, preferences.calendar().entries());
    Map<LocalDate, List<GridItem>> days = new TreeMap<>();
    if (preferences.calendar().list().emptyDays()) {
      period
          .first()
          .datesUntil(period.last().plusDays(1))
          .forEach(day -> days.put(day, new ArrayList<>()));
    }
    if (period.contains(today)) {
      days.putIfAbsent(today, new ArrayList<>());
    }
    for (int i = 0; i < reasons.size(); i++) {
      AgendaItem reason = reasons.get(i);
      if (CalendarItems.isOnItsDay(reason, closed)) {
        days.computeIfAbsent(reason.day().orElseThrow(), _ -> new ArrayList<>())
            .add(texts.line(i, (EntryRow) list.items().get(i), reason, true));
      }
    }
    Comparator<GridItem> order =
        Comparator.comparing(GridItem::reason, CalendarItems.order(preferences));
    days.values().forEach(items -> items.sort(order));
    return new TimelineModel(
        period,
        days.entrySet().stream().map(day -> new TimelineDay(day.getKey(), day.getValue())).toList(),
        list,
        today,
        preferences.calendar().gestures());
  }

  /** Describes the period only. */
  @Override
  public String toString() {
    return "TimelineRequest[period=" + period + "]";
  }
}
