package orgami.app.platform;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BOOLEAN;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * EventKit, by the Foreign Function and Memory API (DEC-033, DEC-040). Making one calls nothing:
 * the framework is loaded when EventKit is first asked for something.
 *
 * <p>No test runs this class nor those that it uses: the calendar would be that of whoever runs
 * them.
 */
@SuppressWarnings("restricted")
final class MacEventKit implements EventKit {
  /** {@code EKEntityTypeEvent}. */
  private static final long EVENTS = 0;

  private static final String CHANGED = "changed:";

  /** {@code BLOCK_IS_GLOBAL | BLOCK_HAS_SIGNATURE}. */
  private static final int GLOBAL_BLOCK = 1 << 28 | 1 << 30;

  private static final MemoryLayout BLOCK =
      MemoryLayout.structLayout(ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS);
  private static final MemoryLayout BLOCK_DESCRIPTOR =
      MemoryLayout.structLayout(JAVA_LONG, JAVA_LONG, ADDRESS);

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

  /** Null until EventKit is needed. */
  private Parts parts;

  /** An {@code EKEventStore}; nil without one. */
  private MemorySegment store = MacRuntime.NIL;

  private boolean observing;

  /** What to tell of a change; null while nothing is watched. */
  private volatile Runnable action;

  private Thread listener;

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
        "OrgamiCalendarObserver",
        CHANGED,
        MacRuntime.stub(
            MethodHandles.dropArguments(
                changed.signalling(),
                0,
                MemorySegment.class,
                MemorySegment.class,
                MemorySegment.class),
            FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS)));
  }

  /**
   * Makes a {@code void (^)(BOOL granted, NSError *error)}, laid out as the compiler does for one
   * that captures nothing (the block ABI of clang). It is never copied nor freed.
   */
  private static MemorySegment newBlock(MacSemaphore changed, MacSemaphore answered) {
    MethodHandle signals = MethodHandles.foldArguments(changed.signalling(), answered.signalling());
    MemorySegment invoke =
        MacRuntime.stub(
            MethodHandles.dropArguments(
                signals, 0, MemorySegment.class, boolean.class, MemorySegment.class),
            FunctionDescriptor.ofVoid(ADDRESS, JAVA_BOOLEAN, ADDRESS));
    Arena arena = Arena.global();
    MemorySegment descriptor = arena.allocate(BLOCK_DESCRIPTOR);
    descriptor.set(JAVA_LONG, 0, 0);
    descriptor.set(JAVA_LONG, 8, BLOCK.byteSize());
    descriptor.set(ADDRESS, 16, arena.allocateFrom("v20@?0B8@\"NSError\"12"));
    MemorySegment block = arena.allocate(BLOCK);
    block.set(ADDRESS, 0, MacRuntime.systemSymbol("_NSConcreteGlobalBlock"));
    block.set(JAVA_INT, 8, GLOBAL_BLOCK);
    block.set(JAVA_INT, 12, 0);
    block.set(ADDRESS, 16, invoke);
    block.set(ADDRESS, 24, descriptor);
    return block;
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

  // --- What is asked of the system -------------------------------------------

  @Override
  public Optional<String> info(String key) {
    return MacRuntime.inPool(() -> {
      MemorySegment bundle =
          MacRuntime.present(
              MacRuntime.send(MacRuntime.classNamed("NSBundle"), "mainBundle"), "a bundle");
      return text(MacRuntime.send(bundle, "objectForInfoDictionaryKey:", MacRuntime.string(key)));
    });
  }

  @Override
  public long status() {
    parts();
    return MacRuntime.inPool(() ->
        MacRuntime.number(
            MacRuntime.classNamed("EKEventStore"), "authorizationStatusForEntityType:", EVENTS));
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
            "addObserver:selector:name:object:",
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
        MacRuntime.send(MacRuntime.classNamed("NSNotificationCenter"), "defaultCenter"),
        "a center");
  }

  private MemorySegment store() {
    if (MacRuntime.isNil(store)) {
      store =
          MacRuntime.present(
              MacRuntime.send(MacRuntime.classNamed("EKEventStore"), "new"), "a store");
    }
    return store;
  }

  @Override
  public void ask(Duration limit) {
    Parts made = parts();
    // That of a question that was answered after its time.
    made.answered().drain();
    MacRuntime.inPool(() -> {
      String fullAccess = "requestFullAccessToEventsWithCompletion:";
      if (MacRuntime.answers(store(), fullAccess)) {
        MacRuntime.run(store(), fullAccess, made.completion());
      } else {
        MacRuntime.run(store(), "requestAccessToEntityType:completion:", EVENTS, made.completion());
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
  public void read(Instant start, Instant end, Consumer<Found> consumer) {
    parts();
    MacRuntime.inPool(() -> {
      MemorySegment predicate =
          MacRuntime.present(
              MacRuntime.send(
                  store(),
                  "predicateForEventsWithStartDate:endDate:calendars:",
                  date(start),
                  date(end),
                  MacRuntime.NIL),
              "a predicate");
      MemorySegment events = MacRuntime.send(store(), "eventsMatchingPredicate:", predicate);
      long count = MacRuntime.isNil(events) ? 0 : MacRuntime.number(events, "count");
      for (long i = 0; i < count; i++) {
        long index = i;
        // One pool for each: there may be thousands.
        MacRuntime.inPool(() -> found(MacRuntime.send(events, "objectAtIndex:", index)))
            .ifPresent(consumer);
      }
      return null;
    });
  }

  /** Reads an event; nothing for one that says no time. */
  private static Optional<Found> found(MemorySegment event) {
    MemorySegment start = MacRuntime.send(event, "startDate");
    if (MacRuntime.isNil(start)) {
      return Optional.empty();
    }
    MemorySegment end = MacRuntime.send(event, "endDate");
    MemorySegment calendar = MacRuntime.send(event, "calendar");
    boolean hasCalendar = !MacRuntime.isNil(calendar);
    return Optional.of(
        new Found(
            text(MacRuntime.send(event, "title")).orElse(""),
            seconds(start),
            seconds(MacRuntime.isNil(end) ? start : end),
            MacRuntime.flag(event, "isAllDay"),
            hasCalendar ? text(MacRuntime.send(calendar, "title")).orElse("") : "",
            hasCalendar ? color(MacRuntime.send(calendar, "color")) : Optional.empty(),
            text(MacRuntime.send(event, "location"))));
  }

  private static MemorySegment date(Instant instant) {
    return MacRuntime.present(
        MacRuntime.send(
            MacRuntime.classNamed("NSDate"),
            "dateWithTimeIntervalSince1970:",
            (double) instant.getEpochSecond()),
        "a date");
  }

  private static double seconds(MemorySegment date) {
    return MacRuntime.decimal(date, "timeIntervalSince1970");
  }

  /** The parts of a colour can only be asked for once it is one of this space. */
  private static Optional<Rgb> color(MemorySegment color) {
    if (MacRuntime.isNil(color)) {
      return Optional.empty();
    }
    MemorySegment space =
        MacRuntime.present(
            MacRuntime.send(MacRuntime.classNamed("NSColorSpace"), "sRGBColorSpace"), "a space");
    MemorySegment converted = MacRuntime.send(color, "colorUsingColorSpace:", space);
    return MacRuntime.isNil(converted)
        ? Optional.empty()
        : Optional.of(
            new Rgb(
                MacRuntime.decimal(converted, "redComponent"),
                MacRuntime.decimal(converted, "greenComponent"),
                MacRuntime.decimal(converted, "blueComponent")));
  }

  /** Returns an {@code NSString} in Java; nothing for nil and for what cannot be written. */
  private static Optional<String> text(MemorySegment string) {
    if (MacRuntime.isNil(string)) {
      return Optional.empty();
    }
    MemorySegment characters = MacRuntime.send(string, "UTF8String");
    return MacRuntime.isNil(characters)
        ? Optional.empty()
        : Optional.of(characters.reinterpret(Long.MAX_VALUE).getString(0));
  }

  @Override
  public void close() {
    action = null;
    try {
      if (observing) {
        observing = false;
        MacRuntime.inPool(() -> {
          MacRuntime.run(center(), "removeObserver:", parts.observer());
          return null;
        });
      }
    } finally {
      releaseStore();
    }
  }
}
