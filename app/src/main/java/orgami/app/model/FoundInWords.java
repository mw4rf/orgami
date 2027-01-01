package orgami.app.model;

import java.util.List;
import java.util.stream.Collectors;
import orgami.app.i18n.Messages;
import orgami.app.platform.FoundIn;

/** What the user reads of the calendars in which an item is found. For the screen only. */
final class FoundInWords {
  private FoundInWords() {}

  static CalendarsShort brief(List<FoundIn> calendars, Messages messages) {
    int others = calendars.size() - 1;
    return new CalendarsShort(
        calendars.getFirst().calendar(),
        others == 0 ? "" : messages.text("calendar.found-in.more", messages.whole(others)));
  }

  static String all(List<FoundIn> calendars, Messages messages) {
    return names(calendars, messages).stream().collect(Collectors.joining(", "));
  }

  /** Returns all of them as a part of a sentence, each between quotation marks. */
  static String quoted(List<FoundIn> calendars, Messages messages) {
    List<String> names =
        names(calendars, messages).stream()
            .map(name -> messages.text("calendar.found-in.quoted", name))
            .toList();
    int last = names.size() - 1;
    return last == 0
        ? names.getFirst()
        : messages.text(
            "calendar.found-in.list", String.join(", ", names.subList(0, last)), names.get(last));
  }

  /** Returns their names, with the account of those whose name another of them has too. */
  private static List<String> names(List<FoundIn> calendars, Messages messages) {
    return calendars.stream()
        .map(found -> {
          String name = found.calendar();
          boolean shared =
              calendars.stream().filter(other -> other.calendar().equals(name)).count() > 1;
          return found
              .account()
              .filter(_ -> shared)
              .map(account -> messages.text("calendar.found-in.account", name, account))
              .orElse(name);
        })
        .toList();
  }
}
