package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.platform.AddressCalendar.Reader;
import orgami.app.platform.CalendarInfo.Kind;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.SystemCalendar.State;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.Fetch.Answer;
import orgami.engine.calendars.Fetch.Answer.Failed;
import orgami.engine.calendars.Fetch.Answer.Fresh;
import orgami.engine.calendars.HttpFetch;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.engine.calendars.SubscriptionState;
import orgami.engine.calendars.Subscriptions;
import orgami.engine.ical.CalendarExport;
import orgami.engine.preferences.CalendarSubscription;
import orgami.store.Log;

/** The calendars of addresses, with a fetch that answers what a test says: no network. */
@Timeout(60)
class AddressCalendarTest {
  private static final LocalDate DAY = LocalDate.of(2024, 2, 29);
  private static final String TEAM = "team.test";
  private static final String CLUB = "club.test";

  /** One of these is in every address, and in every text of a calendar here. */
  private static final List<String> SECRETS = List.of("zqx", "Zqx", ".test", "https");

  @TempDir private Path data;

  private final List<String> logged = new CopyOnWriteArrayList<>();
  private final List<AddressCalendar> opened = new ArrayList<>();

  /** What each host answers. */
  private final Map<String, Answer> answers = new ConcurrentHashMap<>();

  private final AtomicInteger fetched = new AtomicInteger();
  private final AtomicInteger told = new AtomicInteger();
  private final AddressCalendar calendar = make(this::answer);

  @BeforeEach
  void listen() {
    Log.sendTo(Optional.of((_, _, message) -> logged.add(message)));
  }

  @AfterEach
  void nothingIsTold() {
    for (AddressCalendar one : opened) {
      assertTellsNothing(one.subscriptions().toString());
      assertTellsNothing(one.calendars().toString());
      assertTellsNothing(one.events(DAY, DAY).toString());
      assertTellsNothing(one.reminders(DAY).toString());
      assertTellsNothing(one.toString());
      one.close();
    }
    Log.sendTo(Optional.empty());
    logged.forEach(AddressCalendarTest::assertTellsNothing);
  }

  private static void assertTellsNothing(String text) {
    for (String secret : SECRETS) {
      assertFalse(text.contains(secret), "a secret is told");
    }
  }

  // --- The scene ---------------------------------------------------------------

  private AddressCalendar make(Fetch fetch) {
    AddressCalendar made =
        new AddressCalendar(() ->
            new Reader(new Subscriptions(fetch, data, () -> ZoneId.of("Europe/Paris")), () -> {}));
    made.setOnChange(told::incrementAndGet);
    opened.add(made);
    return made;
  }

  private Answer answer(Fetch.Request request) {
    fetched.incrementAndGet();
    return answers.get(request.address().host());
  }

  private static CalendarSubscription subscription(String host) {
    return subscription(host, Optional.empty(), Optional.empty());
  }

  private static CalendarSubscription subscription(
      String host, Optional<String> name, Optional<String> color) {
    return new CalendarSubscription("https://" + host + "/zqx.ics?key=zqx", name, color, 60, false);
  }

  private static Fresh fresh(String content) {
    return ofBytes("BEGIN:VCALENDAR\n" + content + "END:VCALENDAR\n");
  }

  private static Fresh ofBytes(String text) {
    return new Fresh(text.getBytes(StandardCharsets.UTF_8), Optional.empty(), Optional.empty());
  }

  private static String event(String title) {
    return "BEGIN:VEVENT\nDTSTART:20240229T093000Z\nDURATION:PT1H\nSUMMARY:"
        + title
        + "\nLOCATION:Zqx hall\nDESCRIPTION:Zqx notes\nURL:https://zqx.test\nEND:VEVENT\n";
  }

  private static String task(String lines) {
    return "BEGIN:VTODO\n" + lines + "\nEND:VTODO\n";
  }

