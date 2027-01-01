package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.Banner.Subject.Kind;
import orgami.app.model.DayReminders;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.FoundIn;
import orgami.app.platform.NativePart;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminder.Priority;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.FakeSystemReminders;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.TestWorkspace;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * The sources of other calendars beside each other (DEC-052, DEC-053), against fake ones and files
 * made here. The day is Thursday 29 February 2024. Every text of an event or a reminder has a word
 * that is nowhere else.
 */
@ExtendWith(HeadlessFx.class)
class OtherCalendarsTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final String MARKER = "zqx";
  private static final String EVENTS = "calendar.system_events = true\n";
  private static final String REMINDERS = "calendar.system_reminders = true\n";
  private static final String FILES = "calendar.ics = [\"~/calendars\"]\n";

  private static final SystemEvent PARADE = event("Zqx parade", "Zqx town");
  private static final SystemReminder MILK =
      new SystemReminder(
          "Zqx milk",
          Optional.of(TODAY),
          Optional.empty(),
          false,
          Optional.empty(),
          Priority.HIGH,
          "Zqx errands",
          Optional.of("Zqx account"),
          Optional.empty(),
          Optional.of("Zqx notes"),
          Optional.of("https://example.org/zqx"));

  @TempDir private Path directory;
  private final FakeSystemCalendar calendar = new FakeSystemCalendar().with(PARADE);
  private final FakeSystemReminders reminders = new FakeSystemReminders().with(MILK);
  private SettableClock clock;
  private NativeTrials trials;
  private TestWorkspace files;
  private Path home;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private OtherCalendars others;
  private LogFile log;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    clock = new SettableClock("2024-02-29T14:05", ZoneOffset.UTC);
    files.clock = clock;
    files.today = TODAY;
    files.write("a.org", "* TODO Walk\n<2024-02-29 Thu 10:00-11:00>\n");
    home = files.home().resolve("calendars").resolve("home.ics");
    write("Zqx dentist");
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  @AfterEach
  void close() {
    calendar.question.countDown();
    reminders.question.countDown();
    // The threads that look for changes end with the preferences.
    change("");
    await("all off", () -> !others.onProperty().get());
    trials.close();
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
  }

  // --- Support -----------------------------------------------------------------

  private static SystemEvent event(String title, String calendar) {
    return SystemEvent.allDay(title, TODAY, TODAY, calendar, Optional.empty(), Optional.empty());
  }

  /** Writes the calendar file, whose calendar has the name of the file, "home". */
  private void write(String... titles) {
    StringBuilder text = new StringBuilder("BEGIN:VCALENDAR\r\n");
    for (String title : titles) {
      text.append("BEGIN:VEVENT\r\nDTSTART:20240229\r\nSUMMARY:")
          .append(title)
          .append("\r\nEND:VEVENT\r\n");
    }
    files.write(home, text.append("END:VCALENDAR\r\n").toString().getBytes(StandardCharsets.UTF_8));
  }

  private void preferences(String settings) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
  }

  private void open(String settings) {
    preferences(settings);
    Messages messages = Messages.load(Language.ENGLISH);
    session = files.session(Optional.empty());
    trials = new NativeTrials(files.data(), "1.0.0");
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              WindowState.DEFAULT);
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, _) -> {},
              calendar,
              reminders,
              Optional.of(trials));
      others = workbench.otherCalendars();
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    session.start();
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
    run(CommandId.SHOW_WEEK);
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
    try {
      await("titles", () -> titles().equals(List.of(wanted)));
    } catch (AssertionError e) {
      assertEquals(List.of(wanted), HeadlessFx.call(this::titles));
      throw e;
    }
  }

  private List<Kind> notices() {
    return HeadlessFx.call(
        () -> window.banners().banners().stream().map(banner -> banner.subject().kind()).toList());
  }

  private void awaitNotices(Kind... wanted) {
    await(
        "notices",
        () ->
            window.banners().banners().stream()
                .map(banner -> banner.subject().kind())
                .sorted()
                .toList()
                .equals(Stream.of(wanted).sorted().toList()));
  }

  private Banner notice(Kind kind) {
    return HeadlessFx.call(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.subject().kind() == kind)
            .findFirst()
            .orElseThrow());
  }

  /** Lets go by what is on its way to the JavaFX thread, and a while more. */
  private static void pause() throws InterruptedException {
    Thread.sleep(200);
    HeadlessFx.run(() -> {});
  }

  private int readings() {
    return Collections.frequency(calendar.calls, "events") + reminders.read();
  }

  private static String text(Path path) {
    try {
      return new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(OtherCalendarsTest::all))
        : Stream.of(node);
  }

  private long drawn(String title) {
    Scene scene = window.stage().getScene();
    return all(scene.getRoot())
        .filter(node -> node.getStyleClass().contains("entry-chip"))
        .filter(EntryWindow::isInSight)
        .filter(
            node -> node.getAccessibleText() != null && node.getAccessibleText().contains(title))
        .count();
  }

  // --- Each on its own ---------------------------------------------------------

  @Test
  void withEverySourceOffNothingIsCalledAndNothingIsOffered() {
    open("");
    awaitTitles();
    assertEquals(List.of(), calendar.calls);
    assertEquals(List.of(), reminders.calls);
    assertEquals(List.of(), notices());
    assertEquals("", HeadlessFx.call(() -> others.words().getValue()));
    for (CommandId id : List.of(CommandId.TOGGLE_SYSTEM_EVENTS, CommandId.REFRESH_CALENDARS)) {
      assertFalse(HeadlessFx.call(() -> window.commands().get(id).present().get()));
    }
  }

  @Test
  void eachSourceAloneShowsItsOwn() {
    open(EVENTS);
    awaitTitles("parade");
    assertEquals(List.of(), reminders.calls);

    change(REMINDERS);
    awaitTitles("milk");
    await("closed", () -> calendar.calls.getLast().equals("close"));
    int before = calendar.calls.size();

    change(FILES);
    awaitTitles("dentist");
    await("closed", () -> reminders.calls.getLast().equals("close"));
    assertEquals(before, calendar.calls.size());

    change(EVENTS + REMINDERS + FILES);
    awaitTitles("parade", "dentist", "milk");
    assertEquals(List.of(), notices());
    await("drawn", () -> drawn("parade") == 1 && drawn("dentist") == 1 && drawn("milk") == 1);
  }

  @Test
  void theEventsRefusedLeaveTheOthersAndOneNotice() {
    calendar.state = State.REFUSED;
    open(EVENTS + REMINDERS + FILES);
    awaitTitles("dentist", "milk");
    awaitNotices(Kind.SYSTEM_CALENDAR);
    assertEquals("orgami may not read your calendars", notice(Kind.SYSTEM_CALENDAR).title());
  }

  @ParameterizedTest
  @EnumSource(names = {"NOT_ASKED", "REFUSED", "NOT_AVAILABLE", "FAILED"})
  void theRemindersHaveANoticeOfTheirOwn(State state) {
    reminders.state = state;
    open(EVENTS + REMINDERS);
    awaitTitles("parade");
    awaitNotices(Kind.SYSTEM_REMINDERS);
    Banner told = notice(Kind.SYSTEM_REMINDERS);
    assertTrue(told.title().toLowerCase(Locale.ROOT).contains("reminders of the system"));
    assertEquals(state == State.NOT_ASKED ? 1 : 0, told.actions().size());
    assertEquals(
        state,
        HeadlessFx.call(
            () -> others.source(CalendarSource.Kind.SYSTEM_REMINDERS).stateProperty().get()));

    change(EVENTS);
    awaitNotices();
  }

  /** Who has named files knows why. */
  @Test
  void aSystemWithoutCalendarsIsNoNewsBesideFiles() {
    calendar.state = State.NOT_AVAILABLE;
    reminders.state = State.NOT_AVAILABLE;
    open(EVENTS + REMINDERS + FILES);
    awaitTitles("dentist");
    await("opened", () -> reminders.opened() == 1 && calendar.calls.contains("open"));
    assertEquals(List.of(), notices());

    change(EVENTS + REMINDERS);
    awaitNotices(Kind.SYSTEM_CALENDAR, Kind.SYSTEM_REMINDERS);
    change(EVENTS + REMINDERS + FILES);
    awaitNotices();
  }

  @Test
  void aSourceThatThrowsLeavesTheOthers() {
    reminders.broken = true;
    open(EVENTS + REMINDERS + FILES);
    awaitTitles("parade", "dentist");
    awaitNotices(Kind.SYSTEM_REMINDERS);

    reminders.broken = false;
    calendar.broken = true;
    run(CommandId.REFRESH_CALENDARS);
    awaitTitles("dentist", "milk");
    awaitNotices(Kind.SYSTEM_CALENDAR);
  }

  @Test
  void aSourceThatTakesItsTimeKeepsNobodyWaiting() {
    calendar.gate = new CountDownLatch(1);
    open(EVENTS + REMINDERS + FILES);
    awaitTitles("dentist", "milk");
    calendar.gate.countDown();
    awaitTitles("parade", "dentist", "milk");
  }

  @Test
  void aDryRunReadsTheFilesOnly() {
    open(EVENTS + REMINDERS + FILES + "safety.dry_run = true\n");
    awaitTitles("dentist");
    assertEquals(List.of(), calendar.calls);
    assertEquals(List.of(), reminders.calls);

    // Its end is no wish to be asked.
    reminders.state = State.NOT_ASKED;
    change(EVENTS + REMINDERS + FILES);
    awaitNotices(Kind.SYSTEM_REMINDERS);
    assertEquals(0, reminders.asked());
  }

  // --- The questions of the system ---------------------------------------------

  @Test
  void aStartAsksNothingAndTheNoticeDoes() {
    reminders.state = State.NOT_ASKED;
    open(REMINDERS);
    awaitNotices(Kind.SYSTEM_REMINDERS);
    assertEquals(0, reminders.asked());
    run(CommandId.REFRESH_CALENDARS);
    await("opened again", () -> reminders.opened() == 2);
    assertEquals(0, reminders.asked());

    HeadlessFx.run(notice(Kind.SYSTEM_REMINDERS).actions().getFirst().run());
    awaitTitles("milk");
    assertEquals(1, reminders.asked());
    assertEquals(List.of(), notices());
  }

  /** Each of the two has its own trial: one that ended the application leaves the other. */
  @Test
  void remindersThatEndedTheApplicationStayOffUntilTheUserAsks() {
    CompletableFuture<Object> tried = new CompletableFuture<>();
    // Neither ended nor closed, as by a process that is gone.
    new NativeTrials(files.data(), "1.0.0")
        .begin(NativePart.SYSTEM_REMINDERS, true, tried::complete);
    tried.orTimeout(1, TimeUnit.MINUTES).join();
    open(EVENTS + REMINDERS);
    awaitTitles("parade");
    awaitNotices(Kind.SYSTEM_REMINDERS);
    run(CommandId.REFRESH_CALENDARS);
    await("events read again", () -> Collections.frequency(calendar.calls, "events") == 2);
    assertEquals(List.of(), reminders.calls);

    HeadlessFx.run(notice(Kind.SYSTEM_REMINDERS).actions().getFirst().run());
    awaitTitles("parade", "milk");
    awaitNotices();
  }

  @Test
  void twoQuestionsAreNeverThereAtOnce() throws InterruptedException {
    calendar.state = State.NOT_ASKED;
    reminders.state = State.NOT_ASKED;
    calendar.question = new CountDownLatch(1);
    reminders.question = new CountDownLatch(1);
    open("");
    change(EVENTS + REMINDERS + FILES);
    await("the first question", () -> asked() == 1);
    // The files wait for no answer, and nothing that happens brings the second question.
    awaitTitles("dentist");
    calendar.change();
    reminders.change();
    run(CommandId.REFRESH_CALENDARS);
    pause();
    assertEquals(1, asked());

    boolean eventsFirst = calendar.calls.contains("ask");
    (eventsFirst ? calendar.question : reminders.question).countDown();
    await("the second question", () -> asked() == 2);
    (eventsFirst ? reminders.question : calendar.question).countDown();
    awaitTitles("parade", "dentist", "milk");
    assertEquals(2, asked());
  }

  @Test
  void whatIsTurnedOffWhileItWaitsIsNotAsked() {
    calendar.state = State.NOT_ASKED;
    reminders.state = State.NOT_ASKED;
    calendar.question = new CountDownLatch(1);
    open("");
    change(EVENTS);
    await("the first question", () -> asked() == 1);
    change(EVENTS + REMINDERS);
    await("on", () -> others.source(CalendarSource.Kind.SYSTEM_REMINDERS).isOn());
    change(EVENTS);
    await("off", () -> !others.source(CalendarSource.Kind.SYSTEM_REMINDERS).isOn());
    calendar.question.countDown();
    awaitTitles("parade");
    await("closed", () -> reminders.calls.contains("close"));
    assertEquals(0, reminders.asked());
  }

  private int asked() {
    return Collections.frequency(calendar.calls, "ask") + reminders.asked();
  }

  // --- The commands ------------------------------------------------------------

  @Test
  void theToggleHidesThemAllAndIsRemembered() {
    open(EVENTS + REMINDERS + FILES);
    awaitTitles("parade", "dentist", "milk");
    int before = readings();
    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    awaitTitles();
    assertEquals(List.of(), HeadlessFx.call(others::allReminders));
    assertFalse(HeadlessFx.call(() -> window.state().systemEvents()));
    await("none drawn", () -> drawn("parade") + drawn("milk") + drawn("dentist") == 0);

    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    awaitTitles("parade", "dentist", "milk");
    assertTrue(HeadlessFx.call(() -> window.state().systemEvents()));
    assertEquals(before, readings());
  }

  @Test
  void theCommandReadsEachSourceThatIsOnOnceMore() throws InterruptedException {
    open(EVENTS + REMINDERS);
    awaitTitles("parade", "milk");
    List<String> events = List.copyOf(calendar.calls);
    List<String> tasks = List.copyOf(reminders.calls);
    calendar.with(PARADE, event("Zqx fair", "Zqx town"));
    reminders.with(MILK, SystemReminder.onDay("Zqx bread", TODAY, "Zqx errands"));
    run(CommandId.REFRESH_CALENDARS);
    awaitTitles("parade", "fair", "milk", "bread");
    pause();
    assertEquals(
        List.of("open", "events"), calendar.calls.subList(events.size(), calendar.calls.size()));
    assertEquals(
        List.of("open", "reminders"),
        reminders.calls.subList(tasks.size(), reminders.calls.size()));

    change(REMINDERS + FILES);
    awaitTitles("dentist", "milk", "bread");
    await("closed", () -> calendar.calls.getLast().equals("close"));
    int closed = calendar.calls.size();
    write("Zqx baker");
    run(CommandId.REFRESH_CALENDARS);
    awaitTitles("baker", "milk", "bread");
    assertEquals(closed, calendar.calls.size());
  }

  @Test
  void theEndOfASleepReadsThemAgain() throws InterruptedException {
    open(EVENTS + REMINDERS);
    awaitTitles("parade", "milk");
    int before = readings();
    clock.set("2024-02-29T14:06");
    others.wake().look();
    pause();
    assertEquals(before, readings());

    calendar.with(event("Zqx fair", "Zqx town"));
    reminders.with();
    clock.set("2024-02-29T15:05");
    others.wake().look();
    awaitTitles("fair");
    assertEquals(before + 2, readings());
  }

  // --- The calendars -----------------------------------------------------------

  @Test
  void theCalendarsOfEverySourceAreKnownAlsoThoseHidden() {
    CalendarInfo town =
        new CalendarInfo(
            "Zqx town",
            Optional.empty(),
            Optional.empty(),
            CalendarInfo.Kind.EVENTS,
            Origin.SYSTEM);
    CalendarInfo errands =
        new CalendarInfo(
            "Zqx errands",
            Optional.of("Zqx account"),
            Optional.empty(),
            CalendarInfo.Kind.REMINDERS,
            Origin.SYSTEM);
    calendar.withCalendars(town);
    reminders.withCalendars(errands);
    open(EVENTS + REMINDERS + "calendar.hidden_calendars = [\"Zqx town\"]\n");
    await("calendars", () -> others.calendars().equals(List.of(town, errands)));
    change(REMINDERS);
    await("one", () -> others.calendars().equals(List.of(errands)));
  }

  /** A file may have both: it is then there twice, once for each. */
  @Test
  void aFileHasRemindersAndCalendarsToo() {
    files.write(
        home.resolveSibling("tasks.ics"),
        ("BEGIN:VCALENDAR\r\nBEGIN:VTODO\r\nDUE:20240229\r\nSUMMARY:Zqx rent\r\nEND:VTODO\r\n"
                + "BEGIN:VEVENT\r\nDTSTART:20240229\r\nSUMMARY:Zqx fair\r\nEND:VEVENT\r\n"
                + "END:VCALENDAR\r\n")
            .getBytes(StandardCharsets.UTF_8));
    open(FILES + REMINDERS);
    awaitTitles("dentist", "fair", "milk", "rent");
    await(
        "calendars",
        () ->
            others.calendars().stream()
                .filter(one -> one.origin() == Origin.FILE)
                .map(one -> one.name() + " " + one.kind())
                .toList()
                .equals(List.of("home EVENTS", "tasks EVENTS", "tasks REMINDERS")));
    change(REMINDERS);
    await("none", () -> others.calendars().isEmpty());
  }

  @Test
  void theNamesHideEventsAndRemindersAlike() {
    open(EVENTS + REMINDERS + FILES + "calendar.hidden_calendars = [\"Zqx errands\", \"home\"]\n");
    awaitTitles("parade");
    await("both read", () -> readings() == 2);
    int before = readings();
    change(
        EVENTS + REMINDERS + FILES + "calendar.system_calendars = [\"Zqx account/Zqx errands\"]");
    awaitTitles("milk");
    change(EVENTS + REMINDERS + FILES + "calendar.hidden_calendars = [\"Zqx town\"]\n");
    awaitTitles("dentist", "milk");
    assertEquals(before, readings());
  }

  // --- One item of several calendars -------------------------------------------

  /** What has the same title in several calendars, with their names. */
  private List<List<String>> places() {
    return Stream.concat(
            others.between(TODAY, TODAY).stream().map(SystemEvent::calendars),
            others.reminders(TODAY, TODAY).stream().map(SystemReminder::calendars))
        .map(all -> all.stream().map(FoundIn::calendar).toList())
        .toList();
  }

  private void awaitPlaces(List<List<String>> wanted) {
    try {
      await("places", () -> places().equals(wanted));
    } catch (AssertionError e) {
      assertEquals(wanted, HeadlessFx.call(this::places));
      throw e;
    }
  }

  @Test
  void whatSeveralCalendarsHaveIsOneItem() {
    calendar.with(PARADE, event("zqx  Parade", "Zqx school"));
    reminders.with(MILK, SystemReminder.onDay("Zqx milk", TODAY, "Zqx family"));
    write("Zqx parade");
    String on = EVENTS + REMINDERS + FILES;
    open(on);
    awaitPlaces(
        List.of(List.of("Zqx town", "Zqx school", "home"), List.of("Zqx errands", "Zqx family")));
    assertEquals(3, HeadlessFx.call(others::merged));
    assertEquals(1, HeadlessFx.call(others::allReminders).size());
    await("drawn", () -> drawn("arade") == 1 && drawn("milk") == 1);
    int before = readings();

    change(on + "calendar.merge_duplicates = false\n");
    awaitPlaces(
        List.of(
            List.of("Zqx town"),
            List.of("Zqx school"),
            List.of("home"),
            List.of("Zqx errands"),
            List.of("Zqx family")));
    assertEquals(0, HeadlessFx.call(others::merged));
    // The strip of the whole days has no room for all five.
    await("drawn apart", () -> drawn("arade") > 1);

    change(on + "calendar.hidden_calendars = [\"Zqx town\", \"Zqx errands\"]\n");
    awaitPlaces(List.of(List.of("Zqx school", "home"), List.of("Zqx family")));
    assertEquals(1, HeadlessFx.call(others::merged));

    change(
        on
            + "calendar.hidden_calendars = "
            + "[\"Zqx town\", \"Zqx school\", \"home\", \"Zqx errands\", \"Zqx family\"]\n");
    awaitPlaces(List.of());
    change(on);
    await("one again", () -> others.merged() == 3);
    assertEquals(before, readings());

    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    assertEquals(0, HeadlessFx.call(others::merged));
  }

  @Test
  void aHolidayOfThePreferencesIsNeverOneWithAnEvent() {
    calendar.with(event("Leap day", "Zqx town"));
    open(EVENTS + "agenda.holiday = [{ name = \"Leap day\", date = \"02-29\" }]\n");
    await("both", () -> others.between(TODAY, TODAY).size() == 2);
    List<SystemEvent> both = HeadlessFx.call(() -> others.between(TODAY, TODAY));
    assertEquals(1, both.stream().filter(SystemEvent::holiday).count());
    assertTrue(both.stream().allMatch(one -> one.also().isEmpty()));
    assertEquals(0, HeadlessFx.call(others::merged));
  }

  // --- The reminders -----------------------------------------------------------

  @Test
  void thoseThatAreDoneAreReadWhenTheyAreWanted() {
    LocalDate before = TODAY.minusDays(60);
    SystemReminder now =
        SystemReminder.onDay("Zqx done", TODAY, "Zqx errands").withDone(Optional.of(TODAY));
    SystemReminder old =
        SystemReminder.onDay("Zqx old", before, "Zqx errands").withDone(Optional.of(before));
    reminders.with(MILK, now, old);
    open(REMINDERS);
    awaitTitles("milk");
    assertEquals(1, reminders.read());
    assertEquals(DayReminders.Rule.DEFAULT, HeadlessFx.call(others::rule));
    await("not drawn", () -> drawn("milk") == 1 && drawn("Zqx done") == 0);

    change(REMINDERS + "calendar.reminders.show_done = true\ncalendar.reminders.late_days = 2\n");
    await("rule", () -> others.rule().equals(new DayReminders.Rule(true, 2)));
    awaitTitles("milk", "done");
    await("drawn", () -> drawn("Zqx done") == 1);
    int read = reminders.read();
    await("old", () -> others.reminders(before, before).size() == 1);
    assertEquals(read + 1, reminders.read());

    change(REMINDERS);
    awaitTitles("milk");
    await("not drawn any more", () -> drawn("Zqx done") == 0);
    assertEquals(read + 1, reminders.read());
  }

  /** The rule is that of the calendar too: how long a late one stays on today. */
  @Test
  void theRuleReachesTheCalendar() {
    reminders.with(SystemReminder.onDay("Zqx late", TODAY.minusDays(10), "Zqx errands"));
    open(REMINDERS);
    await("late today", () -> drawn("Zqx late") == 1);
    change(REMINDERS + "calendar.reminders.late_days = 3\n");
    await("no more", () -> drawn("Zqx late") == 0);
    change(REMINDERS + "calendar.reminders.late_days = 20\n");
    await("again", () -> drawn("Zqx late") == 1);
  }

  // --- Nothing leaves the screen -----------------------------------------------

  @Test
  void noFileAndNoLogHasATextOfThem() throws IOException {
    SystemEvent full =
        new SystemEvent(
            "Zqx parade",
            TODAY.atTime(9, 0),
            TODAY.atTime(10, 0),
            false,
            "Zqx town",
            Optional.empty(),
            Optional.of("Zqx place"),
            false,
            Optional.of("Zqx account"),
            Optional.of("Zqx notes"),
            Optional.of("https://example.org/zqx"));
    calendar.with(full);
    calendar.withCalendars(
        new CalendarInfo(
            "Zqx town",
            Optional.of("Zqx account"),
            Optional.empty(),
            CalendarInfo.Kind.EVENTS,
            Origin.SYSTEM));
    open(EVENTS + REMINDERS + FILES);
    awaitTitles("parade", "dentist", "milk");
    calendar.broken = true;
    reminders.broken = true;
    run(CommandId.REFRESH_CALENDARS);
    awaitTitles("dentist");
    awaitNotices(Kind.SYSTEM_CALENDAR, Kind.SYSTEM_REMINDERS);
    change("");
    await("all off", () -> !others.onProperty().get());
    Log.sendTo(Optional.empty());
    log.close();

    try (Stream<Path> logs = Files.walk(files.data().resolve("logs"))) {
      String said =
          String.join("", logs.filter(Files::isRegularFile).map(path -> text(path)).toList());
      assertTrue(said.contains("SYSTEM_EVENTS") && said.contains("SYSTEM_REMINDERS"), said);
    }
    try (Stream<Path> paths = Files.walk(directory)) {
      assertEquals(
          List.of(home),
          paths
              .filter(Files::isRegularFile)
              .filter(path -> text(path).toLowerCase(Locale.ROOT).contains(MARKER))
              .toList());
    }
  }
}
