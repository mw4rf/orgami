package orgami.app.calendar;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.PriorityLabel;
import orgami.app.model.ListItem.TagMark;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;

/**
 * What the requests of all the calendar views share: the question to the agenda of the engine, and
 * the texts of an item. For the background only.
 */
final class CalendarItems {
  private final Messages messages;
  private final EntryColors colors;
  private final DateWords words;

  CalendarItems(Messages messages, EntryColors colors, LocalDate today) {
    this.messages = messages;
    this.colors = colors;
    this.words = new DateWords(messages, today);
  }

  /**
   * Asks for the lines of some days, in one block without groups.
   *
   * @param last included
   */
  static ViewResult ask(
      LocalDate first,
      LocalDate last,
      Filter filter,
      Preferences preferences,
      List<FileOutline> files,
      AgendaSource agenda,
      LocalDate today) {
    // The view asks for the lines of today; the days wanted answer.
    AgendaSource days = (all, _, _, now) -> agenda.items(all, first, last, now);
    return new ViewEvaluator(preferences, days)
        .evaluate(filter.in(view(), preferences), files, today);
  }

  private static ViewPreferences view() {
    return new ViewPreferences(
        "calendar",
        Optional.empty(),
        List.of(
            new ViewPreferences.Block(
                "",
                "",
                Optional.of(NamedSpan.DAY),
                NamedGroup.NONE,
                List.of(),
                List.of(),
                Optional.empty())));
  }

  /** Returns the lines of the agenda in a result of {@link #ask}, in their order. */
  static List<AgendaItem> reasons(ViewResult result) {
    return result.blocks().getFirst().groups().stream()
        .flatMap(group -> group.rows().stream())
        .map(row -> row.item().orElseThrow())
        .toList();
  }

  /**
   * Whether a line is there because of a date of its own day. The reminders of today are not, as
   * their dates are on other days, and neither are the records of the log and the expressions of
   * the diary, which have no day.
   */
  static boolean isOnItsDay(AgendaItem reason) {
    return switch (reason.kind()) {
      case SCHEDULED, DEADLINE, TIMESTAMP, RANGE -> true;
      case SCHEDULED_REMINDER, DEADLINE_WARNING, DEADLINE_OVERDUE, CLOSED, CLOCK, STATE, DIARY ->
          false;
    };
  }

  /** Returns the time of a line, with its end if it has one. */
  String time(AgendaItem reason) {
    TimeOfDay time = reason.time().orElseThrow();
    return words.time(time.start(), time.end());
  }

  /** Returns the time of a line without its end. */
  String start(AgendaItem reason) {
    return words.time(reason.time().orElseThrow().start(), Optional.empty());
  }

  /** Puts after a time, maybe an empty one, which day of a range it is. */
  String withPart(String time, AgendaItem reason) {
    return Stream.concat(
            Stream.of(time).filter(text -> !text.isEmpty()),
            reason.part().stream()
                .map(part -> messages.text("calendar.part", part.day(), part.days())))
        .collect(Collectors.joining(" "));
  }

  /**
   * Makes an item. It says the day of the item, and not the date written, which may be that of
   * another repeat.
   *
   * @param shown the time on the chip
   * @param said the time for a screen reader
   * @param lead what is said before the day
   */
  GridItem item(
      int rank, EntryRow row, AgendaItem reason, String shown, String said, Optional<String> lead) {
    String description =
        Stream.of(
                row.keyword().map(KeywordMark::word).stream(),
                row.priority().map(PriorityLabel::text).stream(),
                Stream.of(row.plainTitle()),
                lead.stream(),
                Stream.of(words.full(reason.day().orElseThrow())),
                Stream.of(said),
                reason.date().filter(_ -> reason.repeat()).stream()
                    .map(date -> messages.text("calendar.item.repeat", words.full(date))),
                row.tags().stream().map(TagMark::name),
                row.category().stream())
            .flatMap(texts -> texts)
            .filter(text -> !text.isEmpty())
            .collect(Collectors.joining(", "));
    return new GridItem(rank, row, reason, colors.of(row.entry()), shown, description);
  }
}
