package orgami.app.calendar;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.KeywordMark;
import orgami.app.model.ListItem.PriorityLabel;
import orgami.app.model.ListItem.TagMark;
import orgami.engine.agenda.DueRepeat;
import orgami.engine.agenda.TimeOfDay;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.AgendaPreferences.ScheduledBesideDeadline;
import orgami.engine.preferences.CalendarEntries;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.view.AgendaItem;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.ViewEvaluator;
import orgami.engine.view.ViewResult;

/**
 * What the requests of all the calendar views share: the question to the agenda of the engine, and
 * the texts of an item. Its objects are for the background only.
 */
final class CalendarItems {
  /**
   * Returns the order of the lines of a day: that of the agenda, but a repeat that is due today is
   * at its time, or after the others without a time if it has none. The agenda has it among these,
   * by its urgency. For a stable sort of lines in the order of the agenda.
   */
  static Comparator<AgendaItem> order(Preferences preferences) {
    int untimed = preferences.agenda().untimedLast() ? Integer.MAX_VALUE : -1;
    return Comparator.<AgendaItem>comparingInt(
            line -> timeOfDay(line).map(time -> time.start().toMinutes()).orElse(untimed))
        .thenComparing(line -> line.due().isPresent() && timeOfDay(line).isEmpty());
  }

  private final Messages messages;
  private final EntryColors colors;
  private final DateWords words;
  private final CalendarEntries look;

  /**
   * @param look how the preferences have entries look
   */
  CalendarItems(Messages messages, EntryColors colors, LocalDate today, CalendarEntries look) {
    this.look = look;
    this.messages = messages;
    this.colors = colors;
    this.words = new DateWords(messages, today);
  }

  /**
   * Asks for the lines of some days, in one block without groups.
   *
   * @param last included
   * @param closed whether the days have the entries closed on them, whatever the log mode of the
   *     preferences
   */
  static ViewResult ask(
      LocalDate first,
      LocalDate last,
      Filter filter,
      Preferences preferences,
      List<FileOutline> files,
      AgendaSource agenda,
      LocalDate today,
      boolean closed) {
    AgendaSource source =
        (closed ? agenda.withLog(Set.of(LogRecordKind.CLOSED)) : agenda)
            .withScheduledBesideDeadline();
    ScheduledBesideDeadline beside = preferences.agenda().scheduledBesideDeadline();
    // The view asks for the lines of today; the days wanted answer.
    AgendaSource days =
        (all, _, _, now) -> withoutHidden(source.items(all, first, last, now), beside, now, closed);
    return new ViewEvaluator(preferences, days)
        .evaluate(filter.in(view(), preferences), files, today);
  }

