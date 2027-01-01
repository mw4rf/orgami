package orgami.app.platform;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.HttpFetch;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.engine.calendars.Subscriptions;
import orgami.engine.preferences.CalendarSubscription;

/**
 * The calendars that are published at the addresses of the preferences ({@code
 * calendar.subscription}), on every system (DEC-052). They are only read.
 *
 * <p>{@link #update} says which, before {@link #open}. Nothing here waits for the network: what was
 * read last is there, and a change is told ({@link #setOnChange}). After {@link #close}, {@link
 * #update} and {@link #open} begin again.
 *
 * <p>A subscription that gives the export of orgami has no event, no reminder and no calendar here,
 * as they are the entries of the user; {@link SubscribedCalendar#ownExport} tells it.
 */
public final class AddressCalendar implements PlainCalendar {
  /**
   * What reads the addresses until this is closed.
   *
   * @param closeFetch closes what the subscriptions fetch with; run after they are closed
   */
  public record Reader(Subscriptions subscriptions, Runnable closeFetch) {
    public Reader {
      Objects.requireNonNull(subscriptions);
      Objects.requireNonNull(closeFetch);
    }
  }

  private final Supplier<Reader> readers;

  private volatile Runnable onChange = () -> {};

  /** Null while it is closed. Changed with the lock of this object. */
  private volatile Reader reader;

  /**
   * @param readers makes another one each time: what is closed stays so
   */
  public AddressCalendar(Supplier<Reader> readers) {
    this.readers = readers;
  }

  /**
   * Returns the one of the application, which reaches the network; not before {@link #update}.
   *
   * @param dataDirectory where the copies are kept, an absolute path
   * @param zone that of the user, asked each time
   */
  public static AddressCalendar of(Path dataDirectory, Supplier<ZoneId> zone) {
    String agent = agent(SystemVersions.current().application());
    return new AddressCalendar(() -> {
      HttpFetch fetch = new HttpFetch(agent);
      return new Reader(new Subscriptions(fetch, dataDirectory, zone), fetch::close);
    });
  }

  /**
   * Returns one that never reaches the network: it has the copies of an earlier run, and every
   * address fails. For the checks of the application and for tests.
   *
   * @param dataDirectory where the copies are kept, an absolute path
   */
  public static AddressCalendar withoutNetwork(Path dataDirectory, Supplier<ZoneId> zone) {
    Fetch none = _ -> Fetch.Answer.Failed.of(Fetch.Kind.NO_NETWORK);
    return new AddressCalendar(
        () -> new Reader(new Subscriptions(none, dataDirectory, zone), () -> {}));
  }

  /**
   * Returns how orgami presents itself to a server, in the form that {@link HttpFetch} takes.
   *
   * @param version any text; what does not begin as a version is the one of a build
   */
  static String agent(String version) {
    String written = version.strip();
    return "orgami/"
        + (written.matches("(?s)[0-9].*") ? written.replaceAll("[^A-Za-z0-9.+_-]+", "-") : "dev");
  }

  /**
   * Follows the preferences. When this returns, what was read in an earlier run is there, and the
   * copies of the addresses that are gone are removed. To be called with an empty list too, or the
   * copy of the last address stays: this is then closed again.
   *
   * <p>Reads and writes files: never on the JavaFX Application Thread. Never with what stands in
   * for preferences that are not valid, or the copies of the real ones are lost.
   *
   * @param dryRun {@code safety.dry_run} of the same preferences: no file is written or removed
   */
  public void update(List<CalendarSubscription> wanted, boolean dryRun) {
    reader().subscriptions().update(wanted, dryRun);
    if (wanted.isEmpty()) {
      close();
    }
  }

  /** Asks every address now. Returns at once; on any thread. */
  public void refresh() {
    Reader now = reader;
    if (now != null) {
      now.subscriptions().refresh();
    }
  }

  /**
   * Returns how each subscription stands, in the order of the preferences; none while this is
   * closed. Returns at once; on any thread.
   */
  public List<SubscribedCalendar> subscriptions() {
    Reader now = reader;
    return now == null ? List.of() : now.subscriptions().calendars();
  }

  /**
   * Returns the keys of the subscriptions that were asked and have not answered yet ({@link
   * SubscribedCalendar#key}). Returns at once; on any thread.
   */
  public Set<String> awaited() {
    Reader now = reader;
    return now == null ? Set.of() : now.subscriptions().awaited();
  }

  /** Returns how many copies of an earlier run could not be read; 0 while this is closed. */
  public int unreadableCopies() {
    Reader now = reader;
    return now == null ? 0 : now.subscriptions().unreadableCopies();
  }

  private synchronized Reader reader() {
    if (reader == null) {
      Reader made = readers.get();
      made.subscriptions().setOnChange(() -> changed(made));
      reader = made;
    }
    return reader;
  }

  private synchronized void changed(Reader of) {
    if (reader == of) {
      onChange.run();
    }
  }

  // --- The calendar ------------------------------------------------------------

  /**
   * Fetches nothing, and nobody is asked for anything. An address that is not reached is no failure
   * of this: {@link #subscriptions} tells how each stands.
   */
  @Override
  public State open(boolean mayAsk) {
    return subscriptions().isEmpty() ? State.NOT_AVAILABLE : State.ALLOWED;
  }

  @Override
  public List<SystemEvent> events(LocalDate first, LocalDate last) {
    return ShownCalendar.events(shown(), first, last);
  }

  @Override
  public List<SystemReminder> reminders(LocalDate doneSince) {
    return ShownCalendar.reminders(shown(), doneSince);
  }

  /** One that was never read is there as a calendar of events. */
  @Override
  public List<CalendarInfo> calendars() {
    return ShownCalendar.infos(shown());
  }

  /**
   * A subscription with its calendars here: one for each kind of what it has.
   *
   * @param calendars equal to those that {@link #calendars} gives for it
   */
  public record Listed(SubscribedCalendar subscription, List<CalendarInfo> calendars) {
    public Listed {
      calendars = List.copyOf(calendars);
    }
  }

  /**
   * Tells which calendars are those of which subscription: a name does not, as two may have the
   * same. Together and in this order they are what {@link #calendars} gives when the subscriptions
   * stand so. The export of orgami has none, and is left out.
   *
   * @param all all of them, as {@link #subscriptions} has given them
   */
  public static List<Listed> listed(List<SubscribedCalendar> all) {
    List<SubscribedCalendar> some = all.stream().filter(one -> !one.ownExport()).toList();
    List<ShownCalendar> shown = shown(some);
    return IntStream.range(0, some.size())
        .mapToObj(i -> new Listed(some.get(i), ShownCalendar.infos(List.of(shown.get(i)))))
        .toList();
  }

  private List<ShownCalendar> shown() {
    return shown(subscriptions());
  }

  private static List<ShownCalendar> shown(List<SubscribedCalendar> all) {
    return ShownCalendar.colored(
        all.stream()
            .filter(one -> !one.ownExport())
            .map(one ->
                new ShownCalendar(
                    one.name(),
                    one.color().flatMap(ShownCalendar::color),
                    Origin.SUBSCRIPTION,
                    one.calendar().stream().toList()))
            .toList());
  }

  @Override
  public void setOnChange(Runnable action) {
    onChange = action;
  }

  @Override
  public void close() {
    Reader last;
    synchronized (this) {
      last = reader;
      reader = null;
    }
    if (last != null) {
      last.subscriptions().close();
      last.closeFetch().run();
    }
  }
}
