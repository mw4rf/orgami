package orgami.app.model;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.Notice;
import orgami.app.model.ListItem.ReminderTitle;
import orgami.app.model.ListItem.ReminderTitle.Fold;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.SystemReminder;
import orgami.app.theme.Tint;

/**
 * The reminders of the system that are not done, whatever their date, under the title of their
 * list, then, folded, those that were done lately (DEC-052). On any thread.
 */
public final class ReminderGroups {
  /** For how many days back what was done is shown. */
  private static final int LATELY = 7;

  /**
   * Those that are late come first by themselves; the order of the source decides between equals.
   */
  private static final Comparator<SystemReminder> BY_DATE =
      Comparator.comparing((SystemReminder reminder) -> reminder.due().orElse(LocalDate.MAX))
          .thenComparing(reminder -> reminder.time().orElse(LocalTime.MAX));

  private static final Comparator<SystemReminder> LAST_DONE_FIRST =
      Comparator.comparing(
          (SystemReminder reminder) -> reminder.doneOn().orElseThrow(), Comparator.reverseOrder());

  /** What tells one list from another. */
  private record Key(String name, Optional<String> account) {
    /** Says nothing of its content: a log or a report may hold this. */
    @Override
    public String toString() {
      return "Key[]";
    }
  }

  private ReminderGroups() {}

  /**
   * Makes the list.
   *
   * @param reminders those of the calendars that are shown, done or not. One that several lists
   *     have is in the group of the first
   * @param calendars all that are known, in the order of the groups
   * @param showDone whether those that were done lately are there too
   * @param doneOpen whether their group is unfolded
   * @return the empty list if there is nothing to show
   */
  public static AgendaList of(
      List<SystemReminder> reminders,
      List<CalendarInfo> calendars,
      LocalDate today,
      boolean showDone,
      boolean doneOpen,
      Messages messages) {
    Map<Key, List<SystemReminder>> groups = new LinkedHashMap<>();
    for (CalendarInfo calendar : calendars) {
      if (calendar.kind() == CalendarInfo.Kind.REMINDERS) {
        groups.put(new Key(calendar.name(), calendar.account()), new ArrayList<>());
      }
    }
    // A list whose name is not read yet has its group after the others.
    reminders.stream()
        .filter(reminder -> !reminder.done())
        .forEach(reminder ->
            groups
                .computeIfAbsent(
                    new Key(reminder.calendar(), reminder.account()), _ -> new ArrayList<>())
                .add(reminder));
    Set<String> shared =
        groups.keySet().stream()
            .collect(Collectors.groupingBy(Key::name, Collectors.counting()))
            .entrySet()
            .stream()
            .filter(names -> names.getValue() > 1)
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());

    ReminderRows rows = new ReminderRows(messages, today);
    List<ListItem> items = new ArrayList<>();
    groups.forEach((list, all) -> {
      if (!all.isEmpty()) {
        String name =
            list.account()
                .filter(_ -> shared.contains(list.name()))
                .map(account -> messages.text("calendar.found-in.account", list.name(), account))
                .orElse(list.name());
        items.add(
            title(
                Optional.of(Tint.of(all.getFirst().color(), Tint.NEUTRAL)),
                name,
                all.size(),
                Fold.NONE,
                messages));
        all.stream().sorted(BY_DATE).map(rows::inList).forEach(items::add);
      }
    });

    List<SystemReminder> done =
        reminders.stream()
            .filter(reminder -> showDone && reminder.isDoneSince(today.minusDays(LATELY)))
            .sorted(LAST_DONE_FIRST)
            .toList();
    if (!done.isEmpty()) {
      if (items.isEmpty()) {
        items.add(new Notice(0, Notice.Kind.EMPTY, messages.text("system-reminders.none.title")));
      }
      items.add(
          title(
              Optional.empty(),
              messages.text("system-reminders.done"),
              done.size(),
              doneOpen ? Fold.OPEN : Fold.CLOSED,
              messages));
      if (doneOpen) {
        done.stream().map(rows::done).forEach(items::add);
      }
    }
    return items.isEmpty() ? AgendaList.EMPTY : new AgendaList(items);
  }

  private static ReminderTitle title(
      Optional<Tint> tint, String name, int size, Fold fold, Messages messages) {
    String count = messages.count("calendar.system-reminders", size);
    String description =
        switch (fold) {
          case NONE ->
              Stream.of(name, count)
                  .filter(text -> !text.isEmpty())
                  .collect(Collectors.joining(", "));
          case OPEN -> messages.text("journal.part.open", name, count);
          case CLOSED -> messages.text("journal.part.folded", name, count);
        };
    return new ReminderTitle(tint, name, messages.whole(size), fold, description);
  }
}
