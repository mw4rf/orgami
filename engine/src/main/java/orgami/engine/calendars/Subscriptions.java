package orgami.engine.calendars;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import orgami.engine.calendars.CalendarCopies.About;
import orgami.engine.calendars.CalendarCopies.Copy;
import orgami.engine.calendars.Fetch.Answer;
import orgami.engine.calendars.Fetch.Answer.Failed;
import orgami.engine.calendars.Fetch.Answer.Fresh;
import orgami.engine.calendars.Fetch.Answer.NotChanged;
import orgami.engine.calendars.SubscriptionState.Counts;
import orgami.engine.ical.ReadCalendar;
import orgami.engine.preferences.CalendarSubscription;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.Scheduler;

/**
 * The calendars that are published at the addresses of the preferences ({@code
 * calendar.subscription}): for each, what was read last and how it stands.
 *
 * <p>An address is asked when its last success is older than the preferences allow, then at that
 * rhythm, and at each {@link #refresh}. After a failure it is asked again 1, 5, 15, then always 60
 * minutes later; what was read last stays. Each address is waited for on a thread of its own, so
 * none keeps another waiting.
 *
 * <p>What was read last is kept in the directory of the application ({@link CalendarCopies}) and is
 * there at the next start before anything is fetched. In a dry run that directory is read and never
 * changed: what is fetched stays in memory, until the dry run ends.
 *
 * <p>For any number of threads.
 */
public final class Subscriptions implements AutoCloseable {
  private static final Log LOG = Log.of(Subscriptions.class);

  /**
   * A calendar that was read.
   *
   * @param zone the one it was read for
   */
  private record Held(ReadCalendar calendar, boolean ownExport, ZoneId zone, About about) {}

  /** What failed last, and since when it does. */
  private record Failure(Instant since, Failed last) {}

  /** An address of the preferences. Guarded by {@link #lock}. */
  private static final class Entry {
    final Address address;
    CalendarSubscription wanted;
    Schedule schedule = Schedule.from(Optional.empty());
    Optional<Held> held = Optional.empty();
    Optional<Failure> failure = Optional.empty();

    /** Whether the copy on the disk is behind, and the bytes that it lacks, if it lacks any. */
    boolean unsaved;

    Optional<byte[]> unsavedBytes = Optional.empty();

    Entry(Address address, CalendarSubscription wanted) {
      this.address = address;
      this.wanted = wanted;
    }

    Duration rhythm() {
      return Duration.ofMinutes(wanted.refreshMinutes());
    }

    /**
     * Without condition if there is nothing to keep, or if the user is in another time zone since:
     * the calendar is then to be read again, and its bytes are not in memory.
     */
    Fetch.Request request(ZoneId here) {
      return held.filter(calendar -> calendar.zone().equals(here))
          .map(calendar ->
              new Fetch.Request(
                  address, calendar.about().entityTag(), calendar.about().lastModified()))
          .orElseGet(() -> Fetch.Request.first(address));
    }

    void succeeded(Held now, Optional<byte[]> bytes) {
      schedule = schedule.succeeded(now.about().lastSuccess());
      held = Optional.of(now);
      failure = Optional.empty();
      unsaved = true;
      unsavedBytes = bytes.or(() -> unsavedBytes);
    }

    void failed(Failed answer, Instant now) {
      schedule = schedule.failed(now);
      failure = Optional.of(new Failure(failure.map(Failure::since).orElse(now), answer));
    }

    SubscribedCalendar shown() {
      Optional<ReadCalendar> calendar = held.map(Held::calendar);
      return new SubscribedCalendar(
          address.key(),
          wanted.name().or(() -> calendar.flatMap(ReadCalendar::name)).orElseGet(address::host),
          wanted.color().or(() -> calendar.flatMap(ReadCalendar::color)),
          state(),
          calendar,
          held.filter(Held::ownExport).isPresent());
    }

