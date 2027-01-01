package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.platform.EventKit.Due;
import orgami.app.platform.EventKit.Found;
import orgami.app.platform.EventKit.FoundCalendar;
import orgami.app.platform.EventKit.FoundReminder;
import orgami.app.platform.EventKit.Rgb;

/**
 * How the objects of the system are read, with objects of the test: nothing native is called. An
 * object that is sent what it does not know ends this test, as it would end the application.
 */
class EventKitReaderTest {
  private static final Rgb BLUE = new Rgb(0.1, 0.6, 0.9);

  /**
   * An object of the system.
   *
   * @param kind its class
   * @param answers what it knows; null for an answer that is nil
   */
  private record Thing(String kind, Map<EventKitNames, Object> answers) {
    Thing(String kind) {
      this(kind, new EnumMap<>(EventKitNames.class));
    }

    Thing with(EventKitNames row, Object answer) {
      answers.put(row, answer);
      return this;
    }

    Thing without(EventKitNames row) {
      answers.remove(row);
      return this;
    }
  }

  private static final Thing NIL = new Thing("nil");

  private static final class FakeMessages implements EventKitReader.Messages<Thing> {
    final List<String> asked = new ArrayList<>();
    final Thing space = new Thing("space type").with(EventKitNames.COLOR_SPACE, new Thing("space"));
    int pools;
    int deepest;

    private Object sent(Thing to, EventKitNames row) {
      if (to == NIL || !to.answers.containsKey(row)) {
        throw new AssertionError(row + " sent to " + to.kind);
      }
      return to.answers.get(row);
    }

    @Override
    public boolean isNil(Thing object) {
      return object == NIL;
    }

    @Override
    public long kind(Thing object) {
      return object.kind.hashCode();
    }

    @Override
    public boolean answers(Thing object, EventKitNames row) {
      if (object == NIL) {
        throw new AssertionError("nil is asked for " + row);
      }
      asked.add(object.kind + " " + row);
      return object.answers.containsKey(row);
    }

    @Override
    public Thing owner(EventKitNames row) {
      assertEquals(EventKitNames.COLOR_SPACE, row);
      return space;
    }

    @Override
    public Thing object(Thing to, EventKitNames row) {
      Object answer = sent(to, row);
      return answer == null
          ? NIL
          : answer instanceof Thing thing
              ? thing
              : new Thing("text").with(EventKitNames.TEXT_CHARACTERS, answer);
    }

    @Override
    public Thing object(Thing to, EventKitNames row, Thing argument) {
      assertEquals("space", argument.kind);
      return object(to, row);
    }

    @Override
    public Thing object(Thing to, EventKitNames row, long argument) {
      return (Thing) ((List<?>) sent(to, row)).get((int) argument);
    }

    @Override
    public long number(Thing to, EventKitNames row) {
      return (long) sent(to, row);
    }

    @Override
    public double decimal(Thing to, EventKitNames row) {
      return (double) sent(to, row);
    }

    @Override
    public boolean flag(Thing to, EventKitNames row) {
      return (boolean) sent(to, row);
    }

    @Override
    public Optional<String> text(Thing string) {
      return Optional.ofNullable((String) sent(string, EventKitNames.TEXT_CHARACTERS));
    }

    @Override
    public void inPool(Runnable calls) {
      pools++;
      deepest = Math.max(deepest, pools);
      calls.run();
      pools--;
    }
  }

  private final FakeMessages messages = new FakeMessages();
  private final EventKitReader<Thing> reader = new EventKitReader<>(messages);

  private final Thing converted =
      new Thing("converted")
          .with(EventKitNames.COLOR_RED, 0.1)
          .with(EventKitNames.COLOR_GREEN, 0.6)
          .with(EventKitNames.COLOR_BLUE, 0.9);
  private final Thing color = new Thing("color").with(EventKitNames.COLOR_CONVERTED, converted);
  private final Thing source = new Thing("source").with(EventKitNames.SOURCE_TITLE, "Cloud");
  private final Thing calendar =
      new Thing("calendar")
          .with(EventKitNames.CALENDAR_TITLE, "Home")
          .with(EventKitNames.CALENDAR_COLOR, color)
          .with(EventKitNames.CALENDAR_SOURCE, source);
  private final Thing address =
      new Thing("address").with(EventKitNames.ADDRESS_TEXT, "https://example.org/walk");
  private final Thing event = event("Walk");

  private static Thing date(double seconds) {
    return new Thing("date").with(EventKitNames.DATE_SECONDS, seconds);
  }

  private static Thing array(Thing... all) {
    return new Thing("array")
        .with(EventKitNames.ARRAY_COUNT, (long) all.length)
        .with(EventKitNames.ARRAY_AT, Arrays.asList(all));
  }

  private Thing event(String title) {
    return new Thing("event")
        .with(EventKitNames.EVENT_TITLE, title)
        .with(EventKitNames.EVENT_START, date(100))
        .with(EventKitNames.EVENT_END, date(200))
        .with(EventKitNames.EVENT_ALL_DAY, true)
        .with(EventKitNames.EVENT_CALENDAR, calendar)
        .with(EventKitNames.EVENT_PLACE, "Park")
        .with(EventKitNames.EVENT_NOTES, "Bring bread")
        .with(EventKitNames.EVENT_ADDRESS, address);
  }

