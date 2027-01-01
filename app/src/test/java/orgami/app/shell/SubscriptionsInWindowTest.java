package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.Banner.Subject.Kind;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.FoundIn;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.Session;
import orgami.app.session.SessionProblem;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.NoWorkspace;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.FakeSystemReminders;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.TestWorkspace;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.Fetch.Answer;
import orgami.engine.calendars.Fetch.Answer.Failed;
import orgami.engine.calendars.Fetch.Answer.Fresh;
import orgami.engine.calendars.SubscribedCalendar;
import orgami.engine.calendars.SubscriptionState.NotReached;
import orgami.engine.calendars.Subscriptions;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * The calendars that are published at an address, in the window (DEC-052), with a fetch that
 * answers what a test says: no network. The day is Thursday 29 February 2024. Every address, every
 * name and every text of a calendar has a word that is nowhere else.
 */
@ExtendWith(HeadlessFx.class)
class SubscriptionsInWindowTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final String MARKER = "zqx";
  private static final String EVENTS = "calendar.system_events = true\n";
  private static final String TEAM = subscription("team", "Zqx team");
  private static final String CLUB = subscription("club", "Zqx club");

  @TempDir private Path directory;
  private final FakeSystemCalendar calendar = new FakeSystemCalendar();
  private final FakeSystemReminders reminders = new FakeSystemReminders();

  /** What each host answers; the fetch throws for another. */
  private final Map<String, Answer> answers = new ConcurrentHashMap<>();

  private final AtomicInteger fetched = new AtomicInteger();
  private final AtomicInteger closed = new AtomicInteger();

  /** Those that read and write the copies. */
  private final Set<Thread> threads = ConcurrentHashMap.newKeySet();

  private final AtomicInteger onTheWrongThread = new AtomicInteger();
  private SettableClock clock;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private OtherCalendars others;
  private LogFile log;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    clock = new SettableClock("2024-02-29T14:05", ZoneOffset.UTC);
    files.clock = clock;
    files.today = TODAY;
    files.write("a.org", "* TODO Walk\n<2024-02-29 Thu 10:00-11:00>\n");
    answers.put("zqx-team.test", fresh(event("Zqx standup") + task("Zqx report")));
    answers.put("zqx-club.test", fresh(event("Zqx match")));
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  @AfterEach
  void close() throws InterruptedException {
    HeadlessFx.run(() -> window.stage().hide());
    for (Thread thread : threads) {
      thread.join(Duration.ofMinutes(1));
      assertFalse(thread.isAlive(), "a thread stays after the window");
    }
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
    assertEquals(0, onTheWrongThread.get());
  }

  // --- Support -----------------------------------------------------------------

  private static String subscription(String host, String name) {
    return "[[calendar.subscription]]\nurl = \"https://zqx-"
        + host
        + ".test/zqx.ics?key=zqx\"\nname = \""
        + name
        + "\"\n";
  }

  private static Fresh fresh(String content) {
    return new Fresh(
        ("BEGIN:VCALENDAR\r\n" + content + "END:VCALENDAR\r\n").getBytes(StandardCharsets.UTF_8),
        Optional.empty(),
        Optional.empty());
  }

  private static String event(String title) {
    return "BEGIN:VEVENT\r\nDTSTART;VALUE=DATE:20240229\r\nSUMMARY:"
        + title
        + "\r\nDESCRIPTION:Zqx notes\r\nEND:VEVENT\r\n";
  }

  private static String task(String title) {
    return "BEGIN:VTODO\r\nDUE;VALUE=DATE:20240229\r\nSUMMARY:" + title + "\r\nEND:VTODO\r\n";
  }

  private Answer answer(Fetch.Request request) {
    notOnTheWrongThread();
    fetched.incrementAndGet();
    return Optional.ofNullable(answers.get(request.address().host()))
        .orElseThrow(() -> new IllegalStateException("Zqx defect"));
  }

  private void notOnTheWrongThread() {
    if (Platform.isFxApplicationThread()) {
      onTheWrongThread.incrementAndGet();
    }
  }

  private AddressCalendar addresses() {
    return new AddressCalendar(() -> {
      // What makes it is what reads the copies next.
      notOnTheWrongThread();
      threads.add(Thread.currentThread());
      return new AddressCalendar.Reader(
          new Subscriptions(this::answer, files.data(), () -> ZoneOffset.UTC),
          closed::incrementAndGet);
    });
  }

  private void preferences(String settings) {
    files.preferences(
        "workspace.roots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
  }

  private void open(String settings) {
    preferences(settings);
    start(Optional.empty());
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
  }

  private void start(Optional<Path> override) {
    Messages messages = Messages.load(Language.ENGLISH);
    session = files.session(override);
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      others =
          new Workbench(
                  window,
                  session,
                  TestWorkspace.background(),
                  messages,
                  (_, _, _, _) -> {},
                  calendar,
                  reminders,
                  addresses(),
                  Optional.empty())
              .otherCalendars();
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    session.start();
  }

  private void change(String settings) {
    preferences(settings);
    session.refresh();
  }

  private void run(CommandId id) {
    await(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
  }

  private static void await(String what, BooleanSupplier condition) {
    HeadlessFx.waitUntil(what, condition);
  }

  /** What is there today, events and then reminders. To be asked on the JavaFX thread. */
  private List<String> titles() {
    return Stream.concat(
            others.between(TODAY, TODAY).stream().map(SystemEvent::title),
            others.reminders(TODAY, TODAY).stream().map(SystemReminder::title))
        .map(title -> title.replace("Zqx ", ""))
        .toList();
  }

  private void awaitTitles(String... wanted) {
    await("titles " + List.of(wanted), () -> titles().equals(List.of(wanted)));
  }

  private List<Kind> kinds() {
    return window.banners().banners().stream().map(banner -> banner.subject().kind()).toList();
  }

  private void awaitNotices(Kind... wanted) {
    await("notices " + List.of(wanted), () -> kinds().equals(List.of(wanted)));
  }

  private Banner notice() {
    return HeadlessFx.call(() -> window.banners().banners().getFirst());
  }

  /** Lets go by what is on its way, and a while more. */
  private static void pause() throws InterruptedException {
    Thread.sleep(300);
    HeadlessFx.run(() -> {});
  }

  /** The names of the files of the copies. */
  private List<String> copies() {
    Path copies = files.data().resolve("calendars");
    if (!Files.isDirectory(copies)) {
      return List.of();
    }
    try (Stream<Path> all = Files.list(copies)) {
      return all.map(file -> file.getFileName().toString()).sorted().toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Leaves what an earlier run has read at an address. */
  private void leaveACopy() {
    Path copies = files.data().resolve("calendars");
    files.write(copies.resolve("0123456789ab.ics"), fresh(event("Zqx old")).bytes());
    files.write(
        copies.resolve("0123456789ab.toml"),
        "[answer]\nlast_success = \"2024-02-28T10:00:00Z\"\n".getBytes(StandardCharsets.UTF_8));
  }

  private static final List<String> LEFT = List.of("0123456789ab.ics", "0123456789ab.toml");

  // --- What they have ----------------------------------------------------------

  @Test
  void aloneItShowsItsEventsAndItsReminders() {
    open(TEAM);
    awaitTitles("standup", "report");
    assertEquals(List.of(), calendar.calls);
    assertEquals(List.of(), reminders.calls);
    assertEquals(List.of(), HeadlessFx.call(this::kinds));
    await("calendars", () -> others.calendars().size() == 2);
    List<CalendarInfo> all = HeadlessFx.call(others::calendars);
    assertTrue(
        all.stream()
            .allMatch(one -> one.name().equals("Zqx team") && one.origin() == Origin.SUBSCRIPTION));
    assertEquals(
        List.of("Zqx team"),
        HeadlessFx.call(() ->
            others.subscriptionsProperty().get().stream().map(SubscribedCalendar::name).toList()));
    assertEquals(
        "1 calendar by address, with 1 event and 1 reminder.",
        HeadlessFx.call(() -> others.words().getValue()));

    change("");
    awaitTitles();
    assertEquals(List.of(), HeadlessFx.call(others::subscriptions));
    assertEquals("", HeadlessFx.call(() -> others.words().getValue()));
  }

  @Test
  void theSystemRefusedLeavesThemAndItsOwnNotice() {
    calendar.state = State.REFUSED;
    open(EVENTS + TEAM);
    awaitTitles("standup", "report");
    awaitNotices(Kind.SYSTEM_CALENDAR);
  }

  @Test
  void whatTheSystemHasTooIsOneItem() {
    calendar.with(
        SystemEvent.allDay(
            "Zqx standup", TODAY, TODAY, "Zqx town", Optional.empty(), Optional.empty()));
    open(EVENTS + TEAM);
    await("one", () -> others.merged() == 1);
    SystemEvent one = HeadlessFx.call(() -> others.between(TODAY, TODAY)).getFirst();
    assertEquals("Zqx town", one.calendar());
    assertEquals(List.of("Zqx team"), one.also().stream().map(FoundIn::calendar).toList());
    awaitTitles("standup", "report");

    change(EVENTS + "calendar.merge_duplicates = false\n" + TEAM);
    awaitTitles("standup", "standup", "report");
  }

  @Test
  void theCommandAsksTheAddressAgain() {
    open(TEAM);
    awaitTitles("standup", "report");
    int before = fetched.get();
    answers.put("zqx-team.test", fresh(event("Zqx retreat")));
    run(CommandId.REFRESH_CALENDARS);
    awaitTitles("retreat");
    assertEquals(before + 1, fetched.get());
  }

  // --- The copies --------------------------------------------------------------

  @Test
  void theCopyLeavesWithTheSubscription() {
    open(TEAM + CLUB);
    await("copies", () -> copies().size() == 4);
    change(TEAM);
    await("one left", () -> copies().size() == 2);
    change("");
    await("none left", () -> copies().isEmpty());
    await("closed", () -> closed.get() > 0);

    change(CLUB);
    awaitTitles("match");
    await("a copy again", () -> copies().size() == 2);
  }

  @Test
  void aStartWithoutSubscriptionsRemovesWhatAnEarlierRunHasLeft() {
    leaveACopy();
    open("");
    await("removed", () -> copies().isEmpty());
    assertEquals(0, fetched.get());
  }

  @Test
  void aDryRunRemovesAndWritesNothing() throws InterruptedException {
    leaveACopy();
    open("safety.dry_run = true\n" + TEAM);
    awaitTitles("standup", "report");
    change("safety.dry_run = true\n");
    awaitTitles();
    pause();
    assertEquals(LEFT, copies());

    change("");
    await("its end removes it", () -> copies().isEmpty());
  }

  @Test
  void preferencesWithErrorsRemoveNothing() throws InterruptedException {
    leaveACopy();
    files.preferences("calendar.merge_duplicates = 3\n");
    start(Optional.of(files.root()));
    SessionState state = TestWorkspace.await(session, value -> value.phase() instanceof Ready);
    assertTrue(state.hasInvalidPreferences());
    pause();
    assertEquals(LEFT, copies());

    change("");
    await("corrected", () -> copies().isEmpty());
  }

  @Test
  void preferencesThatBecomeWrongLeaveEverythingAsItIs() throws InterruptedException {
    open(TEAM);
    awaitTitles("standup", "report");
    await("copy", () -> copies().size() == 2);
    List<String> before = copies();
    change("calendar.merge_duplicates = 3\n");
    TestWorkspace.await(session, SessionState::hasInvalidPreferences);
    pause();
    assertEquals(before, copies());
    awaitTitles("standup", "report");
  }

  /** The defaults then stand in for them, and say that there is no subscription. */
  @Test
  void preferencesThatCannotBeReadRemoveNothing() throws IOException, InterruptedException {
    leaveACopy();
    Files.createDirectories(files.preferencesFile());
    start(Optional.empty());
    SessionState state =
        TestWorkspace.await(session, value -> value.phase() instanceof NoWorkspace);
    assertFalse(state.hasInvalidPreferences());
    pause();
    assertEquals(LEFT, copies());

    // A folder is opened, and the trouble is said to be another.
    HeadlessFx.run(() -> session.open(List.of(files.root())));
    TestWorkspace.await(
        session,
        value ->
            value.phase() instanceof Ready
                && value.problems().stream()
                    .anyMatch(one -> one.kind() == SessionProblem.Kind.NOT_SAVED));
    pause();
    assertEquals(LEFT, copies());

    Files.delete(files.preferencesFile());
    change("");
    await("read", () -> copies().isEmpty());
  }

  // --- The notice --------------------------------------------------------------

  @Test
  void anAddressThatFailsIsNamedUntilItAnswers() throws InterruptedException {
    answers.put("zqx-team.test", Failed.of(Fetch.Kind.NOT_TRUSTED));
    open(TEAM + CLUB);
    awaitNotices(Kind.CALENDAR_SUBSCRIPTIONS);
    awaitTitles("match");
    Banner told = notice();
    assertEquals("1 calendar by address could not be read", told.title());
    assertEquals("Zqx team: the certificate of the server is not trusted.", told.text());
    assertEquals(List.of("Try Again"), told.actions().stream().map(Banner.Action::name).toList());

    int before = fetched.get();
    HeadlessFx.run(told.actions().getFirst().run());
    await("asked again", () -> fetched.get() == before + 2);
    pause();
    // It has failed again: the notice is still there.
    awaitNotices(Kind.CALENDAR_SUBSCRIPTIONS);

    answers.put("zqx-team.test", fresh(event("Zqx standup")));
    HeadlessFx.run(notice().actions().getFirst().run());
    awaitTitles("standup", "match");
    awaitNotices();
  }

  @Test
  void oneThatWasReadIsNamedAfterADayOnly() throws InterruptedException {
    open(TEAM);
    awaitTitles("standup", "report");
    answers.put("zqx-team.test", Failed.refused(503));
    clock.set(Instant.now());
    run(CommandId.REFRESH_CALENDARS);
    await("failed", () -> others.subscriptions().getFirst().state() instanceof NotReached);
    others.wake().look();
    pause();
    awaitNotices();
    awaitTitles("standup", "report");

    clock.set(Instant.now().plus(Duration.ofHours(25)));
    others.wake().look();
    awaitNotices(Kind.CALENDAR_SUBSCRIPTIONS);
    assertTrue(notice().text().contains("(5xx)"));
    awaitTitles("standup", "report");

    change("");
    awaitNotices();
  }

  // --- The end, and what is told -----------------------------------------------

  @Test
  void theWindowEndsThemAll() {
    open(TEAM);
    awaitTitles("standup", "report");
    HeadlessFx.run(() -> window.stage().hide());
    await("closed", () -> closed.get() == 1);
    change(CLUB);
    TestWorkspace.await(
        session,
        value ->
            value
                .preferences()
                .calendar()
                .subscriptions()
                .getFirst()
                .name()
                .equals(Optional.of("Zqx club")));
    assertFalse(HeadlessFx.call(() -> others.source(CalendarSource.Kind.SUBSCRIPTIONS).isOn()));
  }

  @Test
  void noLogAndNoOtherFileHasATextOfThem() throws IOException {
    answers.put("zqx-club.test", Failed.of(Fetch.Kind.NO_NETWORK));
    open(TEAM + CLUB);
    awaitTitles("standup", "report");
    awaitNotices(Kind.CALENDAR_SUBSCRIPTIONS);
    await("copy", () -> copies().size() == 2);
    answers.put("zqx-team.test", fresh(""));
    answers.remove("zqx-club.test");
    run(CommandId.REFRESH_CALENDARS);
    awaitTitles();
    HeadlessFx.run(() -> window.stage().hide());
    await("closed", () -> closed.get() == 1);
    Log.sendTo(Optional.empty());
    log.close();

    try (Stream<Path> paths = Files.walk(directory)) {
      List<Path> all = paths.filter(Files::isRegularFile).toList();
      String said =
          String.join(
              "",
              all.stream()
                  .filter(path -> path.startsWith(files.data().resolve("logs")))
                  .map(SubscriptionsInWindowTest::text)
                  .toList());
      assertTrue(said.contains("Calendars by address that are not read: 1"), said);
      assertEquals(
          List.of(files.preferencesFile()),
          all.stream()
              .filter(path -> !path.startsWith(files.data().resolve("calendars")))
              .filter(path -> text(path).toLowerCase(Locale.ROOT).contains(MARKER))
              .toList());
    }
  }

  private static String text(Path path) {
    try {
      return new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