    private SubscriptionState state() {
      Optional<Instant> success = held.map(one -> one.about().lastSuccess());
      if (failure.isPresent()) {
        Instant since = failure.get().since();
        Failed last = failure.get().last();
        return last.kind() == Fetch.Kind.NOT_A_CALENDAR
            ? new SubscriptionState.NoCalendar(since, success)
            : new SubscriptionState.NotReached(since, last.kind(), last.statusClass(), success);
      }
      return held.<SubscriptionState>map(one ->
              new SubscriptionState.Read(one.about().lastSuccess(), Counts.of(one.calendar())))
          .orElseGet(SubscriptionState.NeverRead::new);
    }
  }

  /** What is to be fetched now. */
  private record Turn(Entry entry, Fetch.Request request) {}

  private final Fetch fetch;
  private final CalendarCopies copies;
  private final Supplier<ZoneId> zone;
  private final InstantSource clock;
  private final Executor fetches;
  private final Scheduler timer;
  private final Runnable end;

  private volatile Runnable onChange = () -> {};
  private volatile List<SubscribedCalendar> calendars = List.of();

  /** Held while the directory is read or changed. Taken before {@link #lock}, never after it. */
  private final Object disk = new Object();

  /** Guards the fields below, and is never held during anything that waits. */
  private final Object lock = new Object();

  private Map<Address, Entry> entries = Map.of();
  private boolean dryRun = true;
  private int unreadable;
  private Runnable giveUpLook = () -> {};
  private boolean closed;

