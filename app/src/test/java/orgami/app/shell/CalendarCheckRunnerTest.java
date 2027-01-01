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
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.CalendarCheckPane;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.CalendarCheck;
import orgami.app.model.CalendarCheck.Group;
import orgami.app.model.CalendarCheck.Line;
import orgami.app.model.CalendarCheck.Mark;
import orgami.app.model.CalendarCheck.Part;
import orgami.app.model.CalendarCheck.Said;
import orgami.app.model.CalendarCheck.Step;
import orgami.app.model.CalendarCheckWords;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.NativePart;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminder.Priority;
import orgami.app.platform.SystemVersions;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.FakeSystemReminders;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PreferencePages;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.preferences.PreferencesWindow;
import orgami.engine.calendars.Address;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.Fetch.Answer;
import orgami.engine.calendars.Fetch.Answer.Failed;
import orgami.engine.calendars.Fetch.Answer.Fresh;
import orgami.engine.calendars.Subscriptions;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * The check of the other calendars, against fake ones, files made here and a fetch that answers
 * what a test says. The day is Thursday 29 February 2024. Every text of a calendar, every name and
 * every address has a word that is nowhere else, and that no line of a check may have.
 */
@ExtendWith(HeadlessFx.class)
class CalendarCheckRunnerTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final String MARKER = "zqx";
  private static final String EVENTS = "calendar.system_events = true\n";
  private static final String REMINDERS = "calendar.system_reminders = true\n";
  private static final String FILES = "calendar.ics = [\"~/zqx-calendars\", \"~/zqx-gone.ics\"]\n";
  private static final String TEAM = subscription("team");
  private static final String CLUB = subscription("club");
  private static final String ALL = EVENTS + REMINDERS + FILES + TEAM + CLUB;
  private static final CalendarCheckRunner.Limits PATIENT =
      new CalendarCheckRunner.Limits(
          Duration.ofMinutes(1), Duration.ofMinutes(1), Duration.ofMillis(10));
  private static final SystemVersions VERSIONS =
      new SystemVersions("1.2.3", "25", "25", "Mac OS X 27.0 aarch64");

  @TempDir private Path directory;
  private final FakeSystemCalendar calendar = new FakeSystemCalendar();
  private final FakeSystemReminders reminders = new FakeSystemReminders();

  /** What each host answers. */
  private final Map<String, Answer> answers = new ConcurrentHashMap<>();

  private final AtomicInteger fetched = new AtomicInteger();

  /** What the fetch waits for. */
  private volatile CountDownLatch gate = new CountDownLatch(0);

  /** The time that passes on each thread of a source, as its calls say. */
  private final ThreadLocal<Long> passed = ThreadLocal.withInitial(() -> 0L);

  private LongSupplier nanos = passed::get;
  private Language language = Language.ENGLISH;
  private SettableClock clock;
  private NativeTrials trials;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private OtherCalendars others;
  private CalendarCheckRunner runner;
  private PreferencesWindow preferences;

  /** What was published, in order. */
  private final List<CalendarCheck> published = new CopyOnWriteArrayList<>();

  private LogFile log;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    clock = new SettableClock("2024-02-29T14:05", ZoneOffset.UTC);
    files.clock = clock;
    files.today = TODAY;
    files.write("a.org", "* TODO Walk\n<2024-02-29 Thu 10:00-11:00>\n");
    write("zqx-home.ics", calendar(event("Zqx dentist") + task("Zqx parcel")));
    answers.put("zqx-team.test", fresh(event("Zqx standup") + task("Zqx report")));
    answers.put("zqx-club.test", fresh(event("Zqx match")));
    calendar
        .with(
            event("Zqx parade", TODAY),
            event("Zqx dentist", TODAY),
            event("Zqx fair", TODAY.plusDays(29)),
            event("Zqx too late", TODAY.plusDays(30)))
        .withCalendars(
            info("Zqx town", CalendarInfo.Kind.EVENTS, "Zqx cloud"),
            info("Zqx home", CalendarInfo.Kind.EVENTS, "Zqx cloud"),
            info("Zqx work", CalendarInfo.Kind.EVENTS, "Zqx office"));
    reminders
        .with(
            reminder("Zqx milk", Optional.of(TODAY), Optional.empty()),
            reminder("Zqx idea", Optional.empty(), Optional.empty()),
            reminder("Zqx letter", Optional.of(TODAY), Optional.of(TODAY.minusDays(7))),
            reminder("Zqx old", Optional.of(TODAY), Optional.of(TODAY.minusDays(8))))
        .withCalendars(info("Zqx errands", CalendarInfo.Kind.REMINDERS, "Zqx cloud"));
    calendar.before = call -> takes(call, "events", 48);
    reminders.before = call -> takes(call, "reminders", 1_240);
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  private void takes(String call, String which, long millis) {
    if (call.equals(which)) {
      passed.set(passed.get() + Duration.ofMillis(millis).toNanos());
    }
  }

  @AfterEach
  void close() {
    gate.countDown();
    calendar.gate.countDown();
    reminders.gate.countDown();
    calendar.question.countDown();
    HeadlessFx.run(() -> {
      Clipboard.getSystemClipboard().setContent(new ClipboardContent());
      runner.close();
      if (preferences != null) {
        preferences.stage().hide();
      }
    });
    // The threads that look for changes end with the preferences.
    change("");
    HeadlessFx.waitUntil("all off", () -> !others.onProperty().get());
    HeadlessFx.run(() -> window.stage().hide());
    trials.close();
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
  }

  // --- Support -----------------------------------------------------------------

  private static String subscription(String host) {
    return "[[calendar.subscription]]\nurl = \"https://zqx-"
        + host
        + ".test/zqx.ics?key=zqx\"\nname = \"Zqx "
        + host
        + "\"\n";
  }

  private static CalendarInfo info(String name, CalendarInfo.Kind kind, String account) {
    return new CalendarInfo(name, Optional.of(account), Optional.empty(), kind, Origin.SYSTEM);
  }

  private static SystemEvent event(String title, LocalDate day) {
    return SystemEvent.allDay(
            title, day, day, "Zqx town", Optional.empty(), Optional.of("Zqx place"))
        .withAccount(Optional.of("Zqx cloud"))
        .withNotes(Optional.of("Zqx notes"))
        .withAddress(Optional.of("https://zqx.test/"));
  }

  private static SystemReminder reminder(
      String title, Optional<LocalDate> due, Optional<LocalDate> done) {
    return new SystemReminder(
        title,
        due,
        due.map(_ -> LocalTime.NOON),
        done.isPresent(),
        done,
        Priority.NONE,
        "Zqx errands",
        Optional.of("Zqx cloud"),
        Optional.empty(),
        Optional.of("Zqx notes"),
        Optional.of("https://zqx.test/"));
  }

  private static String calendar(String content) {
    return "BEGIN:VCALENDAR\r\nX-WR-CALNAME:Zqx name\r\n" + content + "END:VCALENDAR\r\n";
  }

  private static String event(String title) {
    return "BEGIN:VEVENT\r\nDTSTART;VALUE=DATE:20240229\r\nSUMMARY:"
        + title
        + "\r\nLOCATION:Zqx place\r\nDESCRIPTION:Zqx notes\r\nEND:VEVENT\r\n";
  }

  private static String task(String title) {
    return "BEGIN:VTODO\r\nDUE;VALUE=DATE:20240229\r\nSUMMARY:" + title + "\r\nEND:VTODO\r\n";
  }

  private static Fresh fresh(String content) {
    return new Fresh(
        calendar(content).getBytes(StandardCharsets.UTF_8), Optional.empty(), Optional.empty());
  }

  private void write(String name, String content) {
    files.write(
        files.home().resolve("zqx-calendars").resolve(name),
        content.getBytes(StandardCharsets.UTF_8));
  }

  private Answer answer(Fetch.Request request) {
    fetched.incrementAndGet();
    try {
      gate.await();
    } catch (InterruptedException e) {
      return Failed.of(Fetch.Kind.TIMEOUT);
    }
    return answers.get(request.address().host());
  }

  private void preferences(String settings) {
    files.preferences(
        "workspace.roots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
  }

  private void change(String settings) {
    preferences(settings);
    session.refresh();
  }

  private void open(String settings) {
    preferences(settings);
    Messages messages = Messages.load(language);
    session = files.session(Optional.empty());
    trials = new NativeTrials(files.data(), "1.0.0");
    AddressCalendar addresses =
        new AddressCalendar(() ->
            new AddressCalendar.Reader(
                new Subscriptions(this::answer, files.data(), () -> ZoneOffset.UTC), () -> {}));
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
              addresses,
              Optional.of(trials));
      others = workbench.otherCalendars();
      runner = runner(true, PATIENT);
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    session.start();
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
    HeadlessFx.run(() -> window.commands().get(CommandId.SHOW_WEEK).run());
  }

  private CalendarCheckRunner runner(boolean packaged, CalendarCheckRunner.Limits limits) {
    CalendarCheckRunner made =
        new CalendarCheckRunner(others, clock, packaged, () -> nanos.getAsLong(), limits);
    made.checkProperty().addListener((_, _, now) -> published.add(now));
    return made;
  }

  private static void await(String what, BooleanSupplier condition) {
    HeadlessFx.waitUntil(what, condition);
  }

  private CalendarCheck end() {
    await("ended", () -> runner.checkProperty().get().hasEnded());
    return HeadlessFx.call(() -> runner.checkProperty().get());
  }

  private CalendarCheck check() {
    HeadlessFx.run(runner::start);
    return end();
  }

  /** The same once every source has given the window what it has. */
  private CalendarCheck settled() {
    await(
        "read",
        () ->
            others.sources().stream()
                .allMatch(one -> !one.isOn() || one.stateProperty().get() != State.OFF));
    return check();
  }

  private static List<String> lines(CalendarCheck check, Part part) {
    CalendarCheckWords words =
        new CalendarCheckWords(Messages.load(Language.ENGLISH), ZoneOffset.UTC);
    return group(check, part).lines().stream()
        .map(line -> line.mark() + " " + words.title(line) + ": " + words.sentence(line))
        .toList();
  }

  private static Group group(CalendarCheck check, Part part) {
    return check.groups().stream().filter(one -> one.part() == part).findFirst().orElseThrow();
  }

  private static Line line(CalendarCheck check, Part part, Step step) {
    return group(check, part).lines().stream()
        .filter(one -> one.step() == step)
        .findFirst()
        .orElseThrow();
  }

  private static String text(Path path) {
    try {
      return Files.readString(path, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private int readings() {
    return Collections.frequency(calendar.calls, "events");
  }

  private int asked() {
    return Collections.frequency(calendar.calls, "ask") + reminders.asked();
  }

  // --- The sources -------------------------------------------------------------

  @Test
  void withEverySourceOffNothingIsRunAndNothingIsCalled() {
    open("");
    CalendarCheck check = check();
    for (Part part : Part.values()) {
      if (part != Part.SHOWN) {
        assertEquals("NOT_RUN In the preferences: off", lines(check, part).getFirst());
        assertTrue(group(check, part).lines().stream().allMatch(one -> one.mark() == Mark.NOT_RUN));
      }
    }
    assertEquals(Mark.NOT_RUN, line(check, Part.SHOWN, Step.MERGED).mark());
    assertEquals(List.of(), calendar.calls);
    assertEquals(List.of(), reminders.calls);
    assertEquals(0, fetched.get());
  }

  @Test
  void everySourceSaysWhatItHas() {
    open(ALL);
    await("shown once", () -> others.merged() == 1);
    CalendarCheck check = settled();
    assertEquals(
        List.of(
            "PASSED In the preferences: on",
            "PASSED Packaged application: yes",
            "PASSED Names of the system: the system knows every name that orgami uses",
            "PASSED Permission: allowed",
            "PASSED Calendars: 3 calendars, in 2 accounts",
            "PASSED Events of 30 days from today: 3 events, read in 48\u00a0ms",
            "PASSED Names without an answer: none"),
        lines(check, Part.SYSTEM_EVENTS));
    assertEquals(
        List.of(
            "PASSED Lists: 1 list, in 1 account",
            "PASSED Reminders: not done: 2; done in the last seven days: 1; not done and without a"
                + " date: 1; read in 1,240\u00a0ms"),
        lines(check, Part.SYSTEM_REMINDERS).subList(4, 6));
    assertEquals(
        List.of(
            "PASSED In the preferences: on",
            "FAILED Files: 1 file read; not read: 1",
            "PASSED File 1: 1 event, 1 reminder; everything understood",
            "FAILED File 2: there is no such file or folder"),
        lines(check, Part.FILES));
    List<String> addresses = lines(check, Part.SUBSCRIPTIONS);
    assertEquals(5, addresses.size());
    assertEquals("PASSED Addresses: 2 subscriptions", addresses.get(1));
    assertTrue(
        addresses.get(2).endsWith(": 1 event, 1 reminder; everything understood"),
        addresses.get(2));
    assertEquals("PASSED Copies on the disk: none was unreadable", addresses.getLast());
    assertEquals(
        "PASSED Shown once for several calendars: 1 item", lines(check, Part.SHOWN).getFirst());

    // The lines came one by one, and the first thing that was said is that it runs.
    assertTrue(published.getFirst().isRunning());
    assertTrue(published.getFirst().lines().stream().anyMatch(one -> one.said() == Said.RUNNING));
    assertTrue(published.size() > 2);
    assertTrue(check.lines().stream().noneMatch(one -> one.mark() == Mark.RUNNING));
  }

  @Test
  void theWindowShowsWhatItShowed() {
    open(EVENTS);
    await("shown", () -> others.between(TODAY, TODAY).size() == 2);
    List<SystemEvent> before =
        HeadlessFx.call(() -> others.source(CalendarSource.Kind.SYSTEM_EVENTS).knownEvents());
    check();
    assertEquals(
        before,
        HeadlessFx.call(() -> others.source(CalendarSource.Kind.SYSTEM_EVENTS).knownEvents()));
  }

  @ParameterizedTest
  @CsvSource({
    "NOT_ASKED, NOT_ASKED",
    "REFUSED, REFUSED",
    "NOT_AVAILABLE, NOT_AVAILABLE",
    "FAILED, NOT_RECORDED"
  })
  void withoutPermissionNothingIsReadAndNothingIsAsked(State state, Said said) {
    calendar.state = state;
    reminders.state = state;
    open(EVENTS + REMINDERS);
    CalendarCheck check = settled();
    for (Part part : List.of(Part.SYSTEM_EVENTS, Part.SYSTEM_REMINDERS)) {
      assertEquals(said, line(check, part, Step.PERMISSION).said());
      assertEquals(Mark.FAILED, line(check, part, Step.PERMISSION).mark());
      assertEquals(
          List.of(Mark.NOT_RUN, Mark.NOT_RUN, Mark.NOT_RUN),
          group(check, part).lines().stream().skip(4).map(Line::mark).toList());
    }
    assertEquals(0, asked());
    assertEquals(0, readings() + reminders.read());
  }

  /** What was given in the settings of the system since is found by the check. */
  @Test
  void aPermissionThatWasGivenMeanwhileIsSeen() {
    calendar.state = State.REFUSED;
    open(EVENTS);
    assertEquals(Said.REFUSED, line(settled(), Part.SYSTEM_EVENTS, Step.PERMISSION).said());
    calendar.state = State.ALLOWED;
    assertEquals(Said.EVENTS, line(check(), Part.SYSTEM_EVENTS, Step.EVENTS).said());
    assertEquals(0, asked());
  }

  @Test
  void whatEndedTheApplicationIsNotCalled() {
    CompletableFuture<Object> tried = new CompletableFuture<>();
    // Neither ended nor closed, as by a process that is gone.
    new NativeTrials(files.data(), "1.0.0")
        .begin(NativePart.SYSTEM_REMINDERS, true, tried::complete);
    tried.orTimeout(1, TimeUnit.MINUTES).join();
    open(REMINDERS);
    assertEquals(Said.ENDED, line(settled(), Part.SYSTEM_REMINDERS, Step.PERMISSION).said());
    assertEquals(List.of(), reminders.calls);
  }

  @Test
  void aNameThatIsMissingIsSaidByItsNumber() {
    calendar.state = State.NOT_AVAILABLE;
    calendar.missing = OptionalInt.of(204);
    open(EVENTS);
    List<String> lines = lines(settled(), Part.SYSTEM_EVENTS);
    assertEquals("FAILED Names of the system: the system does not know name 204", lines.get(2));
    assertEquals("NOT_RUN Permission: not run", lines.get(3));
  }

  @Test
  void calendarsThatCannotBeReadAreNotNone() {
    calendar.unlisted = true;
    reminders.withCalendars();
    calendar.unanswered = Map.of(206, 3L);
    open(EVENTS + REMINDERS);
    CalendarCheck check = settled();
    assertEquals(Said.NOT_LISTED, line(check, Part.SYSTEM_EVENTS, Step.CALENDARS).said());
    assertEquals(Said.EVENTS, line(check, Part.SYSTEM_EVENTS, Step.EVENTS).said());
    assertEquals(
        "FAILED Names without an answer: name 206: 3 times",
        lines(check, Part.SYSTEM_EVENTS).getLast());
    assertEquals(
        "PASSED Lists: 0 lists, in 0 accounts", lines(check, Part.SYSTEM_REMINDERS).get(4));
  }

  @Test
  void aReadingThatThrowsSaysItsClassAndLeavesTheOthers() {
    calendar.broken = true;
    open(EVENTS + REMINDERS);
    CalendarCheck check = settled();
    assertEquals(
        "FAILED Events of 30 days from today: the reading failed after 48\u00a0ms"
            + " (java.io.IOException)",
        lines(check, Part.SYSTEM_EVENTS).get(5));
    assertEquals(Mark.PASSED, line(check, Part.SYSTEM_REMINDERS, Step.REMINDERS).mark());
  }

  @Test
  void aDevelopmentRunSaysSo() {
    open(EVENTS);
    HeadlessFx.run(() -> runner = runner(false, PATIENT));
    assertEquals(Said.NOT_PACKAGED, line(settled(), Part.SYSTEM_EVENTS, Step.PACKAGED).said());
  }

  @Test
  void aDryRunReadsNothingOfTheSystem() {
    open(EVENTS + FILES + "safety.dry_run = true\n");
    CalendarCheck check = settled();
    assertEquals(Said.DRY_RUN, line(check, Part.SYSTEM_EVENTS, Step.SWITCH).said());
    assertEquals(Said.OFF, line(check, Part.SYSTEM_REMINDERS, Step.SWITCH).said());
    assertEquals(Said.FILE, line(check, Part.FILES, Step.FILE).said());
    assertEquals(List.of(), calendar.calls);
  }

  @Test
  void everyFileMayBeInTrouble() {
    write("zqx-home.ics", "Zqx nothing");
    open(FILES);
    assertEquals(
        List.of(
            "PASSED In the preferences: on",
            "FAILED Files: 0 files read; not read: 2",
            "FAILED File 1: it is not a whole iCalendar file",
            "FAILED File 2: there is no such file or folder"),
        lines(settled(), Part.FILES));
  }

  // --- The addresses -----------------------------------------------------------

  @Test
  void everyAddressIsAskedAgainAndTheAnswerIsTheOneThatIsSaid() {
    answers.put("zqx-club.test", Failed.of(Fetch.Kind.NOT_TRUSTED));
    open(TEAM + CLUB);
    await("asked", () -> fetched.get() == 2 && others.addresses().awaited().isEmpty());
    answers.put("zqx-team.test", new Fresh(new byte[] {1}, Optional.empty(), Optional.empty()));
    CalendarCheck check = check();
    assertEquals(4, fetched.get());
    assertEquals(
        List.of(
            "FAILED Subscription 1: what is there is not a calendar",
            "FAILED Subscription 2: not reached since 29 Feb 2024 14:05: the certificate of the"
                + " server is not trusted"),
        // The moment is that of the machine: the clock of the addresses is their own.
        lines(check, Part.SUBSCRIPTIONS).subList(2, 4).stream()
            .map(line -> line.replaceFirst("since .* \\d?\\d:\\d\\d:", "since 29 Feb 2024 14:05:"))
            .toList());
  }

  @Test
  void anAddressThatNeverAnswersIsNotWaitedForForEver() {
    open(TEAM + CLUB);
    await("asked", () -> fetched.get() == 2 && others.addresses().awaited().isEmpty());
    gate = new CountDownLatch(1);
    nanos = System::nanoTime;
    HeadlessFx.run(() ->
        runner =
            runner(
                true,
                new CalendarCheckRunner.Limits(
                    Duration.ofMinutes(1), Duration.ofSeconds(1), Duration.ofMillis(10))));
    CalendarCheck check = check();
    assertEquals(
        List.of(
            "FAILED Subscription 1: no answer yet after 1 seconds",
            "FAILED Subscription 2: no answer yet after 1 seconds",
            "PASSED Copies on the disk: none was unreadable"),
        lines(check, Part.SUBSCRIPTIONS).subList(2, 5));
    // Another check asks for no second answer.
    check();
    assertEquals(4, fetched.get());
  }

  @Test
  void aCopyThatCannotBeReadIsCounted() {
    String key =
        switch (Address.read("https://zqx-team.test/zqx.ics?key=zqx", false)) {
          case Address.Reading.Accepted(Address address) -> address.key();
          case Address.Reading.Refused _ -> throw new AssertionError("refused");
        };
    Path copies = files.data().resolve("calendars");
    files.write(copies.resolve(key + ".ics"), "Zqx".getBytes(StandardCharsets.UTF_8));
    files.write(
        copies.resolve(key + ".toml"),
        "[answer]\nlast_success = \"2024-02-28T10:00:00Z\"\n".getBytes(StandardCharsets.UTF_8));
    open(TEAM);
    assertEquals(
        "FAILED Copies on the disk: 1 copy could not be read",
        lines(settled(), Part.SUBSCRIPTIONS).getLast());
  }

  // --- Two checks --------------------------------------------------------------

  @Test
  void twoChecksAtOnceAreOne() {
    open(ALL);
    await("read", () -> reminders.read() == 1 && readings() >= 1);
    await("shown once", () -> others.merged() == 1);
    await("asked", () -> fetched.get() == 2 && others.addresses().awaited().isEmpty());
    int before = readings();
    int lists = calendar.calendarReadings.get();
    calendar.gate = new CountDownLatch(1);
    HeadlessFx.run(() -> {
      runner.start();
      runner.start();
    });
    await("reads", () -> readings() == before + 1);
    HeadlessFx.run(runner::start);
    calendar.gate.countDown();
    end();
    assertEquals(before + 1, readings());
    assertEquals(lists + 1, calendar.calendarReadings.get());
    assertEquals(2, reminders.read());
    assertEquals(4, fetched.get());

    check();
    assertEquals(before + 2, readings());
    assertEquals(0, asked());
  }

  /** The check ends without it, and the next one waits for the same answer. */
  @Test
  void aSourceThatNeverAnswersEndsNoCheckAndIsNotReadTwice() {
    open(EVENTS + REMINDERS);
    await("read", () -> reminders.read() == 1 && !others.between(TODAY, TODAY).isEmpty());
    int before = readings();
    calendar.gate = new CountDownLatch(1);
    HeadlessFx.run(() ->
        runner =
            runner(
                true,
                new CalendarCheckRunner.Limits(
                    Duration.ofSeconds(2), Duration.ofSeconds(1), Duration.ofMillis(10))));
    CalendarCheck check = check();
    assertEquals(
        List.of(
            "PASSED Calendars: 3 calendars, in 2 accounts",
            "FAILED Events of 30 days from today: no answer yet after 2 seconds",
            "NOT_RUN Names without an answer: not run"),
        lines(check, Part.SYSTEM_EVENTS).subList(4, 7));
    assertEquals(Mark.PASSED, line(check, Part.SYSTEM_REMINDERS, Step.REMINDERS).mark());

    HeadlessFx.run(runner::start);
    calendar.gate.countDown();
    assertEquals(Said.EVENTS, line(end(), Part.SYSTEM_EVENTS, Step.EVENTS).said());
    assertEquals(before + 1, readings());
  }

  @Test
  void aSourceThatIsTurnedOffMeanwhileIsNotRun() {
    calendar.state = State.NOT_ASKED;
    calendar.question = new CountDownLatch(1);
    open("");
    change(EVENTS);
    await("the user is asked", () -> asked() == 1);
    HeadlessFx.run(runner::start);
    change("");
    assertEquals(Mark.NOT_RUN, line(end(), Part.SYSTEM_EVENTS, Step.PERMISSION).mark());
    assertEquals(1, asked());
  }

  // --- The window --------------------------------------------------------------

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(CalendarCheckRunnerTest::all))
        : Stream.of(node);
  }

  /** Every text in and about the control, those for a screen reader too. */
  private static String texts(Node node) {
    return HeadlessFx.call(() ->
        String.join(
            "\n",
            all(node)
                .flatMap(one ->
                    Stream.of(
                        one instanceof Labeled label ? label.getText() : null,
                        one.getAccessibleText(),
                        one.getAccessibleHelp(),
                        one.getId()))
                .filter(Objects::nonNull)
                .toList()));
  }

  /** Opens the preferences as the window does, with the check of the test. */
  private Scene showPreferences() {
    Messages messages = Messages.load(language);
    HeadlessFx.run(() -> {
      preferences =
          new PreferencesWindow(
              session,
              messages,
              window.commands(),
              (_, _, _, _) -> {},
              workbench.calendarSources(),
              workbench.notificationWords(),
              () -> Place.NONE,
              OperatingSystem.MACOS,
              new CalendarCheckPane.Source(
                  runner.checkProperty(),
                  runner::start,
                  check -> CalendarCheckWords.report(check, VERSIONS, ZoneOffset.UTC)));
      preferences.show();
    });
    HeadlessFx.show(preferences.stage(), 980, 1000);
    return HeadlessFx.call(preferences.stage()::getScene);
  }

  private static String copied(Scene scene) {
    HeadlessFx.run(() -> button(scene, 1).fire());
    return HeadlessFx.call(() -> Clipboard.getSystemClipboard().getString());
  }

  private static Button button(Scene scene, int which) {
    return (Button)
        scene.lookup(".calendar-check-head").getParent().lookupAll(".button").stream()
            .toList()
            .get(which);
  }

  private static void assertTellsNothing(String text) {
    String told = text.toLowerCase(Locale.ROOT);
    int at = told.indexOf(MARKER);
    assertTrue(at < 0, () -> text.substring(Math.max(0, at - 60), at + 20));
  }

  /** A word that is in every text of every source is nowhere in what a check says of them. */
  @ParameterizedTest
  @EnumSource
  void noWordOfACalendarIsInACheck(Language spoken) {
    language = spoken;
    write("zqx-broken.ics", "Zqx nothing");
    answers.put("zqx-club.test", Failed.refused(403));
    calendar.unanswered = Map.of(206, 3L);
    open(ALL);
    Scene scene = showPreferences();
    HeadlessFx.run(preferences::checkCalendars);
    CalendarCheck good = end();
    List<String> told = new ArrayList<>(List.of(good.toString(), copied(scene)));
    told.add(texts(scene.lookup(".calendar-check")));

    calendar.broken = true;
    reminders.broken = true;
    answers.put("zqx-team.test", Failed.of(Fetch.Kind.NO_NETWORK));
    CalendarCheck bad = check();
    assertEquals(Said.NOT_READ, line(bad, Part.SYSTEM_EVENTS, Step.EVENTS).said());
    HeadlessFx.awaitLayout(scene);
    told.addAll(List.of(bad.toString(), copied(scene), texts(scene.lookup(".calendar-check"))));
    told.addAll(published.stream().map(CalendarCheck::toString).toList());
    told.forEach(CalendarCheckRunnerTest::assertTellsNothing);
    assertTrue(told.get(1).contains("Subscription 2"), told.get(1));
    // The calendars themselves have it.
    assertTrue(
        HeadlessFx.call(() -> others.subscriptions().getFirst().name())
            .toLowerCase(Locale.ROOT)
            .contains(MARKER));

    Path logged = files.data().resolve("logs").resolve("orgami.log");
    await("logged", () -> Files.exists(logged) && text(logged).split("check, SHOWN").length == 3);
    assertTellsNothing(text(logged));
    assertTrue(text(logged).contains("calendar check, SYSTEM_EVENTS: SWITCH PASSED ON, "));
    assertEquals(0, asked());
  }

  @Test
  void theButtonRunsItAndTheReportIsEnglishInAFrenchWindow() {
    language = Language.FRENCH;
    open(EVENTS + FILES);
    Scene scene = showPreferences();
    HeadlessFx.run(() -> PreferencePages.show(scene, "calendar/others"));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      assertEquals("Vérifier les calendriers", button(scene, 0).getText());
      assertEquals("Copier le rapport", button(scene, 1).getText());
      assertTrue(button(scene, 1).isDisabled());
      button(scene, 0).fire();
      assertTrue(button(scene, 1).isDisabled());
    });
    end();
    String shown = texts(scene.lookup(".calendar-check"));
    assertTrue(shown.contains("Calendrier du système"), shown);
    assertTrue(shown.contains("3 événements, en 48\u00a0ms"), shown);
    assertTrue(shown.contains("Réussi"), shown);

    String report = copied(scene);
    assertTrue(
        report.startsWith("orgami 1.2.3, Mac OS X 27.0 aarch64, 2024-02-29 14:05\n"), report);
    assertTrue(
        report.contains("[ok] Events of 30 days from today: 3 events, read in 48 ms\n"), report);
    assertTrue(report.contains("[failed] File 2: there is no such file or folder\n"), report);
    assertTrue(report.contains("Calendars by address\n[not run] In the preferences: off\n"));
    assertEquals(
        "Rapport copié dans le presse-papiers",
        HeadlessFx.call(() -> ((Label) scene.lookup(".calendar-check-status")).getText()));
  }

  @Test
  void theCommandOpensThePageAndRunsIt() {
    open("");
    HeadlessFx.run(() -> {
      var command = window.commands().get(CommandId.CHECK_CALENDARS);
      assertTrue(command.present().get());
      assertFalse(command.disabled().get());
      command.run();
    });
    await("ended", () -> workbench.calendarCheck().checkProperty().get().hasEnded());
    Stage stage = HeadlessFx.call(() -> workbench.preferencesWindow().stage());
    HeadlessFx.awaitLayout(HeadlessFx.call(stage::getScene));
    HeadlessFx.run(() -> {
      assertTrue(stage.isShowing());
      assertEquals(5, stage.getScene().getRoot().lookupAll(".calendar-check-title").size());
      assertTrue(button(stage.getScene(), 0).isFocused());
      stage.hide();
    });
  }

  // --- Images ------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void imagesOfACheck(Language spoken) {
    language = spoken;
    write("zqx-work.ics", calendar(event("Zqx visit")));
    String folder = "calendar.ics = [\"~/zqx-calendars\"]\n";
    open(EVENTS + REMINDERS + folder + TEAM + CLUB);
    await("shown once", () -> others.merged() == 1);
    Scene scene = showPreferences();
    HeadlessFx.run(preferences::checkCalendars);
    CalendarCheck good = end();
    assertTrue(good.lines().stream().allMatch(one -> one.mark() == Mark.PASSED));
    String suffix = spoken == Language.FRENCH ? "-fr" : "-en";
    save("calendar-check-passed" + suffix, scene);

    write("zqx-work.ics", "Zqx nothing");
    calendar.state = State.REFUSED;
    calendar.change();
    reminders.missing = OptionalInt.of(501);
    reminders.state = State.NOT_AVAILABLE;
    reminders.change();
    answers.put("zqx-club.test", Failed.refused(403));
    await(
        "refused",
        () ->
            others.source(CalendarSource.Kind.SYSTEM_EVENTS).stateProperty().get()
                == State.REFUSED);
    await(
        "not there",
        () ->
            others.source(CalendarSource.Kind.SYSTEM_REMINDERS).stateProperty().get()
                == State.NOT_AVAILABLE);
    check();
    save("calendar-check-failed" + suffix, scene);
  }

  private static void save(String name, Scene scene) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save(name, scene);
    // The rest, which is below the window.
    HeadlessFx.run(() -> {
      Node node = scene.lookup(".calendar-check");
      while (!(node instanceof ScrollPane)) {
        node = node.getParent();
      }
      ((ScrollPane) node).setVvalue(1);
    });
    Snapshots.save(name + "-end", scene);
  }
}
