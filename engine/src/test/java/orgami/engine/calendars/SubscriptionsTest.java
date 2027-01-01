package orgami.engine.calendars;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.engine.calendars.Fetch.Answer;
import orgami.engine.calendars.Fetch.Answer.Failed;
import orgami.engine.calendars.Fetch.Answer.Fresh;
import orgami.engine.calendars.Fetch.Answer.NotChanged;
import orgami.engine.calendars.Fetch.Kind;
import orgami.engine.calendars.Fetch.Request;
import orgami.engine.calendars.SubscriptionState.Counts;
import orgami.engine.calendars.SubscriptionState.NeverRead;
import orgami.engine.calendars.SubscriptionState.NoCalendar;
import orgami.engine.calendars.SubscriptionState.NotReached;
import orgami.engine.calendars.SubscriptionState.Read;
import orgami.engine.ical.CalendarExport;
import orgami.engine.preferences.CalendarSubscription;
import orgami.engine.query.Days;
import orgami.store.Log;

/**
 * The subscriptions with a fetch that answers what a test says, a clock that a test moves, and a
 * directory of its own. Everything runs on the thread of the test but where a test says so.
 */
@Timeout(60)
class SubscriptionsTest {
  private static final Instant START = Instant.parse("2027-01-01T08:00:00Z");
  private static final String TEAM = "https://example.org/marked-team.ics?key=marked";
  private static final String CLUB = "webcal://club.test/marked-club.ics";

  /** One of these is in every address, every calendar, every name and every validator here. */
  private static final List<String> SECRETS =
      List.of("marked", "example.org", "club.test", "https:", "webcal:");

  @TempDir private Path data;

  private final List<String> logged = new CopyOnWriteArrayList<>();
  private final List<Subscriptions> opened = new ArrayList<>();
  private final Map<Address, Deque<Answer>> answers = new HashMap<>();
  private final List<Request> requests = new ArrayList<>();
  private ZoneId zone = ZoneOffset.UTC;
  private Instant now = START;
  private int told;

  /** What one object has asked to be called back for; the last one holds. */
  private Runnable look;

  private Instant lookAt;

  @BeforeEach
  void listen() {
    Log.sendTo(Optional.of((_, _, message) -> logged.add(message)));
  }

  @AfterEach
  void nothingIsTold() {
    opened.forEach(one -> one.calendars().forEach(shown -> assertTellsNothing(shown.toString())));
    opened.forEach(Subscriptions::close);
    Log.sendTo(Optional.empty());
    logged.forEach(SubscriptionsTest::assertTellsNothing);
  }

  private static void assertTellsNothing(String text) {
    for (String secret : SECRETS) {
      assertFalse(text.contains(secret), "a secret is told");
    }
  }

  // --- The scene ---------------------------------------------------------------

  private static String event(String title) {
    return "BEGIN:VEVENT\r\nUID:marked-"
        + title
        + "\r\nDTSTART:20270102T100000Z\r\nSUMMARY:marked "
        + title
        + "\r\nEND:VEVENT\r\n";
  }

  private static byte[] calendar(String... titles) {
    StringBuilder text = new StringBuilder("BEGIN:VCALENDAR\r\n");
    Stream.of(titles).map(SubscriptionsTest::event).forEach(text::append);
    return text.append("END:VCALENDAR\r\n").toString().getBytes(UTF_8);
  }

  private static Fresh fresh(String... titles) {
    return new Fresh(calendar(titles), Optional.of("\"marked\\tag\""), Optional.of("marked date"));
  }

  private static CalendarSubscription subscription(String url) {
    return new CalendarSubscription(url, Optional.empty(), Optional.empty(), 60, false);
  }

  private static Address address(String url) {
    return AddressTest.accepted(url, true);
  }

  /** What an address answers, each once; the last one always. */
  private void answering(String url, Answer... next) {
    answers.put(address(url), new ArrayDeque<>(List.of(next)));
  }

