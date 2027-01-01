package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * EventKit, by the Foreign Function and Memory API (DEC-033, DEC-040). Making one calls nothing:
 * the framework is loaded when EventKit is first asked for something.
 *
 * <p>It sends nothing that is not a row of {@link EventKitNames}, and {@link EventKitReader} asks
 * each object that is read before it is sent one.
 *
 * <p>Each one has a store, an observer, semaphores and a thread of its own, so that the events and
 * the reminders, which have one each, never wait for one another nor take each other's answers.
 *
 * <p>No test runs this class nor those that it uses: the calendar would be that of whoever runs
 * them. The one exception reads no calendar, makes no store and is only run when it is asked for:
 * {@link #missingWithoutStore} and {@link #status}, by {@code EventKitNamesOnThisSystemTest}.
 */
@SuppressWarnings("restricted")
final class MacEventKit implements EventKit {
  /** A selector of the observer below, which is made here. */
  private static final String CHANGED = "changed:";

  /** The system refuses a second class of one name: each observer has a class of its own. */
  private static final AtomicInteger OBSERVERS = new AtomicInteger();

  /**
   * What is made once and stays: native code may call it at any time.
   *
   * @param framework EventKit
   * @param changed signalled at a change, and at an answer of the user
   * @param answered signalled at an answer of the user
   * @param observer told of changes
   * @param completion the block that is told of the answer
   */
  private record Parts(
      SymbolLookup framework,
      MacSemaphore changed,
      MacSemaphore answered,
      MemorySegment observer,
      MemorySegment completion) {
    static Parts make() {
      SymbolLookup framework = MacRuntime.framework("EventKit");
      MacSemaphore changed = new MacSemaphore();
      MacSemaphore answered = new MacSemaphore();
      return new Parts(
          framework, changed, answered, newObserver(changed), newBlock(changed, answered));
    }
  }

  /**
   * Where the reminders of one request come, for one request at a time ({@link LateAnswers}).
   *
   * @param completion the block that is given them; it keeps the array alive in the slot
   */
  private record Fetch(MacSlot reminders, MemorySegment completion)
      implements LateAnswers.Slot<MemorySegment> {
    /** Makes a {@code void (^)(NSArray<EKReminder *> *reminders)}, which the system may call. */
    static Fetch make() {
      MacSlot reminders = new MacSlot();
      return new Fetch(
          reminders,
          MacBlocks.newBlock(
              // The first parameter is the block itself.
              MethodHandles.dropArguments(reminders.storing(), 0, MemorySegment.class),
              FunctionDescriptor.ofVoid(ADDRESS, ADDRESS),
              "v16@?0@\"NSArray\"8"));
    }

    @Override
    public Optional<MemorySegment> await(Duration limit) {
      return reminders.await(limit);
    }

    @Override
    public void release(MemorySegment array) {
      MacSlot.release(array);
    }
  }

  /** Null until EventKit is needed. */
  private Parts parts;

  /** An {@code EKEventStore}; nil without one. */
  private MemorySegment store = MacRuntime.NIL;

  private boolean observing;

  /** What to tell of a change; null while nothing is watched. */
  private volatile Runnable action;

  private Thread listener;

  private final EventKitReader<MemorySegment> reader = new EventKitReader<>(new Sender());

  private final LateAnswers<MemorySegment, Fetch> fetches = new LateAnswers<>(Fetch::make);

  private Parts parts() {
    if (parts == null) {
      parts = Parts.make();
    }
    return parts;
  }

  // --- What the system calls -------------------------------------------------

  // Both only signal, by handles put together without a Java method: see MacCallbacks.

  private static MemorySegment newObserver(MacSemaphore changed) {
    return MacRuntime.newReceiver(
        "OrgamiCalendarObserver" + OBSERVERS.incrementAndGet(),
        MacRuntime.Method.ofObject(
            CHANGED,
            MacRuntime.stub(
                MethodHandles.dropArguments(
                    changed.signalling(),
                    0,
                    MemorySegment.class,
                    MemorySegment.class,
                    MemorySegment.class),
                FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS))));
  }

  /** Makes a {@code void (^)(BOOL granted, NSError *error)}. */
  private static MemorySegment newBlock(MacSemaphore changed, MacSemaphore answered) {
    MethodHandle signals = MethodHandles.foldArguments(changed.signalling(), answered.signalling());
    return MacBlocks.newBlock(
        MethodHandles.dropArguments(
            signals, 0, MemorySegment.class, boolean.class, MemorySegment.class),
        FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN, ADDRESS),
        "v20@?0B8@\"NSError\"12");
  }

  /** Waits for changes, on a thread of its own that stays; many at once are told once. */
  private void listen(MacSemaphore changed) {
    while (true) {
      changed.await();
      changed.drain();
      Runnable told = action;
      if (told != null) {
        told.run();
      }
    }
  }

  // --- Messages --------------------------------------------------------------

  /** Returns the class that a row is sent to; fails without it. */
  private static MemorySegment owner(EventKitNames row) {
    return MacRuntime.classNamed(row.owner());
  }

  private static MemorySegment send(MemorySegment to, EventKitNames row) {
    return MacRuntime.send(to, row.selector());
  }

  private static MemorySegment send(MemorySegment to, EventKitNames row, MemorySegment a) {
    return MacRuntime.send(to, row.selector(), a);
  }

  private static MemorySegment send(MemorySegment to, EventKitNames row, long a) {
    return MacRuntime.send(to, row.selector(), a);
  }

  private static boolean answers(MemorySegment to, EventKitNames row) {
    return MacRuntime.answers(to, row.selector());
  }

  /** What the reader calls. It is given no nil object, but for {@link #isNil}. */
  private static final class Sender implements EventKitReader.Messages<MemorySegment> {
    @Override
    public boolean isNil(MemorySegment object) {
      return MacRuntime.isNil(object);
    }

    /** A class stays where it is as long as the process. */
    @Override
    public long kind(MemorySegment object) {
      return MacRuntime.classOf(object).address();
    }

    @Override
    public boolean answers(MemorySegment object, EventKitNames row) {
      return MacEventKit.answers(object, row);
    }

    @Override
    public MemorySegment owner(EventKitNames row) {
      return MacEventKit.owner(row);
    }

    @Override
    public MemorySegment object(MemorySegment to, EventKitNames row) {
      return send(to, row);
    }

    @Override
    public MemorySegment object(MemorySegment to, EventKitNames row, MemorySegment argument) {
      return send(to, row, argument);
    }

    @Override
    public MemorySegment object(MemorySegment to, EventKitNames row, long argument) {
      return send(to, row, argument);
    }

    @Override
    public long number(MemorySegment to, EventKitNames row) {
      return MacRuntime.number(to, row.selector());
    }

    @Override
    public double decimal(MemorySegment to, EventKitNames row) {
      return MacRuntime.decimal(to, row.selector());
    }

    @Override
    public boolean flag(MemorySegment to, EventKitNames row) {
      return MacRuntime.flag(to, row.selector());
    }

    @Override
    public Optional<String> text(MemorySegment string) {
      return MacRuntime.text(string);
    }

    @Override
    public void inPool(Runnable calls) {
      MacRuntime.inPool(() -> {
        calls.run();
        return null;
      });
    }
  }

  // --- What is asked of the system -------------------------------------------

  @Override
  public Optional<String> info(String key) {
    return MacRuntime.inPool(() -> {
      MemorySegment bundle =
          MacRuntime.present(
              send(owner(EventKitNames.BUNDLE_MAIN), EventKitNames.BUNDLE_MAIN), "a bundle");
      return MacRuntime.text(send(bundle, EventKitNames.BUNDLE_INFO, MacRuntime.string(key)));
    });
  }

  @Override
  public List<EventKitNames> missing() {
    List<EventKitNames> missing = missingWithoutStore();
    return missing.isEmpty() ? MacRuntime.inPool(MacEventKit::missingOfStore) : missing;
  }

  /** Returns the rows whose class is missing, else those of the class of the store; makes none. */
  List<EventKitNames> missingWithoutStore() {
    // The classes of the framework exist once it is loaded.
    parts();
    List<EventKitNames> missing = EventKitNames.ofMissingClasses(MacRuntime::hasClass);
    if (missing.isEmpty()) {
      missing =
          EventKitNames.missingOfStore(
              true, row -> MacRuntime.hasClassMethod(owner(row), row.selector()));
    }
    return missing;
  }

  /**
   * Asks a store of its own, which then goes: one that was made before the permission sees nothing.
   */
  private static List<EventKitNames> missingOfStore() {
    MemorySegment asked = newStore();
    try {
      return EventKitNames.missingOfStore(false, row -> answers(asked, row));
    } finally {
      MacRuntime.release(asked);
    }
  }

  @Override
  public Map<Integer, Long> unanswered() {
    return reader.unanswered();
  }

  @Override
  public long status(Entity entity) {
    parts();
    return MacRuntime.inPool(() ->
        MacRuntime.number(
            owner(EventKitNames.STORE_STATUS),
            EventKitNames.STORE_STATUS.selector(),
            entity.number()));
  }

  @Override
  public void watch(Runnable told) {
    Parts made = parts();
    action = told;
    if (listener == null) {
      listener =
          Thread.ofPlatform()
              .daemon()
              .name("orgami-calendar-changes")
              .start(() -> listen(made.changed()));
    }
    MacRuntime.inPool(() -> {
      store();
      if (!observing) {
        MemorySegment name =
            made.framework()
                .findOrThrow("EKEventStoreChangedNotification")
                .reinterpret(ADDRESS.byteSize())
                .get(ADDRESS, 0);
        MacRuntime.run(
            center(),
            EventKitNames.CENTER_OBSERVE.selector(),
            made.observer(),
            MacRuntime.selector(CHANGED),
            MacRuntime.present(name, "a name"),
            MacRuntime.NIL);
        observing = true;
      }
      return null;
    });
  }

  private static MemorySegment center() {
    return MacRuntime.present(
        send(owner(EventKitNames.CENTER_DEFAULT), EventKitNames.CENTER_DEFAULT), "a center");
  }

  private MemorySegment store() {
    if (MacRuntime.isNil(store)) {
      store = newStore();
    }
    return store;
  }

  /** Returns a store that is the caller's to release. */
  private static MemorySegment newStore() {
    return MacRuntime.present(
        send(owner(EventKitNames.STORE_NEW), EventKitNames.STORE_NEW), "a store");
  }

  @Override
  public void ask(Entity entity, Duration limit) {
    Parts made = parts();
    // That of a question that was answered after its time.
    made.answered().drain();
    MacRuntime.inPool(() -> {
      EventKitNames full =
          switch (entity) {
            case EVENTS -> EventKitNames.STORE_ASK_EVENTS;
            case REMINDERS -> EventKitNames.STORE_ASK_REMINDERS;
          };
      if (answers(store(), full)) {
        MacRuntime.run(store(), full.selector(), made.completion());
      } else {
        MacRuntime.run(
            store(), EventKitNames.STORE_ASK.selector(), entity.number(), made.completion());
      }
      return null;
    });
    made.answered().await(limit);
  }

  @Override
  public void renew() {
    releaseStore();
    MacRuntime.inPool(this::store);
  }

  private void releaseStore() {
    if (!MacRuntime.isNil(store)) {
      MemorySegment gone = store;
      store = MacRuntime.NIL;
      MacRuntime.release(gone);
    }
  }

  @Override
  public List<FoundCalendar> calendars(Entity entity) {
    parts();
    return MacRuntime.inPool(
        () -> reader.calendars(send(store(), EventKitNames.STORE_CALENDARS, entity.number())));
  }

  @Override
  public void read(Instant start, Instant end, Consumer<Found> consumer) {
    parts();
    MacRuntime.inPool(() -> {
      MemorySegment predicate =
          MacRuntime.present(
              MacRuntime.send(
                  store(),
                  EventKitNames.STORE_EVENT_PREDICATE.selector(),
                  date(start),
                  date(end),
                  MacRuntime.NIL),
              "a predicate");
      reader.each(
          send(store(), EventKitNames.STORE_EVENTS, predicate),
          event -> reader.event(event).ifPresent(consumer));
      return null;
    });
  }

  @Override
  public void readReminders(Duration limit, Consumer<FoundReminder> consumer) {
    parts();
    // The pool stays until the end: the predicate and the request are in it.
    MacRuntime.inPool(() -> {
      // Without calendars: those of all.
      MemorySegment predicate =
          MacRuntime.present(
              send(store(), EventKitNames.STORE_REMINDER_PREDICATE, MacRuntime.NIL), "a predicate");
      MemorySegment reminders =
          fetches
              .ask(
                  limit,
                  fetch ->
                      MacRuntime.send(
                          store(),
                          EventKitNames.STORE_REMINDERS.selector(),
                          predicate,
                          fetch.completion()))
              .orElseThrow(() -> new IllegalStateException("no reminders in time"));
      // Nil is no empty list: the system could not read them.
      MacRuntime.present(reminders, "the reminders");
      try {
        reader.each(reminders, reminder -> consumer.accept(reader.reminder(reminder)));
      } finally {
        MacRuntime.release(reminders);
      }
      return null;
    });
  }

  private static MemorySegment date(Instant instant) {
    return MacRuntime.present(
        MacRuntime.send(
            owner(EventKitNames.DATE_OF),
            EventKitNames.DATE_OF.selector(),
            (double) instant.getEpochSecond()),
        "a date");
  }

  @Override
  public void close() {
    action = null;
    reader.forgetCounts();
    try {
      if (observing) {
        observing = false;
        MacRuntime.inPool(() -> {
          MacRuntime.run(center(), EventKitNames.CENTER_FORGET.selector(), parts.observer());
          return null;
        });
      }
    } finally {
      try {
        MacRuntime.inPool(() -> {
          fetches.releaseLate();
          return null;
        });
      } finally {
        releaseStore();
      }
    }
  }
}
