package orgami.app.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.ListItem.EventRow;
import orgami.app.platform.SystemEvent;
import orgami.app.theme.Tint;
import orgami.engine.preferences.AgendaPreferences.Days;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.ViewPreferences;

/**
 * Puts the events of a day at the top of the blocks of a list that are the agenda of that day.
 * There they are lines to be read: the entries under them stay the only rows.
 */
public final class EventRows {
  private EventRows() {}

  /** Whether a view has the agenda of one day. */
  public static boolean concerns(ViewPreferences view) {
    return view.blocks().stream().anyMatch(EventRows::concerns);
  }

  private static boolean concerns(ViewPreferences.Block block) {
    return block
        .agenda()
        .filter(span -> span == NamedSpan.DAY || span instanceof Days(int days) && days == 1)
        .isPresent();
  }

  /**
   * Returns the list with the events in it; the same one if there are none.
   *
   * @param list the lines of the view
   */
  public static AgendaList in(
      AgendaList list,
      ViewPreferences view,
      LocalDate day,
      List<SystemEvent> events,
      Messages messages,
      LocalDate today) {
    EventWords words = new EventWords(messages, today);
    List<ListItem> rows =
        events.stream()
            .filter(event -> event.isOn(day))
            // What takes the whole day first, as above the hours of the calendar.
            .sorted(
                Comparator.comparing((SystemEvent event) -> !event.allDay())
                    .thenComparing(SystemEvent::start)
                    .thenComparing(SystemEvent::end)
                    .thenComparing(SystemEvent::title))
            .<ListItem>map(event -> row(event, day, words, messages))
            .toList();
    List<Integer> blocks =
        IntStream.range(0, view.blocks().size())
            .filter(block -> concerns(view.blocks().get(block)))
            .boxed()
            .toList();
    if (rows.isEmpty() || blocks.isEmpty()) {
      return list;
    }
    List<ListItem> items = new ArrayList<>();
    if (list.items().stream().noneMatch(BlockTitle.class::isInstance)) {
      // The only block has no title.
      items.addAll(rows);
      items.addAll(list.items());
    } else {
      for (ListItem item : list.items()) {
        items.add(item);
        if (item instanceof BlockTitle title && blocks.contains(title.block())) {
          items.addAll(rows);
        }
      }
    }
    return new AgendaList(items);
  }

  private static EventRow row(
      SystemEvent event, LocalDate day, EventWords words, Messages messages) {
    boolean oneDay = event.firstDay().equals(event.lastDay());
    String time =
        event.allDay()
            ? messages.text("calendar.all-day")
            : oneDay
                ? words.time(event)
                : event.firstDay().equals(day)
                    ? words.start(event)
                    : messages.text("calendar.event.goes-on");
    return new EventRow(
        event,
        time,
        words.title(event),
        event.calendar(),
        Tint.of(event.color(), Tint.NEUTRAL),
        words.description(event));
  }
}