  private Answer answer(Request request) {
    assertTellsNothing(request.toString());
    requests.add(request);
    Deque<Answer> next = answers.get(request.address());
    return next.size() > 1 ? next.remove() : next.element();
  }

  /** A run of the application: another object over the same directory. */
  private Subscriptions open() {
    look = null;
    lookAt = null;
    Subscriptions subscriptions =
        new Subscriptions(
            this::answer,
            data,
            () -> zone,
            () -> now,
            Runnable::run,
            (task, delay) -> {
              look = task;
              lookAt = now.plus(delay);
              return () -> {
                look = null;
                lookAt = null;
              };
            },
            () -> {});
    subscriptions.setOnChange(() -> told++);
    opened.add(subscriptions);
    return subscriptions;
  }

  private Subscriptions open(String... urls) {
    Subscriptions subscriptions = open();
    subscriptions.update(Stream.of(urls).map(SubscriptionsTest::subscription).toList(), false);
    return subscriptions;
  }

  /** Lets time pass, with the timer as it would ring. */
  private void pass(Duration time) {
    Instant until = now.plus(time);
    while (lookAt != null && !lookAt.isAfter(until)) {
      now = lookAt;
      Runnable due = look;
      look = null;
      lookAt = null;
      due.run();
    }
    now = until;
  }

  private void pass(long minutes) {
    pass(Duration.ofMinutes(minutes));
  }

  /** The minutes after {@link #START} at which something is fetched while time passes. */
  private List<Long> minutesOfFetches(long minutes) {
    List<Long> found = new ArrayList<>();
    Instant until = now.plus(Duration.ofMinutes(minutes));
    while (now.isBefore(until)) {
      int before = requests.size();
      pass(1);
      for (int i = before; i < requests.size(); i++) {
        found.add(Duration.between(START, now).toMinutes());
      }
    }
    return found;
  }

  private static SubscribedCalendar only(Subscriptions subscriptions) {
    assertEquals(1, subscriptions.calendars().size());
    return subscriptions.calendars().getFirst();
  }

  private static List<String> titles(SubscribedCalendar calendar) {
    LocalDate day = LocalDate.of(2027, 1, 2);
    return calendar.calendar().orElseThrow().on(new Days(day, day)).stream()
        .map(one -> one.title().replace("marked ", ""))
        .sorted()
        .toList();
  }

  private Path copies() {
    return data.resolve("calendars");
  }

  /** Every file below the directory of the application, with its content and its instant. */
  private Map<String, String> files() throws IOException {
    Map<String, String> files = new TreeMap<>();
    try (Stream<Path> all = Files.walk(data)) {
      for (Path path : all.toList()) {
        files.put(
            data.relativize(path).toString(),
            Files.getLastModifiedTime(path)
                + (Files.isRegularFile(path) ? " " + Files.readString(path) : ""));
      }
    }
    return files;
  }

  private List<String> names() throws IOException {
    return files().keySet().stream()
        .filter(name -> name.startsWith("calendars/"))
        .map(name -> name.substring("calendars/".length()))
        .toList();
  }

  private static List<String> namesOf(String... urls) {
    return Stream.of(urls)
        .map(url -> address(url).key())
        .flatMap(key -> Stream.of(key + ".ics", key + ".toml"))
        .sorted()
        .toList();
  }

  // --- The schedule ------------------------------------------------------------

  @Test
  void anAddressIsFetchedAtTheStartThenAtItsRhythm() {
    answering(TEAM, fresh("one"));
    open(TEAM);

    assertEquals(1, requests.size());
    assertEquals(List.of(60L, 120L, 180L), minutesOfFetches(200));
  }

  @Test
  void aCopyThatIsFreshEnoughIsNotFetchedAtTheStart() {
    answering(TEAM, fresh("one"));
    open(TEAM).close();
    requests.clear();

    now = START.plus(Duration.ofMinutes(20));
    Subscriptions next = open(TEAM);

    assertEquals(List.of(), requests);
    assertEquals(List.of("one"), titles(only(next)));
    assertEquals(new Read(START, new Counts(1, 0, 0, 0, 0, 0, 0)), only(next).state());
    assertEquals(List.of(60L), minutesOfFetches(60));
  }