  private static final Found WHOLE =
      new Found(
          "Walk",
          100,
          200,
          true,
          "Home",
          Optional.of(BLUE),
          Optional.of("Park"),
          Optional.of("Cloud"),
          Optional.of("Bring bread"),
          Optional.of("https://example.org/walk"));

  @Test
  void anEventIsReadWhole() {
    assertEquals(Optional.of(WHOLE), reader.event(event));
    assertEquals(Map.of(), reader.unanswered());
  }

  @Test
  void whatIsNilIsEmptyAndNotCounted() {
    Thing bare =
        new Thing("event")
            .with(EventKitNames.EVENT_TITLE, null)
            .with(EventKitNames.EVENT_START, date(100))
            .with(EventKitNames.EVENT_END, null)
            .with(EventKitNames.EVENT_ALL_DAY, false)
            .with(EventKitNames.EVENT_CALENDAR, null)
            .with(EventKitNames.EVENT_PLACE, null)
            .with(EventKitNames.EVENT_NOTES, null)
            .with(EventKitNames.EVENT_ADDRESS, null);
    assertEquals(
        Optional.of(new Found("", 100, 100, false, "", Optional.empty(), Optional.empty())),
        reader.event(bare));
    bare.with(EventKitNames.EVENT_START, null);
    assertEquals(Optional.empty(), reader.event(bare));
    assertEquals(Map.of(), reader.unanswered());
  }

  /** Each field is lost alone. */
  @Test
  void aFieldThatIsNotAnsweredIsEmptyAndCounted() {
    event.without(EventKitNames.EVENT_NOTES).without(EventKitNames.EVENT_ALL_DAY);
    Found found = reader.event(event).orElseThrow();
    assertEquals(
        new Found(
            WHOLE.title(),
            100,
            200,
            false,
            WHOLE.calendar(),
            WHOLE.color(),
            WHOLE.place(),
            WHOLE.account(),
            Optional.empty(),
            WHOLE.address()),
        found);
    assertEquals(Map.of(203, 1L, 206, 1L), reader.unanswered());
  }

  @Test
  void whatIsBelowAnEventIsAskedToo() {
    calendar.without(EventKitNames.CALENDAR_TITLE);
    source.without(EventKitNames.SOURCE_TITLE);
    address.without(EventKitNames.ADDRESS_TEXT);
    converted.without(EventKitNames.COLOR_GREEN);
    assertEquals(
        Optional.of(
            new Found(
                "Walk",
                100,
                200,
                true,
                "",
                Optional.empty(),
                Optional.of("Park"),
                Optional.empty(),
                Optional.of("Bring bread"),
                Optional.empty())),
        reader.event(event));
    assertEquals(List.of(300, 400, 620, 702), List.copyOf(reader.unanswered().keySet()));
  }

  @Test
  void aColourOrItsSpaceMayNotAnswer() {
    color.without(EventKitNames.COLOR_CONVERTED);
    assertEquals(
        List.of(new FoundCalendar("Home", Optional.empty(), Optional.of("Cloud"))),
        reader.calendars(array(calendar)));
    messages.space.without(EventKitNames.COLOR_SPACE);
    EventKitReader<Thing> another = new EventKitReader<>(messages);
    assertEquals(
        List.of(new FoundCalendar("Home", Optional.empty(), Optional.of("Cloud"))),
        another.calendars(array(calendar)));
    assertEquals(Map.of(700, 1L), reader.unanswered());
    assertEquals(Map.of(710, 1L), another.unanswered());
  }

  @Test
  void anEventThatDoesNotSayItsStartIsLeftOut() {
    List<String> titles = new ArrayList<>();
    Thing without = new Thing("other event").with(EventKitNames.EVENT_TITLE, "Lost");
    reader.each(
        array(without, event, without),
        each -> reader.event(each).ifPresent(found -> titles.add(found.title())));
    assertEquals(List.of("Walk"), titles);
    assertEquals(Map.of(201, 2L), reader.unanswered());

    reader.forgetCounts();
    assertEquals(Map.of(), reader.unanswered());
  }

  /** The end is then its start; one whose start has no number says no time. */
  @Test
  void aDateMayNotSayItsTime() {
    event.with(EventKitNames.EVENT_END, new Thing("other date"));
    assertEquals(100, reader.event(event).orElseThrow().end());
    event.with(EventKitNames.EVENT_START, new Thing("other date"));
    assertEquals(Optional.empty(), reader.event(event));
    assertEquals(Map.of(611, 2L), reader.unanswered());
  }

  @Test
  void aTextMayNotBeOne() {
    event.with(EventKitNames.EVENT_PLACE, new Thing("number"));
    assertEquals(Optional.empty(), reader.event(event).orElseThrow().place());
    assertEquals(Map.of(630, 1L), reader.unanswered());
  }