  /**
   * Leaves out the scheduled dates that the preferences do not want beside a deadline of the same
   * day. The agenda would leave them out for a warning too, which no calendar shows: the entry
   * would be nowhere on its day.
   */
  private static List<AgendaItem> withoutHidden(
      List<AgendaItem> items, ScheduledBesideDeadline beside, LocalDate today, boolean closed) {
    if (beside == ScheduledBesideDeadline.SHOWN) {
      return items;
    }
    record OnDay(EntryInfo entry, LocalDate day) {}
    Set<OnDay> deadlines =
        items.stream()
            .filter(item -> isDeadline(item) && isOnItsDay(item, closed))
            .map(item -> new OnDay(item.entry(), item.day().orElseThrow()))
            .collect(Collectors.toSet());
    return items.stream()
        .filter(item -> {
          boolean scheduled =
              item.kind() == AgendaItem.Kind.SCHEDULED
                  || item.kind() == AgendaItem.Kind.SCHEDULED_REMINDER;
          return !scheduled
              || item.habit().isPresent()
              || beside == ScheduledBesideDeadline.HIDDEN_IF_PAST
                  && !item.date().orElseThrow().isBefore(today)
              || !deadlines.contains(new OnDay(item.entry(), item.day().orElseThrow()));
        })
        .toList();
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
   * Whether a line is there because of a date of its own day or a repeat of it. The reminders of
   * today are not, as their dates are on other days, unless a repeat of a late date is due today:
   * then the reminder is all that the agenda says of it. Neither are the expressions of the diary
   * that are not read, which have no day. Of the log, only the closing dates are there, and only if
   * they are asked for.
   */
  static boolean isOnItsDay(AgendaItem reason, boolean closed) {
    return switch (reason.kind()) {
      // The preferences may list a habit on today before its date.
      case SCHEDULED -> reason.date().filter(date -> date.isAfter(reason.day().get())).isEmpty();
      case DEADLINE, TIMESTAMP, RANGE, INACTIVE, SEXP, NOTE -> true;
      case SCHEDULED_REMINDER, DEADLINE_OVERDUE -> reason.due().isPresent();
      case CLOSED -> closed;
      case DEADLINE_WARNING, CLOCK, STATE, DIARY -> false;
    };
  }

  /** Returns what is said of a line before its day: why it is there, or that it has no time. */
  Optional<String> lead(AgendaItem reason) {
    if (isDeadline(reason)) {
      return Optional.of(messages.text("calendar.item.deadline"));
    }
    if (isClosed(reason)) {
      return Optional.of(messages.text("calendar.item.closed"));
    }
    if (isOfNote(reason)) {
      return Optional.of(messages.text("calendar.item.note"));
    }
    return timeOfDay(reason).isPresent()
        ? Optional.empty()
        : Optional.of(messages.text("calendar.item.all-day"));
  }

  /** Whether a line is there because the entry was closed on the day: a record, not a date. */
  static boolean isClosed(AgendaItem reason) {
    return reason.kind() == AgendaItem.Kind.CLOSED;
  }

  /** Whether a line is there because the task is in the note of the day: it has no date. */
  static boolean isOfNote(AgendaItem reason) {
    return reason.kind() == AgendaItem.Kind.NOTE;
  }

  /** Whether a line is there because of an inactive date: a mention of the day, not a plan. */
  static boolean isInactive(AgendaItem reason) {
    return reason.kind() == AgendaItem.Kind.INACTIVE;
  }

  /** Whether a line is there because of a range of dates, active or not. */
  static boolean isRange(AgendaItem reason) {
    return reason.kind() == AgendaItem.Kind.RANGE || isInactive(reason) && reason.date().isEmpty();
  }

  /**
   * Whether a line {@link #isOnItsDay on its day} is a repeat, and not the date written. The agenda
   * calls a repeat of a late date that is due today a reminder.
   */
  static boolean isRepeat(AgendaItem reason) {
    return reason.repeat() || reason.due().isPresent();
  }

  static boolean isDeadline(AgendaItem reason) {
    return reason.kind() == AgendaItem.Kind.DEADLINE
        || reason.kind() == AgendaItem.Kind.DEADLINE_OVERDUE;
  }

  /** Returns when a line is on its day, which a reminder says apart. */
  static Optional<TimeOfDay> timeOfDay(AgendaItem reason) {
    return reason.due().map(DueRepeat::time).orElseGet(reason::time);
  }

  /** Returns the time of a line, with its end if it has one. */
  String time(AgendaItem reason) {
    TimeOfDay time = timeOfDay(reason).orElseThrow();
    return words.time(time.start(), time.end());
  }

  /** Returns the time of a line without its end. */
  String start(AgendaItem reason) {
    return words.time(timeOfDay(reason).orElseThrow().start(), Optional.empty());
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
   * Makes an item for a view that lists the entries of a day one under the other.
   *
   * @param withEnd whether there is room for the end of a time; a screen reader always says it
   */
  GridItem line(int rank, EntryRow row, AgendaItem reason, boolean withEnd) {
    boolean timed = timeOfDay(reason).isPresent();
    String said = withPart(timed ? time(reason) : "", reason);
    String shown = withEnd ? said : withPart(timed ? start(reason) : "", reason);
    return item(rank, row, reason, shown, said, lead(reason));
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
                Stream.of(row.blocked() ? messages.text("row.blocked") : ""),
                lead.stream(),
                Stream.of(words.full(reason.day().orElseThrow())),
                Stream.of(said),
                reason.date().filter(_ -> isRepeat(reason)).stream()
                    .map(date -> messages.text("calendar.item.repeat", words.full(date))),
                row.tags().stream().map(TagMark::name),
                row.category().stream())
            .flatMap(texts -> texts)
            .filter(text -> !text.isEmpty())
            .collect(Collectors.joining(", "));
    return new GridItem(rank, row, reason, colors.of(row.entry()), shown, description, look);
  }
}