  @Test
  void aCopyThatIsOlderIsFetchedAtTheStart() {
    answering(TEAM, fresh("one"));
    open(TEAM).close();
    requests.clear();

    now = START.plus(Duration.ofMinutes(61));
    open(TEAM);

    assertEquals(1, requests.size());
  }

  @Test
  void afterFailuresItIsTriedAgainLaterAndLater() {
    answering(TEAM, Failed.of(Kind.NO_NETWORK));
    open(TEAM);

    assertEquals(1, requests.size());
    assertEquals(List.of(1L, 6L, 21L, 81L, 141L), minutesOfFetches(150));
  }

  @Test
  void aSuccessEndsTheSeries() {
    Failed failed = Failed.of(Kind.TIMEOUT);
    answering(
        TEAM, failed, failed, fresh("one"), failed, failed, new NotChanged(), failed, fresh());
    open(TEAM);

    assertEquals(List.of(1L, 6L, 66L, 67L, 72L, 132L, 133L, 193L), minutesOfFetches(200));
  }

  @Test
  void aRefreshFetchesNowWhateverTheRhythm() {
    answering(TEAM, fresh("one"));
    answering(CLUB, Failed.of(Kind.TIMEOUT));
    Subscriptions subscriptions = open(TEAM, CLUB);
    pass(Duration.ofSeconds(10));
    requests.clear();

    subscriptions.refresh();

    assertEquals(
        List.of(address(TEAM), address(CLUB)), requests.stream().map(Request::address).toList());
    requests.clear();
    // The second failure: five minutes after the refresh.
    pass(Duration.ofSeconds(299));
    assertEquals(0, requests.size());
    pass(Duration.ofSeconds(1));
    assertEquals(1, requests.size());
  }

  @Test
  void notChangedMovesTheLastSuccess() {
    answering(TEAM, fresh("one"), new NotChanged());
    Subscriptions subscriptions = open(TEAM);
    pass(60);

    Instant later = START.plus(Duration.ofMinutes(60));
    assertEquals(later, assertInstanceOf(Read.class, only(subscriptions).state()).at());
    assertEquals(List.of("one"), titles(only(subscriptions)));

    subscriptions.close();
    requests.clear();
    pass(59);
    assertEquals(later, assertInstanceOf(Read.class, only(open(TEAM)).state()).at());
    assertEquals(0, requests.size());
  }

  @Test
  void theSecondRequestHasWhatTheServerSaid() {
    answering(TEAM, fresh("one"), new NotChanged());
    open(TEAM);
    Request conditional =
        new Request(address(TEAM), Optional.of("\"marked\\tag\""), Optional.of("marked date"));
    pass(60);

    assertEquals(List.of(Request.first(address(TEAM)), conditional), requests);

    // And so has the first one of the next run.
    requests.clear();
    now = now.plus(Duration.ofDays(1));
    open(TEAM);
    assertEquals(List.of(conditional), requests);
  }