  /**
   * Nothing is read or fetched before {@link #update}.
   *
   * @param fetch stays the caller's to close, after this
   * @param dataDirectory that of the application, an absolute path
   * @param zone that of the user, asked each time a calendar is read
   */
  public Subscriptions(Fetch fetch, Path dataDirectory, Supplier<ZoneId> zone) {
    this(
        fetch,
        dataDirectory,
        zone,
        InstantSource.system(),
        Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("orgami-subscription-", 0).factory()),
        Executors.newSingleThreadScheduledExecutor(
            work -> Thread.ofPlatform().daemon().name("orgami-subscriptions").unstarted(work)));
  }

  private Subscriptions(
      Fetch fetch,
      Path dataDirectory,
      Supplier<ZoneId> zone,
      InstantSource clock,
      ExecutorService fetches,
      ScheduledExecutorService timer) {
    this(
        fetch,
        dataDirectory,
        zone,
        clock,
        fetches,
        Scheduler.on(timer),
        () -> {
          timer.shutdownNow();
          fetches.shutdownNow();
        });
  }

  /**
   * @param fetches runs each fetch; may run it at once
   * @param timer calls back when it is time to look again
   * @param end stops both, without waiting
   */
  Subscriptions(
      Fetch fetch,
      Path dataDirectory,
      Supplier<ZoneId> zone,
      InstantSource clock,
      Executor fetches,
      Scheduler timer,
      Runnable end) {
    this.fetch = fetch;
    this.copies = new CalendarCopies(dataDirectory);
    this.zone = zone;
    this.clock = clock;
    this.fetches = fetches;
    this.timer = timer;
    this.end = end;
  }

  /**
   * Sets what is told, on any thread, after {@link #calendars} has changed. It should return soon:
   * the copy of what has just been read is written after it.
   */
  public void setOnChange(Runnable action) {
    onChange = action;
  }

  /**
   * Follows the preferences. When this returns, {@link #calendars} has the copies of the addresses
   * that are new, and the files of those that are gone are removed. Nothing is waited for from the
   * network. An address that was there keeps its calendar and its schedule.
   *
   * <p>Reads and writes files: not for the thread of the interface. Not to be called with what
   * stands in for preferences that are not valid, or the copies of the real ones are lost.
   *
   * @param wanted in the order in which they are to be shown. What {@link Address#read} refuses is
   *     left out, and so is an address that is there already
   * @param dryRun {@code safety.dry_run} of the same preferences: no file is written or removed
   */
  public void update(List<CalendarSubscription> wanted, boolean dryRun) {
    boolean changed;
    List<Entry> behind;
    synchronized (disk) {
      Map<Address, CalendarSubscription> addresses = addresses(wanted);
      Map<Address, Entry> before;
      synchronized (lock) {
        if (closed) {
          return;
        }
        // Nobody else replaces it while the disk is held.
        before = entries;
      }
      Map<Address, Entry> after = new LinkedHashMap<>();
      addresses.forEach((address, subscription) -> {
        Entry entry = before.get(address);
        if (entry == null) {
          entry = new Entry(address, subscription);
          load(entry);
        }
        after.put(address, entry);
      });
      synchronized (lock) {
        if (closed) {
          return;
        }
        addresses.forEach((address, subscription) -> after.get(address).wanted = subscription);
        entries = after;
        this.dryRun = dryRun;
        behind = List.copyOf(after.values());
        changed = publish();
      }
      if (!dryRun) {
        copies.keepOnly(
            after.keySet().stream().map(Address::key).collect(Collectors.toUnmodifiableSet()));
      }
    }
    // Of what was fetched in a dry run that is over.
    behind.forEach(this::save);
    if (changed) {
      tell();
    }
    look();
  }

  private static Map<Address, CalendarSubscription> addresses(List<CalendarSubscription> wanted) {
    Map<Address, CalendarSubscription> addresses = new LinkedHashMap<>();
    for (CalendarSubscription one : wanted) {
      switch (Address.read(one.url(), one.allowHttp())) {
        case Address.Reading.Accepted(Address address) -> addresses.putIfAbsent(address, one);
        case Address.Reading.Refused(Address.Refusal reason) ->
            LOG.warning("A subscription was left out: {0}", LogValue.code(reason));
      }
    }
    return addresses;
  }

  /** Gives an entry that nobody else has yet the copy of an earlier run. */
  private void load(Entry entry) {
    ZoneId here = zone.get();
    try {
      Optional<Copy> copy = copies.read(entry.address);
      if (copy.isEmpty()) {
        return;
      }
      entry.held = held(entry.address, copy.get().bytes(), here, copy.get().about());
      entry.schedule = Schedule.from(entry.held.map(one -> one.about().lastSuccess()));
      if (entry.held.isPresent()) {
        return;
      }
      LOG.warning("calendar {0}: the copy is no calendar", entry.address.forLog());
    } catch (IOException e) {
      LOG.warning(
          "calendar {0}: the copy was not read: {1}", entry.address.forLog(), LogValue.type(e));
    }
    synchronized (lock) {
      unreadable++;
    }
  }

  private static Optional<Held> held(Address address, byte[] bytes, ZoneId zone, About about) {
    try {
      return ReadCalendar.of(bytes, zone)
          .map(calendar -> new Held(calendar, ReadCalendar.isOwnExport(bytes), zone, about));
    } catch (RuntimeException e) {
      // A defect of the reader costs this calendar, and not the schedule of all.
      LOG.error("calendar {0}: {1}", address.forLog(), LogValue.trace(e));
      return Optional.empty();
    }
  }

  /** The subscriptions in the order of the preferences. Returns at once. */
  public List<SubscribedCalendar> calendars() {
    return calendars;
  }

  /**
   * How many copies of an earlier run were there and could not be read, since this was made. Such a
   * copy counts as none, and is replaced by the next answer.
   */
  public int unreadableCopies() {
    synchronized (lock) {
      return unreadable;
    }
  }

  /**
   * Asks every address now, whatever its rhythm and however it failed before, except those whose
   * answer is waited for already. Returns at once.
   */
  public void refresh() {
    synchronized (lock) {
      entries.values().forEach(entry -> entry.schedule = entry.schedule.ask());
    }
    look();
  }

  /**
   * Returns the keys of the addresses that were asked and have not answered yet ({@link
   * SubscribedCalendar#key}). After {@link #refresh} that is each of them, until it answers or
   * fails: a second failure of the same kind is no change, and is seen here only. Returns at once.
   */
  public Set<String> awaited() {
    synchronized (lock) {
      return entries.values().stream()
          .filter(entry -> entry.schedule.underWay())
          .map(entry -> entry.address.key())
          .collect(Collectors.toUnmodifiableSet());
    }
  }

  /** Begins what is due, and has itself called again when something else will be. */
  private void look() {
    List<Turn> due = new ArrayList<>();
    synchronized (lock) {
      if (closed) {
        return;
      }
      giveUpLook.run();
      giveUpLook = () -> {};
      Instant now = clock.instant();
      ZoneId here = zone.get();
      Optional<Instant> soonest = Optional.empty();
      for (Entry entry : entries.values()) {
        Optional<Instant> next = entry.schedule.next(now, entry.rhythm());
        if (next.isEmpty()) {
          continue;
        }
        if (next.get().isAfter(now)) {
          soonest = soonest.filter(one -> one.isBefore(next.get())).or(() -> next);
        } else {
          entry.schedule = entry.schedule.begun();
          due.add(new Turn(entry, entry.request(here)));
        }
      }
      if (soonest.isPresent()) {
        giveUpLook = timer.schedule(this::look, Duration.between(now, soonest.get()));
      }
    }
    for (Turn turn : due) {
      try {
        fetches.execute(() -> take(turn));
      } catch (RejectedExecutionException e) {
        // Closed meanwhile.
        return;
      }
    }
  }

  private void take(Turn turn) {
    Entry entry = turn.entry();
    ZoneId here = zone.get();
    Answer answer = ask(turn.request());
    Instant now = clock.instant();
    Optional<Held> read =
        answer instanceof Fresh(byte[] bytes, Optional<String> tag, Optional<String> modified)
            ? held(entry.address, bytes, here, new About(tag, modified, now))
            : Optional.empty();
    boolean changed;
    synchronized (lock) {
      if (closed || entries.get(entry.address) != entry) {
        return;
      }
      switch (answer) {
        case Fresh fresh when read.isPresent() ->
            entry.succeeded(read.get(), Optional.of(fresh.bytes()));
        case NotChanged _ when entry.held.isPresent() -> {
          Held held = entry.held.get();
          entry.succeeded(
              new Held(held.calendar(), held.ownExport(), held.zone(), held.about().at(now)),
              Optional.empty());
        }
        case Failed failed -> entry.failed(failed, now);
        case Fresh _, NotChanged _ -> entry.failed(Failed.of(Fetch.Kind.NOT_A_CALENDAR), now);
      }
      changed = publish();
    }
    if (changed) {
      tell();
    }
    save(entry);
    look();
  }

  private Answer ask(Fetch.Request request) {
    try {
      return fetch.fetch(request);
    } catch (RuntimeException e) {
      LOG.error("calendar {0}: {1}", request.address().forLog(), LogValue.trace(e));
      return Failed.of(Fetch.Kind.NO_NETWORK);
    }
  }

  /** Brings the copy of an address up to date. If that fails, the next success tries again. */
  private void save(Entry entry) {
    synchronized (disk) {
      About about;
      Optional<byte[]> bytes;
      synchronized (lock) {
        if (closed || dryRun || !entry.unsaved || entries.get(entry.address) != entry) {
          return;
        }
        about = entry.held.orElseThrow().about();
        bytes = entry.unsavedBytes;
      }
      try {
        copies.write(entry.address, bytes, about);
      } catch (IOException | RuntimeException e) {
        LOG.warning(
            "calendar {0}: the copy was not written: {1}",
            entry.address.forLog(), LogValue.type(e));
        return;
      }
      synchronized (lock) {
        // Unless another answer came meanwhile.
        if (entry.held.orElseThrow().about() == about) {
          entry.unsaved = false;
          entry.unsavedBytes = Optional.empty();
        }
      }
    }
  }

  /** Returns whether anything is other than before. With {@link #lock} held. */
  private boolean publish() {
    List<SubscribedCalendar> now = entries.values().stream().map(Entry::shown).toList();
    boolean changed = !now.equals(calendars);
    calendars = now;
    return changed;
  }

  private void tell() {
    try {
      onChange.run();
    } catch (RuntimeException e) {
      LOG.error("A change of the calendars was not taken: {0}", LogValue.trace(e));
    }
  }

  /**
   * Stops everything, and does not wait for it. What is under way is given up, and its answer
   * changes nothing. May be called twice.
   */
  @Override
  public void close() {
    synchronized (lock) {
      closed = true;
      giveUpLook.run();
      giveUpLook = () -> {};
    }
    end.run();
  }
}