  private static void await(BooleanSupplier condition) {
    try {
      for (int i = 0; !condition.getAsBoolean(); i++) {
        assertTrue(i < 2000, "nothing happened");
        Thread.sleep(10);
      }
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  /** Follows these, and waits until each has answered. */
  private void follow(CalendarSubscription... wanted) {
    calendar.update(List.of(wanted), true);
    await(() ->
        calendar.subscriptions().stream()
            .noneMatch(one -> one.state() instanceof SubscriptionState.NeverRead));
  }

  private List<String> titles(LocalDate first, LocalDate last) {
    return calendar.events(first, last).stream().map(SystemEvent::title).sorted().toList();
  }

  private static List<String> colors(AddressCalendar of) {
    return of.calendars().stream().map(one -> one.color().orElseThrow()).toList();
  }

  // --- Events and reminders ----------------------------------------------------

  @Test
  void anEventIsInItsDaysAndChangesWithTheAnswer() {
    answers.put(TEAM, fresh("X-WR-CALNAME:Zqx team\nCOLOR:Tomato\n" + event("Zqx one")));
    follow(subscription(TEAM));
    assertEquals(State.ALLOWED, calendar.open(true));
    assertEquals(
        List.of(
            SystemEvent.timed(
                    "Zqx one",
                    DAY.atTime(10, 30),
                    DAY.atTime(11, 30),
                    "Zqx team",
                    Optional.of("#ff6347"),
                    Optional.of("Zqx hall"))
                .withNotes(Optional.of("Zqx notes"))
                .withAddress(Optional.of("https://zqx.test"))),
        calendar.events(DAY, DAY));
    assertEquals(List.of(), titles(DAY.plusDays(1), DAY.plusDays(9)));
    assertEquals(
        List.of(
            new CalendarInfo(
                "Zqx team",
                Optional.empty(),
                Optional.of("#ff6347"),
                Kind.EVENTS,
                Origin.SUBSCRIPTION)),
        calendar.calendars());

    int before = told.get();
    answers.put(TEAM, fresh(event("Zqx one") + event("Zqx two")));
    calendar.refresh();
    await(() -> told.get() > before);
    assertEquals(List.of("Zqx one", "Zqx two"), titles(DAY, DAY));
  }

  @Test
  void theRemindersAreThoseToDoAndThoseDoneLately() {
    answers.put(
        TEAM,
        fresh(
            task("UID:1\nSUMMARY:Zqx to do\nDUE:20240301")
                + task("UID:2\nSUMMARY:Zqx done\nCOMPLETED:20240228T120000Z")
                + task("UID:3\nSUMMARY:Zqx before\nCOMPLETED:20240201T120000Z")));
    follow(subscription(TEAM, Optional.of("Zqx mine"), Optional.of("#123456")));
    Optional<String> color = Optional.of("#123456");
    assertEquals(
        List.of(
            SystemReminder.onDay("Zqx to do", DAY.plusDays(1), "Zqx mine").withColor(color),
            SystemReminder.undated("Zqx done", "Zqx mine")
                .withDone(Optional.of(DAY.minusDays(1)))
                .withColor(color)),
        calendar.reminders(DAY.minusDays(1)));
    assertEquals(
        List.of(Kind.REMINDERS), calendar.calendars().stream().map(CalendarInfo::kind).toList());
  }

  @Test
  void theNameAndTheColourOfTheSubscriptionComeFirst() {
    answers.put(
        TEAM,
        fresh("X-WR-CALNAME:Zqx theirs\nCOLOR:Tomato\n" + event("Zqx") + task("SUMMARY:Zqx")));
    follow(subscription(TEAM, Optional.of("Zqx mine"), Optional.of("#123456")));
    Optional<String> color = Optional.of("#123456");
    assertEquals(
        Stream.of(Kind.EVENTS, Kind.REMINDERS)
            .map(kind ->
                new CalendarInfo("Zqx mine", Optional.empty(), color, kind, Origin.SUBSCRIPTION))
            .toList(),
        calendar.calendars());
    assertEquals("Zqx mine", calendar.events(DAY, DAY).getFirst().calendar());
    assertEquals(color, calendar.events(DAY, DAY).getFirst().color());
  }

  @Test
  void twoWithoutAColourGetTwoAndTheSameAtTheNextStart() {
    List<CalendarSubscription> wanted = List.of(subscription(TEAM), subscription(CLUB));
    answers.put(TEAM, fresh("COLOR:Zqx\n" + event("Zqx")));
    answers.put(CLUB, fresh(event("Zqx")));
    calendar.update(wanted, false);
    await(() -> copies() == 2);
    List<String> before = colors(calendar);
    assertEquals(
        List.of(ShownCalendar.COLORS.getLast(), ShownCalendar.COLORS.reversed().get(1)), before);
    assertNotEquals(ShownCalendar.COLORS.getFirst(), before.getFirst(), "that of the first file");
    calendar.close();

    // Another run, without a network: the copies are there at once.
    AddressCalendar later = make(_ -> Failed.of(Fetch.Kind.NO_NETWORK));
    later.update(wanted, false);
    assertEquals(State.ALLOWED, later.open(false));
    assertEquals(before, colors(later));
    assertEquals(2, later.events(DAY, DAY).size());

    // Without an address, its copy goes too.
    later.update(List.of(), false);
    assertEquals(0, copies());
    assertEquals(List.of(), later.subscriptions());
    assertEquals(State.NOT_AVAILABLE, later.open(false));
  }

  /** How many copies are whole: what is said of the bytes is written last. */
  private long copies() {
    Path directory = data.resolve("calendars");
    if (!Files.isDirectory(directory)) {
      return 0;
    }
    try (Stream<Path> all = Files.list(directory)) {
      return all.filter(file -> file.toString().endsWith(".toml")).count();
    } catch (IOException e) {
      throw new AssertionError(e.getClass().getName());
    }
  }

  @Test
  void theExportOfOrgamiGivesNothingAndIsTold() {
    answers.put(
        TEAM,
        ofBytes(
            CalendarExport.MARKER
                + (event("Zqx") + task("SUMMARY:Zqx")).replace("\n", "\r\n")
                + "END:VCALENDAR\r\n"));
    answers.put(CLUB, fresh(event("Zqx club")));
    follow(subscription(TEAM), subscription(CLUB));
    assertEquals(List.of("Zqx club"), titles(DAY, DAY));
    assertEquals(List.of(), calendar.reminders(DAY));
    assertEquals(1, calendar.calendars().size());
    assertEquals(
        List.of(true, false),
        calendar.subscriptions().stream().map(SubscribedCalendar::ownExport).toList());
  }

  /** Two of one name and one colour are told apart by their place alone. */
  @Test
  void theCalendarsOfEachSubscriptionAreThoseThatAreShown() {
    answers.put(TEAM, fresh(event("Zqx") + task("SUMMARY:Zqx")));
    answers.put(CLUB, Failed.of(Fetch.Kind.NO_NETWORK));
    Optional<String> name = Optional.of("Zqx same");
    Optional<String> color = Optional.of("#123456");
    follow(subscription(TEAM, name, color), subscription(CLUB, name, color));
    List<AddressCalendar.Listed> listed = AddressCalendar.listed(calendar.subscriptions());
    assertEquals(
        calendar.calendars(), listed.stream().flatMap(one -> one.calendars().stream()).toList());
    assertEquals(List.of(2, 1), listed.stream().map(one -> one.calendars().size()).toList());
    assertEquals(
        calendar.subscriptions(),
        listed.stream().map(AddressCalendar.Listed::subscription).toList());
    assertTellsNothing(listed.toString());

    // Without a colour of its own, each has one by its place, and the export of orgami has none.
    answers.put(
        "own.test",
        ofBytes(CalendarExport.MARKER + event("Zqx").replace("\n", "\r\n") + "END:VCALENDAR\r\n"));
    answers.put("other.test", fresh(event("Zqx")));
    follow(subscription(CLUB), subscription("own.test"), subscription("other.test"));
    assertEquals(2, calendar.calendars().size());
    listed = AddressCalendar.listed(calendar.subscriptions());
    assertEquals(
        calendar.calendars(), listed.stream().flatMap(one -> one.calendars().stream()).toList());
  }

  // --- How it stands -----------------------------------------------------------

  @Test
  void theStatesAreThoseOfTheSubscriptions() {
    answers.put(TEAM, Failed.refused(503));
    answers.put(CLUB, ofBytes("Zqx"));
    follow(subscription(TEAM), subscription(CLUB));
    assertInstanceOf(
        SubscriptionState.NotReached.class, calendar.subscriptions().getFirst().state());
    assertInstanceOf(
        SubscriptionState.NoCalendar.class, calendar.subscriptions().getLast().state());
    // How each stands is told one by one.
    assertEquals(State.ALLOWED, calendar.open(false));
    assertEquals(2, calendar.calendars().size());

    answers.put(CLUB, fresh(event("Zqx")));
    calendar.refresh();
    await(() -> calendar.subscriptions().getLast().state() instanceof SubscriptionState.Read);
    assertEquals(State.ALLOWED, calendar.open(false));
  }

  @Test
  void withoutANetworkEveryAddressFails() {
    AddressCalendar none = AddressCalendar.withoutNetwork(data, () -> ZoneId.of("Europe/Paris"));
    opened.add(none);
    none.update(List.of(subscription(TEAM)), false);
    await(() ->
        none.subscriptions().getFirst().state() instanceof SubscriptionState.NotReached failed
            && failed.kind() == Fetch.Kind.NO_NETWORK);
    assertEquals(State.ALLOWED, none.open(false));
    assertEquals(0, copies());
  }

  @Test
  void openingFetchesNothing() {
    assertEquals(State.NOT_AVAILABLE, calendar.open(true));
    assertEquals(List.of(), calendar.calendars());
    calendar.refresh();
    answers.put(TEAM, fresh(event("Zqx")));
    follow(subscription(TEAM));
    assertEquals(1, fetched.get());
    assertEquals(State.ALLOWED, calendar.open(true));
    assertEquals(State.ALLOWED, calendar.open(true));
    assertEquals(1, fetched.get());
  }

  @Test
  void oneThatWasNotReadYetIsNoFailure() {
    CountDownLatch end = new CountDownLatch(1);
    AddressCalendar slow =
        make(_ -> {
          awaitEnd(end);
          return Failed.of(Fetch.Kind.TIMEOUT);
        });
    slow.update(List.of(subscription(TEAM, Optional.of("Zqx"), Optional.empty())), true);
    assertEquals(State.ALLOWED, slow.open(false));
    assertEquals(Kind.EVENTS, slow.calendars().getFirst().kind());
    assertEquals(List.of(), slow.events(DAY, DAY));
    end.countDown();
  }

  private static boolean awaitEnd(CountDownLatch end) {
    try {
      return end.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      return false;
    }
  }

  @Test
  void whatIsClosedStopsInOrderAndCanBeginAgain() {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch givenUp = new CountDownLatch(1);
    List<Boolean> closed = new ArrayList<>();
    AddressCalendar closing =
        new AddressCalendar(() ->
            new Reader(
                new Subscriptions(
                    _ -> {
                      asked.countDown();
                      try {
                        new CountDownLatch(1).await();
                      } catch (InterruptedException e) {
                        givenUp.countDown();
                      }
                      return Failed.of(Fetch.Kind.TIMEOUT);
                    },
                    data,
                    () -> ZoneId.of("Europe/Paris")),
                // The subscriptions, closed before, have given up what was under way.
                () -> closed.add(awaitEnd(givenUp))));
    opened.add(closing);
    closing.update(List.of(subscription(TEAM)), true);
    assertTrue(awaitEnd(asked));
    closing.setOnChange(told::incrementAndGet);
    closing.close();
    assertEquals(List.of(true), closed);
    assertEquals(List.of(), closing.subscriptions());
    closing.close();
    assertEquals(List.of(true), closed);
    assertEquals(0, told.get());

    closing.update(List.of(subscription(TEAM)), true);
    assertEquals(1, closing.subscriptions().size());
    assertEquals(State.ALLOWED, closing.open(false));
  }

  // --- The agent ---------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "1.2.3, orgami/1.2.3",
    "not packaged, orgami/dev",
    "'', orgami/dev",
    "/, orgami/dev",
    "'1.2 beta/3', orgami/1.2-beta-3",
    "1.2é, orgami/1.2-"
  })
  void theAgentIsTheVersion(String version, String agent) {
    assertEquals(agent, AddressCalendar.agent(version));
  }

  @ParameterizedTest
  @ValueSource(strings = {"1.0", "not packaged", "1\r\nX-Zqx: 1", " 2\n", "\n", "3\u0000"})
  void anyVersionMakesAnAgentThatIsTaken(String version) {
    new HttpFetch(AddressCalendar.agent(version)).close();
  }
}
