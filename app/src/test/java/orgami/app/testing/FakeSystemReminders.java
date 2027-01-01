package orgami.app.testing;

import java.io.IOException;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminders;
import orgami.app.work.Background;

/**
 * The reminders of the system for tests, as {@link FakeSystemCalendar} is its calendar. No test
 * ever meets the real ones. It writes down how it was used, and refuses the JavaFX Application
 * Thread.
 */
public final class FakeSystemReminders implements SystemReminders {
  /** What {@link #open} answers; {@code NOT_ASKED} becomes {@link #afterAsking} when it may ask. */
  public volatile State state = State.ALLOWED;

  /** What the user answers to the question of the system. */
  public volatile State afterAsking = State.ALLOWED;

  /** Whether reading fails, with a message that has a text it should not have. */
  public volatile boolean broken;

  /** What reading waits for, as with a system that takes its time. */
  public volatile CountDownLatch gate = new CountDownLatch(0);

  /** What the user waits for before answering the question of the system. */
  public volatile CountDownLatch question = new CountDownLatch(0);

  /** The number of the name that the system does not know, if it lacks one. */
  public volatile OptionalInt missing = OptionalInt.empty();

  /** How often each name was not known, by its number. */
  public volatile Map<Integer, Long> unanswered = Map.of();

  /** Whether the lists cannot be read, which gives none and is counted. */
  public volatile boolean unlisted;

  /** Names of the methods called, in order; {@code ask} when the user would have been asked. */
  public final List<String> calls = new CopyOnWriteArrayList<>();

  /** How often the lists were read: it is not in {@link #calls}. */
  public final AtomicInteger calendarReadings = new AtomicInteger();

  private final AtomicInteger failedReadings = new AtomicInteger();

  /** Told of each call before it is made: what is on disk then is what a death there leaves. */
  public volatile Consumer<String> before = _ -> {};

  private volatile List<SystemReminder> reminders = List.of();
  private volatile List<CalendarInfo> calendars = List.of();
  private volatile Runnable onChange = () -> {};

  /** Changes the reminders without telling. */
  public FakeSystemReminders with(SystemReminder... all) {
    reminders = List.of(all);
    return this;
  }

  /** Changes the lists without telling. */
  public FakeSystemReminders withCalendars(CalendarInfo... all) {
    calendars = List.of(all);
    return this;
  }

  /** Tells that something has changed, on a thread of its own as the system does. */
  public void change() {
    Thread.ofPlatform().start(onChange);
  }

  /** Returns how often it was opened. */
  public int opened() {
    return Collections.frequency(calls, "open");
  }

  /** Returns how often the user would have been asked. */
  public int asked() {
    return Collections.frequency(calls, "ask");
  }

  /** Returns how often the reminders were read, or should have been. */
  public int read() {
    return Collections.frequency(calls, "reminders");
  }

  @Override
  public State open(boolean mayAsk) {
    Background.requireBackground();
    before.accept("open");
    calls.add("open");
    if (state == State.NOT_ASKED && mayAsk) {
      calls.add("ask");
      try {
        question.await();
      } catch (InterruptedException e) {
        throw new IllegalStateException(e);
      }
      state = afterAsking;
    }
    return state;
  }

  @Override
  public List<SystemReminder> reminders(LocalDate doneSince) throws IOException {
    Background.requireBackground();
    before.accept("reminders");
    calls.add("reminders");
    try {
      gate.await();
    } catch (InterruptedException e) {
      throw new IOException(e);
    }
    if (broken) {
      throw new IOException("cannot read " + reminders.getFirst().title());
    }
    return reminders.stream()
        .filter(reminder -> !reminder.done() || reminder.isDoneSince(doneSince))
        .toList();
  }

  @Override
  public List<CalendarInfo> calendars() {
    Background.requireBackground();
    calendarReadings.incrementAndGet();
    if (unlisted) {
      failedReadings.incrementAndGet();
      return List.of();
    }
    return calendars;
  }

  @Override
  public OptionalInt missingName() {
    return missing;
  }

  @Override
  public Map<Integer, Long> unansweredNames() {
    return unanswered;
  }

  @Override
  public long failedCalendarReadings() {
    return failedReadings.get();
  }

  @Override
  public void setOnChange(Runnable action) {
    onChange = action;
  }

  @Override
  public void close() {
    Background.requireBackground();
    calls.add("close");
  }
}