  @Test
  void inAnotherTimeZoneTheCalendarIsReadAgain() {
    answering(TEAM, fresh("one"));
    Subscriptions subscriptions = open(TEAM);
    zone = ZoneOffset.ofHours(2);

    subscriptions.refresh();

    assertFalse(requests.getLast().isConditional());
    assertEquals(
        12,
        only(subscriptions)
            .calendar()
            .orElseThrow()
            .on(new Days(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 2)))
            .getFirst()
            .start()
            .getHour());
  }

  // --- What is kept --------------------------------------------------------------

  @Test
  void aStartWithoutNetworkShowsTheCopy() {
    answering(TEAM, fresh("one", "two"));
    open(TEAM).close();
    now = START.plus(Duration.ofDays(3));
    Subscriptions next = open();
    List<List<String>> seen = new ArrayList<>();
    next.setOnChange(() -> seen.add(titles(only(next))));
    answering(TEAM, Failed.of(Kind.NO_NETWORK));

    next.update(List.of(subscription(TEAM)), false);

    // The first is told before anything is fetched.
    assertEquals(List.of(List.of("one", "two"), List.of("one", "two")), seen);
    assertEquals(
        new NotReached(now, Kind.NO_NETWORK, OptionalInt.empty(), Optional.of(START)),
        only(next).state());
  }

  @Test
  void aFailureKeepsTheEventsAndSaysSinceWhenAndWhy() {
    answering(TEAM, fresh("one"), Failed.of(Kind.TIMEOUT), Failed.refused(503), fresh("two"));
    Subscriptions subscriptions = open(TEAM);

    pass(60);
    Instant since = now;
    assertEquals(List.of("one"), titles(only(subscriptions)));
    assertEquals(
        new NotReached(since, Kind.TIMEOUT, OptionalInt.empty(), Optional.of(START)),
        only(subscriptions).state());

    pass(1);
    assertEquals(List.of("one"), titles(only(subscriptions)));
    assertEquals(
        new NotReached(since, Kind.REFUSED, OptionalInt.of(5), Optional.of(START)),
        only(subscriptions).state());

    pass(5);
    assertEquals(List.of("two"), titles(only(subscriptions)));
    assertEquals(now, assertInstanceOf(Read.class, only(subscriptions).state()).at());
  }

  @Test
  void oneThatWasNeverReachedHasNoCalendar() {
    answering(TEAM, Failed.of(Kind.NOT_FOUND));
    Subscriptions subscriptions = open(TEAM);

    assertEquals(Optional.empty(), only(subscriptions).calendar());
    assertEquals(
        new NotReached(START, Kind.NOT_FOUND, OptionalInt.empty(), Optional.empty()),
        only(subscriptions).state());
  }

  @Test
  void whatIsNoCalendarDoesNotReplaceOne() throws IOException {
    Fresh cut = new Fresh("BEGIN:VCALENDAR\r\nmarked".getBytes(UTF_8), tag("x"), tag("y"));
    answering(TEAM, fresh("one"), Failed.of(Kind.NOT_A_CALENDAR), cut, new NotChanged());
    Subscriptions subscriptions = open(TEAM);
    Map<String, String> before = files();

    pass(60);
    Instant since = now;
    for (int i = 0; i < 2; i++) {
      assertEquals(List.of("one"), titles(only(subscriptions)));
      assertEquals(new NoCalendar(since, Optional.of(START)), only(subscriptions).state());
      assertEquals(before, files());
      pass(1);
    }
    pass(5);

    // What is compared with is still what the good one said of itself.
    assertEquals(Optional.of("\"marked\\tag\""), requests.getLast().entityTag());
    assertInstanceOf(Read.class, only(subscriptions).state());
  }

  private static Optional<String> tag(String text) {
    return Optional.of("marked " + text);
  }

  @Test
  void aFetchThatThrowsIsAFailureLikeAnother() {
    Subscriptions subscriptions =
        new Subscriptions(
            _ -> {
              throw new IllegalStateException("marked");
            },
            data,
            () -> zone,
            () -> now,
            Runnable::run,
            (_, delay) -> {
              lookAt = now.plus(delay);
              return () -> {};
            },
            () -> {});
    opened.add(subscriptions);
    subscriptions.update(List.of(subscription(TEAM)), false);

    assertInstanceOf(NotReached.class, only(subscriptions).state());
    assertEquals(START.plus(Duration.ofMinutes(1)), lookAt);
  }

  // --- The copies ----------------------------------------------------------------

  @Test
  void theCopyIsTheBytesAsReceivedForTheOwnerOnly() throws IOException {
    answering(TEAM, fresh("one"));
    open(TEAM);

    assertEquals(namesOf(TEAM), names());
    Path copy = copies().resolve(address(TEAM).key() + ".ics");
    assertArrayEquals(calendar("one"), Files.readAllBytes(copy));
    String about = Files.readString(copies().resolve(address(TEAM).key() + ".toml"));
    assertFalse(about.contains("example.org") || about.contains("marked-team"), "the address");

    assumeTrue(Files.getFileStore(data).supportsFileAttributeView("posix"));
    for (String name : names()) {
      assertEquals(
          "rw-------",
          PosixFilePermissions.toString(Files.getPosixFilePermissions(copies().resolve(name))));
    }
    assertEquals(
        "rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(copies())));
  }

  @Test
  void aSubscriptionThatGoesLeavesNoFile() throws IOException {
    answering(TEAM, fresh("one"));
    answering(CLUB, fresh("two"));
    Subscriptions subscriptions = open(TEAM, CLUB);
    assertEquals(namesOf(TEAM, CLUB), names());

    subscriptions.update(List.of(subscription(CLUB)), false);

    assertEquals(namesOf(CLUB), names());
    assertEquals(List.of("two"), titles(only(subscriptions)));
  }

  @Test
  void oneThatWentBetweenTwoRunsLeavesNoFileAndOtherFilesStay() throws IOException {
    answering(TEAM, fresh("one"));
    open(TEAM).close();
    Files.writeString(copies().resolve(".orgami-0123456789abcdef0123456789abcdef.tmp"), "marked");
    Files.writeString(copies().resolve("other.ics"), "marked");

    open();
    assertEquals(4, names().size());
    opened.getLast().update(List.of(), false);

    assertEquals(List.of("other.ics"), names());
  }

  @Test
  void anotherAddressHasFilesOfItsOwn() throws IOException {
    answering(TEAM, fresh("one"));
    answering(CLUB, Failed.of(Kind.NO_NETWORK));
    Subscriptions subscriptions = open(TEAM);

    subscriptions.update(List.of(subscription(CLUB)), false);

    assertEquals(List.of(), names());
    assertEquals(Optional.empty(), only(subscriptions).calendar());
  }

  @Test
  void aDamagedCopyIsNoneAndIsCounted() throws IOException {
    answering(TEAM, fresh("one"));
    answering(CLUB, fresh("two"));
    open(TEAM, CLUB).close();
    Files.writeString(copies().resolve(address(TEAM).key() + ".ics"), "BEGIN:VCALENDAR\r\nmarked");
    Files.writeString(copies().resolve(address(CLUB).key() + ".toml"), "marked = [");
    requests.clear();
    answering(TEAM, Failed.of(Kind.TIMEOUT), fresh("three"));

    Subscriptions next = open(TEAM, CLUB);

    assertEquals(2, next.unreadableCopies());
    assertEquals(
        List.of(Request.first(address(TEAM)), Request.first(address(CLUB))), List.copyOf(requests));
    assertEquals(Optional.empty(), next.calendars().get(0).calendar());
    assertEquals(List.of("two"), titles(next.calendars().get(1)));
    pass(1);
    next.close();

    Subscriptions last = open(TEAM, CLUB);
    assertEquals(0, last.unreadableCopies());
    assertEquals(List.of("three"), titles(last.calendars().get(0)));
  }

  @Test
  void aCopyThatCannotBeWrittenCostsNothingButTheCopy() throws IOException {
    Files.writeString(copies(), "in the way");
    answering(TEAM, fresh("one"), new NotChanged());
    Subscriptions subscriptions = open(TEAM);
    assertEquals(List.of("one"), titles(only(subscriptions)));
    assertTrue(logged.stream().anyMatch(line -> line.contains("the copy was not written")));

    Files.delete(copies());
    pass(60);

    assertEquals(namesOf(TEAM), names());
  }

  @Test
  void aDryRunLeavesTheDirectoryAsItWas() throws IOException {
    answering(TEAM, fresh("one"));
    open(TEAM).close();
    Map<String, String> before = files();
    answering(TEAM, fresh("two"), new NotChanged());
    answering(CLUB, fresh("three"));
    now = START.plus(Duration.ofDays(1));

    Subscriptions dry = open();
    dry.update(List.of(subscription(TEAM), subscription(CLUB)), true);
    pass(60);
    assertEquals(List.of("two"), titles(dry.calendars().get(0)));
    assertEquals(List.of("three"), titles(dry.calendars().get(1)));
    dry.update(List.of(subscription(CLUB)), true);
    dry.refresh();

    assertEquals(before, files());

    dry.update(List.of(subscription(CLUB)), false);
    assertEquals(namesOf(CLUB), names());
    assertEquals(List.of("three"), titles(only(open(CLUB))));
  }

  @Test
  void aDryRunMakesNoDirectory() throws IOException {
    answering(TEAM, fresh("one"));
    open().update(List.of(subscription(TEAM)), true);

    assertEquals(1, requests.size());
    assertEquals(List.of(""), List.copyOf(files().keySet()));
  }

  // --- The preferences -------------------------------------------------------------

  @Test
  void theSameAddressKeepsItsCalendarAndItsSchedule() {
    answering(TEAM, fresh("one"));
    answering(CLUB, fresh("two"));
    Subscriptions subscriptions = open(TEAM);
    pass(10);
    requests.clear();

    // Written in another way, with another rhythm, beside another one.
    CalendarSubscription same =
        new CalendarSubscription(
            TEAM.replace("https://example", "WEBCAL://Example"),
            Optional.of("marked name"),
            Optional.empty(),
            30,
            true);
    subscriptions.update(List.of(subscription(CLUB), same), false);

    assertEquals(List.of(Request.first(address(CLUB))), requests);
    assertEquals(
        List.of(address(CLUB).key(), address(TEAM).key()),
        subscriptions.calendars().stream().map(SubscribedCalendar::key).toList());
    assertEquals("marked name", subscriptions.calendars().get(1).name());
    assertEquals(List.of("one"), titles(subscriptions.calendars().get(1)));
    requests.clear();
    pass(20);
    assertEquals(List.of(address(TEAM)), requests.stream().map(Request::address).toList());
  }

  @Test
  void whatIsNoAddressAndWhatIsThereTwiceIsLeftOut() {
    answering(TEAM, fresh("one"));
    Subscriptions subscriptions = open("ftp://example.org/marked", TEAM, TEAM);

    assertEquals(address(TEAM).key(), only(subscriptions).key());
    assertEquals(1, requests.size());
  }

  private SubscribedCalendar named(String lines, Optional<String> name, Optional<String> color) {
    answering(
        TEAM,
        new Fresh(
            ("BEGIN:VCALENDAR\r\n" + lines + "END:VCALENDAR\r\n").getBytes(UTF_8),
            Optional.empty(),
            Optional.empty()));
    Subscriptions subscriptions = open();
    subscriptions.update(List.of(new CalendarSubscription(TEAM, name, color, 60, false)), false);
    subscriptions.refresh();
    return only(subscriptions);
  }

  @Test
  void theNameAndTheColorOfThePreferencesComeFirstAndTheHostLast() {
    String own = "X-WR-CALNAME:marked own\r\nX-APPLE-CALENDAR-COLOR:#112233\r\n";

    SubscribedCalendar chosen = named(own, Optional.of("marked mine"), Optional.of("#445566"));
    assertEquals("marked mine", chosen.name());
    assertEquals(Optional.of("#445566"), chosen.color());

    SubscribedCalendar given = named(own, Optional.empty(), Optional.empty());
    assertEquals("marked own", given.name());
    assertEquals(Optional.of("#112233"), given.color());

    SubscribedCalendar without = named("", Optional.empty(), Optional.empty());
    assertEquals("example.org", without.name());
    assertEquals(Optional.empty(), without.color());
  }

  @Test
  void theExportOfOrgamiIsKnown() {
    answering(TEAM, fresh("one"));
    assertFalse(only(open(TEAM)).ownExport());

    byte[] export = (CalendarExport.MARKER + "END:VCALENDAR\r\n").getBytes(UTF_8);
    answering(TEAM, new Fresh(export, Optional.empty(), Optional.empty()));
    opened.getLast().refresh();
    assertTrue(only(opened.getLast()).ownExport());
    opened.getLast().close();
    assertTrue(only(open(TEAM)).ownExport());
  }

  @Test
  void aChangeIsToldAndNothingElse() {
    answering(TEAM, fresh("one"));
    Subscriptions subscriptions = open(TEAM);
    // That it is there, then what it has.
    assertEquals(2, told);

    subscriptions.update(List.of(subscription(TEAM)), false);
    assertEquals(2, told);

    subscriptions.update(
        List.of(new CalendarSubscription(TEAM, Optional.of("marked"), Optional.empty(), 60, false)),
        false);
    assertEquals(3, told);
  }

  @ParameterizedTest
  @EnumSource(Kind.class)
  void everyFailureHasItsState(Kind kind) {
    answering(TEAM, kind == Kind.REFUSED ? Failed.refused(403) : Failed.of(kind));
    SubscriptionState state = only(open(TEAM)).state();
    if (kind == Kind.NOT_A_CALENDAR) {
      assertEquals(new NoCalendar(START, Optional.empty()), state);
    } else {
      assertEquals(kind, assertInstanceOf(NotReached.class, state).kind());
    }
  }

  // --- Threads ---------------------------------------------------------------------

  private static void await(BooleanSupplier condition) throws InterruptedException {
    while (!condition.getAsBoolean()) {
      Thread.sleep(5);
    }
  }

  @Test
  void twoSubscriptionsDoNotWaitForEachOtherAndCloseWaitsForNone() throws Exception {
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch never = new CountDownLatch(1);
    CountDownLatch givenUp = new CountDownLatch(1);
    Fetch fetch =
        request -> {
          if (!request.address().equals(address(TEAM))) {
            return fresh("two");
          }
          asked.countDown();
          try {
            never.await();
          } catch (InterruptedException e) {
            givenUp.countDown();
          }
          return fresh("one");
        };
    // The threads of the application itself.
    Subscriptions subscriptions = new Subscriptions(fetch, data, () -> zone);
    opened.add(subscriptions);

    subscriptions.update(List.of(subscription(TEAM), subscription(CLUB)), false);

    assertTrue(asked.await(30, TimeUnit.SECONDS));
    await(() -> subscriptions.calendars().get(1).state() instanceof Read);
    assertEquals(new NeverRead(), subscriptions.calendars().get(0).state());
    // A refresh asks the one that has answered, and not the other a second time.
    SubscriptionState before = subscriptions.calendars().get(1).state();
    subscriptions.refresh();
    await(() -> !subscriptions.calendars().get(1).state().equals(before));

    subscriptions.close();
    subscriptions.close();
    assertTrue(givenUp.await(30, TimeUnit.SECONDS));
    assertEquals(new NeverRead(), subscriptions.calendars().get(0).state());
  }

  @Test
  void anAnswerThatComesTooLateChangesNothing() throws IOException {
    List<Runnable> waiting = new ArrayList<>();
    Subscriptions subscriptions =
        new Subscriptions(
            this::answer, data, () -> zone, () -> now, waiting::add, (_, _) -> () -> {}, () -> {});
    opened.add(subscriptions);
    answering(TEAM, fresh("one"));
    answering(CLUB, fresh("two"));

    subscriptions.update(List.of(subscription(TEAM)), false);
    subscriptions.update(List.of(subscription(CLUB)), false);
    subscriptions.update(List.of(subscription(CLUB), subscription(TEAM)), false);
    // The first answer is that of a subscription that went; the address has come back since.
    waiting.removeFirst().run();
    assertEquals(new NeverRead(), subscriptions.calendars().get(1).state());
    assertEquals(List.of(), names());

    subscriptions.close();
    waiting.forEach(Runnable::run);
    assertEquals(List.of(), names());
    assertNotEquals(List.of(), subscriptions.calendars());
    subscriptions.update(List.of(subscription(TEAM)), false);
    assertEquals(2, subscriptions.calendars().size());
  }
}