  @Test
  void aQuestionIsAskedOnceForAClass() {
    reader.each(
        array(event, event("Swim"), event("Run").without(EventKitNames.EVENT_NOTES)),
        each -> {
          // The third would not answer; but it is of the class that did.
          if (!each.answers.get(EventKitNames.EVENT_TITLE).equals("Run")) {
            assertTrue(reader.event(each).isPresent());
          }
        });
    assertEquals(messages.asked.stream().distinct().toList(), messages.asked);
    assertTrue(messages.asked.contains("event EVENT_NOTES"));
  }

  private final Thing parts =
      new Thing("parts")
          .with(EventKitNames.PARTS_YEAR, 2024L)
          .with(EventKitNames.PARTS_MONTH, 2L)
          .with(EventKitNames.PARTS_DAY, 29L)
          .with(EventKitNames.PARTS_HOUR, 9L)
          .with(EventKitNames.PARTS_MINUTE, 30L);

  private final Thing reminder =
      new Thing("reminder")
          .with(EventKitNames.REMINDER_TITLE, "Water the plants")
          .with(EventKitNames.REMINDER_CALENDAR, calendar)
          .with(EventKitNames.REMINDER_NOTES, "Not the cactus")
          .with(EventKitNames.REMINDER_ADDRESS, address)
          .with(EventKitNames.REMINDER_DUE, parts)
          .with(EventKitNames.REMINDER_DONE, true)
          .with(EventKitNames.REMINDER_DONE_AT, date(300))
          .with(EventKitNames.REMINDER_PRIORITY, 5L);

  @Test
  void aReminderIsReadWhole() {
    FoundReminder found = reader.reminder(reminder);
    assertEquals(
        new FoundReminder(
            "Water the plants",
            Optional.of(new Due(2024, 2, 29, 9, 30)),
            true,
            Optional.of(300.0),
            5,
            "Home",
            Optional.of(BLUE),
            Optional.of("Cloud"),
            Optional.of("Not the cactus"),
            Optional.of("https://example.org/walk")),
        found);
    assertEquals("FoundReminder[]", found.toString());
    assertEquals(Map.of(), reader.unanswered());
  }

  @Test
  void aReminderMayHaveNothing() {
    for (EventKitNames row :
        List.of(
            EventKitNames.REMINDER_TITLE,
            EventKitNames.REMINDER_CALENDAR,
            EventKitNames.REMINDER_NOTES,
            EventKitNames.REMINDER_ADDRESS,
            EventKitNames.REMINDER_DUE,
            EventKitNames.REMINDER_DONE_AT)) {
      reminder.with(row, null);
    }
    reminder.with(EventKitNames.REMINDER_DONE, false).with(EventKitNames.REMINDER_PRIORITY, 0L);
    assertEquals(NOTHING, reader.reminder(reminder));
    assertEquals(Map.of(), reader.unanswered());
  }

  private static final FoundReminder NOTHING =
      new FoundReminder(
          "",
          Optional.empty(),
          false,
          Optional.empty(),
          0,
          "",
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.empty());

  @Test
  void aReminderThatAnswersNothingIsEmptyAndCounted() {
    assertEquals(NOTHING, reader.reminder(new Thing("other reminder")));
    assertEquals(
        List.of(500, 501, 502, 503, 504, 505, 506, 507), List.copyOf(reader.unanswered().keySet()));
  }

  /** What is not answered is as what the system leaves undefined. */
  @Test
  void aPartOfADateMayNotBeAnswered() {
    parts.without(EventKitNames.PARTS_HOUR).with(EventKitNames.PARTS_MINUTE, Long.MAX_VALUE);
    assertEquals(
        Optional.of(new Due(2024, 2, 29, Due.UNDEFINED, Due.UNDEFINED)),
        reader.reminder(reminder).due());
    assertEquals(Map.of(663, 1L), reader.unanswered());
  }

  @Test
  void theCalendarsAreReadInTheirOrder() {
    Thing plain =
        new Thing("calendar")
            .with(EventKitNames.CALENDAR_TITLE, "Work")
            .with(EventKitNames.CALENDAR_COLOR, null)
            .with(EventKitNames.CALENDAR_SOURCE, null);
    List<FoundCalendar> calendars = reader.calendars(array(calendar, plain));
    assertEquals(
        List.of(
            new FoundCalendar("Home", Optional.of(BLUE), Optional.of("Cloud")),
            new FoundCalendar("Work", Optional.empty(), Optional.empty())),
        calendars);
    assertFalse(calendars.toString().contains("Home") || calendars.toString().contains("Cloud"));
    assertEquals(0, messages.pools);
    assertEquals(1, messages.deepest);
  }

  @Test
  void anArrayMayBeNilOrSilent() {
    assertEquals(List.of(), reader.calendars(NIL));
    assertEquals(Map.of(), reader.unanswered());
    assertEquals(List.of(), reader.calendars(array(NIL)));
    assertEquals(List.of(), reader.calendars(new Thing("set")));
    assertEquals(Map.of(600, 1L, 601, 1L), reader.unanswered());
  }
}
