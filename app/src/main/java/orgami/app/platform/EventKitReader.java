package orgami.app.platform;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import orgami.app.platform.EventKit.Due;
import orgami.app.platform.EventKit.Found;
import orgami.app.platform.EventKit.FoundCalendar;
import orgami.app.platform.EventKit.FoundReminder;
import orgami.app.platform.EventKit.Rgb;

/**
 * Reads the objects of EventKit, and sends none of them a message that it was not asked for first
 * (DEC-052): what an object does not answer is left empty and counted. It knows the objects by
 * {@link Messages} only, so that a test reads objects of its own.
 *
 * <p>For the thread of the calendar, but for {@link #unanswered}.
 *
 * @param <O> an object of the system
 */
final class EventKitReader<O> {
  /**
   * What is called of the system. A message is only sent to an object that is not nil and has
   * answered that it knows it.
   */
  interface Messages<O> {
    boolean isNil(O object);

    /** Returns what two objects of one class have in common, and no others. */
    long kind(O object);

    boolean answers(O object, EventKitNames row);

    /** Returns the class of a row that is sent to a class. */
    O owner(EventKitNames row);

    O object(O to, EventKitNames row);

    O object(O to, EventKitNames row, O argument);

    O object(O to, EventKitNames row, long argument);

    long number(O to, EventKitNames row);

    double decimal(O to, EventKitNames row);

    boolean flag(O to, EventKitNames row);

    /** Returns a text that answers {@link EventKitNames#TEXT_CHARACTERS}, in Java. */
    Optional<String> text(O string);

    /** Runs calls, and lets go of the objects that they made. */
    void inPool(Runnable calls);
  }

  /** What is asked once: the answer is that of every object of the class. */
  private record Question(long kind, EventKitNames row) {}

  private final Messages<O> messages;
  private final Map<Question, Boolean> answers = new HashMap<>();
  private final Map<EventKitNames, Long> unanswered = new ConcurrentHashMap<>();

  EventKitReader(Messages<O> messages) {
    this.messages = messages;
  }

  /** Returns how many objects did not answer, by the number of the row. On any thread. */
  Map<Integer, Long> unanswered() {
    Map<Integer, Long> counts = new TreeMap<>();
    unanswered.forEach((row, count) -> counts.put(row.number(), count));
    return Collections.unmodifiableMap(counts);
  }

  void forgetCounts() {
    unanswered.clear();
  }

  /** Gives each object of an array, which may be nil. None outlives the call of the consumer. */
  void each(O array, Consumer<O> consumer) {
    if (messages.isNil(array)) {
      return;
    }
    boolean counts = answers(array, EventKitNames.ARRAY_COUNT);
    boolean gives = answers(array, EventKitNames.ARRAY_AT);
    if (!counts || !gives) {
      return;
    }
    long count = messages.number(array, EventKitNames.ARRAY_COUNT);
    for (long i = 0; i < count; i++) {
      long index = i;
      // One pool for each: there may be thousands.
      messages.inPool(
          () -> present(messages.object(array, EventKitNames.ARRAY_AT, index)).ifPresent(consumer));
    }
  }

  /** Reads an event, which is not nil; nothing for one that says no time. */
  Optional<Found> event(O event) {
    Optional<Double> start = object(event, EventKitNames.EVENT_START).flatMap(this::seconds);
    if (start.isEmpty()) {
      return Optional.empty();
    }
    Optional<Double> end = object(event, EventKitNames.EVENT_END).flatMap(this::seconds);
    Optional<FoundCalendar> calendar =
        object(event, EventKitNames.EVENT_CALENDAR).map(this::calendar);
    return Optional.of(
        new Found(
            text(event, EventKitNames.EVENT_TITLE).orElse(""),
            start.get(),
            end.or(() -> start).get(),
            flag(event, EventKitNames.EVENT_ALL_DAY),
            calendar.map(FoundCalendar::name).orElse(""),
            calendar.flatMap(FoundCalendar::color),
            text(event, EventKitNames.EVENT_PLACE),
            calendar.flatMap(FoundCalendar::account),
            text(event, EventKitNames.EVENT_NOTES),
            object(event, EventKitNames.EVENT_ADDRESS)
                .flatMap(address -> text(address, EventKitNames.ADDRESS_TEXT))));
  }

