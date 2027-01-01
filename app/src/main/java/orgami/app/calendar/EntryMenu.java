package orgami.app.calendar;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.control.MenuItem;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.ListItem.KeywordMark;
import orgami.engine.agenda.TimeOfDay;

/** The lines of the menu that lists the entries of a day. */
final class EntryMenu {
  /** Of a title: a menu is as wide as its longest line. */
  private static final int LONGEST_TITLE = 60;

  private EntryMenu() {}

  /**
   * @param chosen receives the entry of the line that the user chooses
   */
  static List<MenuItem> lines(List<GridItem> items, Messages messages, Consumer<GridItem> chosen) {
    return items.stream().map(item -> line(item, messages, chosen)).toList();
  }

  /** There is room for the end of a time here. */
  private static String time(GridItem item, Messages messages) {
    if (item.isForeign()) {
      return item.time();
    }
    Optional<TimeOfDay> range =
        CalendarItems.timeOfDay(item.reason())
            .filter(time -> time.end().isPresent() && item.reason().part().isEmpty());
    return range
        .map(time -> new DateWords(messages, LocalDate.EPOCH).time(time.start(), time.end()))
        .orElseGet(item::time);
  }

  private static MenuItem line(GridItem item, Messages messages, Consumer<GridItem> chosen) {
    String title = item.title();
    if (title.codePointCount(0, title.length()) > LONGEST_TITLE) {
      title = title.substring(0, title.offsetByCodePoints(0, LONGEST_TITLE)).strip() + "…";
    }
    // A menu has no frame around a deadline and no sign of what is closed or in a note, so a word
    // says it.
    String why =
        item.isClosed()
            ? messages.text("timeline.closed")
            : item.isDeadline()
                ? messages.text("months.menu.deadline")
                : item.isOfNote()
                    ? messages.text("date.note.short")
                    : item.event().isPresent()
                        ? messages.text("calendar.item.event")
                        : item.reminder().isPresent()
                            ? messages.text("calendar.item.reminder")
                            : "";
    MenuItem line =
        new MenuItem(
            Stream.of(
                    time(item, messages),
                    why,
                    item.keyword().map(KeywordMark::word).orElse(""),
                    title)
                .filter(text -> !text.isEmpty())
                .collect(Collectors.joining("  ")));
    // A title may contain an underscore, which is not a mnemonic.
    line.setMnemonicParsing(false);
    line.setOnAction(_ -> chosen.accept(item));
    return line;
  }
}