  /** Reads a reminder, which is not nil. */
  FoundReminder reminder(O reminder) {
    Optional<FoundCalendar> calendar =
        object(reminder, EventKitNames.REMINDER_CALENDAR).map(this::calendar);
    return new FoundReminder(
        text(reminder, EventKitNames.REMINDER_TITLE).orElse(""),
        object(reminder, EventKitNames.REMINDER_DUE).map(this::due),
        flag(reminder, EventKitNames.REMINDER_DONE),
        object(reminder, EventKitNames.REMINDER_DONE_AT).flatMap(this::seconds),
        number(reminder, EventKitNames.REMINDER_PRIORITY).orElse(0L),
        calendar.map(FoundCalendar::name).orElse(""),
        calendar.flatMap(FoundCalendar::color),
        calendar.flatMap(FoundCalendar::account),
        text(reminder, EventKitNames.REMINDER_NOTES),
        object(reminder, EventKitNames.REMINDER_ADDRESS)
            .flatMap(address -> text(address, EventKitNames.ADDRESS_TEXT)));
  }

  private Due due(O parts) {
    return new Due(
        part(parts, EventKitNames.PARTS_YEAR),
        part(parts, EventKitNames.PARTS_MONTH),
        part(parts, EventKitNames.PARTS_DAY),
        part(parts, EventKitNames.PARTS_HOUR),
        part(parts, EventKitNames.PARTS_MINUTE));
  }

  private long part(O parts, EventKitNames row) {
    return number(parts, row).orElse(Due.UNDEFINED);
  }

  /** Reads the calendars of an array, which may be nil. */
  List<FoundCalendar> calendars(O array) {
    List<FoundCalendar> calendars = new ArrayList<>();
    each(array, calendar -> calendars.add(calendar(calendar)));
    return calendars;
  }

  private FoundCalendar calendar(O calendar) {
    return new FoundCalendar(
        text(calendar, EventKitNames.CALENDAR_TITLE).orElse(""),
        object(calendar, EventKitNames.CALENDAR_COLOR).flatMap(this::color),
        object(calendar, EventKitNames.CALENDAR_SOURCE)
            .flatMap(source -> text(source, EventKitNames.SOURCE_TITLE)));
  }

  private Optional<Double> seconds(O date) {
    return decimal(date, EventKitNames.DATE_SECONDS);
  }

  /** The parts of a colour can only be asked for once it is one of this space. */
  private Optional<Rgb> color(O color) {
    Optional<O> converted =
        object(messages.owner(EventKitNames.COLOR_SPACE), EventKitNames.COLOR_SPACE)
            .filter(space -> answers(color, EventKitNames.COLOR_CONVERTED))
            .flatMap(
                space -> present(messages.object(color, EventKitNames.COLOR_CONVERTED, space)));
    if (converted.isEmpty()) {
      return Optional.empty();
    }
    Optional<Double> red = decimal(converted.get(), EventKitNames.COLOR_RED);
    Optional<Double> green = decimal(converted.get(), EventKitNames.COLOR_GREEN);
    Optional<Double> blue = decimal(converted.get(), EventKitNames.COLOR_BLUE);
    return red.isPresent() && green.isPresent() && blue.isPresent()
        ? Optional.of(new Rgb(red.get(), green.get(), blue.get()))
        : Optional.empty();
  }

  // --- One field ---------------------------------------------------------------

  /** Whether an object, which is not nil, knows a message; one that does not is counted. */
  private boolean answers(O to, EventKitNames row) {
    boolean known =
        answers.computeIfAbsent(
            new Question(messages.kind(to), row), _ -> messages.answers(to, row));
    if (!known) {
      unanswered.merge(row, 1L, Long::sum);
    }
    return known;
  }

  private Optional<O> present(O object) {
    return messages.isNil(object) ? Optional.empty() : Optional.of(object);
  }

  private Optional<O> object(O to, EventKitNames row) {
    return answers(to, row) ? present(messages.object(to, row)) : Optional.empty();
  }

  private Optional<String> text(O to, EventKitNames row) {
    return object(to, row)
        .filter(string -> answers(string, EventKitNames.TEXT_CHARACTERS))
        .flatMap(messages::text);
  }

  private Optional<Double> decimal(O to, EventKitNames row) {
    return answers(to, row) ? Optional.of(messages.decimal(to, row)) : Optional.empty();
  }

  private Optional<Long> number(O to, EventKitNames row) {
    return answers(to, row) ? Optional.of(messages.number(to, row)) : Optional.empty();
  }

  private boolean flag(O to, EventKitNames row) {
    return answers(to, row) && messages.flag(to, row);
  }
}
