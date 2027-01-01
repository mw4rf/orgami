package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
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
import orgami.app.model.CalendarCheck;
import orgami.app.model.CalendarCheck.Mark;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.model.ListItem.ReminderTitle;
import orgami.app.model.SidebarItem;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminder.Priority;
import orgami.app.session.EditOutcome;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.FakeSystemReminders;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Tint;
import orgami.engine.calendars.SubscriptionState.NotReached;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesChange;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * The demonstration of plan/M16.md from its first step to its last, on both samples and on the
 * demonstration files with the preferences as they are at first: fakes of the system, a calendar
 * file, and a server of the JDK on the loopback interface, which the real fetch asks. Every text of
 * another calendar has a word that is nowhere else, and that no file but the copy of the
 * subscription may have at the end.
 */
@ExtendWith(HeadlessFx.class)
class OtherCalendarsScenarioTest {
  private static final Duration PATIENCE = Duration.ofSeconds(30);
  private static final String MARKER = "zqx";

  private static final String BLUE = "#1badf8";
  private static final String GREEN = "#2f9e57";
  private static final String VIOLET = "#cc73e1";
  private static final String RED = "#d64545";

  /** What the preferences are, and the day, which has few entries of the sample. */
  enum Configuration {
    FIRST(Optional.of(Sample.FIRST), LocalDate.of(2026, 10, 14)),
    SECOND(Optional.of(Sample.SECOND), LocalDate.of(2024, 2, 22)),
    DEFAULTS(Optional.empty(), LocalDate.of(2026, 10, 14));

    private final Optional<Sample> sample;
    private final LocalDate today;

    Configuration(Optional<Sample> sample, LocalDate today) {
      this.sample = sample;
      this.today = today;
    }
  }

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private final FakeSystemCalendar calendar = new FakeSystemCalendar();
  private final FakeSystemReminders reminders = new FakeSystemReminders();
  private final AtomicInteger requests = new AtomicInteger();

  /** Null while nobody answers at the address. */
  private HttpServer server;

  /** That of the server, the same each time it is started; 0 before the first. */
  private int port;

  private LocalDate today;
  private SettableClock clock;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private OtherCalendars others;
  private Scene scene;
  private LogFile log;

  @AfterEach
  void close() {
    HeadlessFx.run(() -> {
      Clipboard.getSystemClipboard().setContent(new ClipboardContent());
      if (workbench != null && workbench.preferencesWindow() != null) {
        workbench.preferencesWindow().close();
      }
      if (window != null) {
        window.stage().hide();
      }
    });
    if (files != null) {
      files.close();
    }
    stopServer();
    Log.sendTo(Optional.empty());
    if (log != null) {
      log.close();
    }
  }

  // --- Support: what there is outside ----------------------------------------------

  /** Everything is between nine and one: the hours draw only what is in sight of them. */
  private void prepare(Configuration with) {
    today = with.today;
    clock = new SettableClock(today + "T09:05", ZoneOffset.UTC);
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = today;
    files.clock = clock;
    with.sample.ifPresentOrElse(
        sample -> sample.copyTo(files),
        () -> {
          files.withDemo();
          files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
        });
    files.write(
        files.home().resolve("zqx.ics"),
        ics("X-WR-CALNAME:Zqx village\n" + event("Zqx fair", 12, "")));

    calendar.state = State.NOT_ASKED;
    calendar
        .withCalendars(
            info("Zqx home", "Zqx cloud", BLUE, CalendarInfo.Kind.EVENTS),
            info("Zqx work", "Zqx cloud", GREEN, CalendarInfo.Kind.EVENTS),
            info("Zqx choir", "Zqx office", VIOLET, CalendarInfo.Kind.EVENTS))
        .with(
            systemEvent("Zqx dentist", 9, "Zqx home", "Zqx cloud", BLUE)
                .withNotes(Optional.of("Zqx notes, first line\nZqx second line"))
                .withAddress(Optional.of("https://example.org/zqx")),
            systemEvent("Zqx review", 10, "Zqx work", "Zqx cloud", GREEN),
            systemEvent("Zqx standup", 11, "Zqx work", "Zqx cloud", GREEN),
            systemEvent("Zqx concert", 10, "Zqx choir", "Zqx office", VIOLET));
    reminders.state = State.NOT_ASKED;
    reminders
        .withCalendars(
            info("Zqx errands", "Zqx cloud", VIOLET, CalendarInfo.Kind.REMINDERS),
            info("Zqx books", "Zqx office", GREEN, CalendarInfo.Kind.REMINDERS))
        .with(
            in("Zqx cloud", SystemReminder.undated("Zqx idea", "Zqx errands")),
            in("Zqx cloud", SystemReminder.at("Zqx milk", today.atTime(12, 0), "Zqx errands"))
                .withPriority(Priority.HIGH)
                .withNotes(Optional.of("Zqx two bottles")),
            in("Zqx cloud", SystemReminder.onDay("Zqx letter", today.minusDays(1), "Zqx errands")),
            in("Zqx office", SystemReminder.undated("Zqx novel", "Zqx books")),
            in("Zqx office", SystemReminder.onDay("Zqx atlas", today.plusDays(2), "Zqx books")));
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  private static SystemReminder in(String account, SystemReminder reminder) {
    return reminder.withAccount(Optional.of(account));
  }

  private static CalendarInfo info(
      String name, String account, String color, CalendarInfo.Kind kind) {
    return new CalendarInfo(name, Optional.of(account), Optional.of(color), kind, Origin.SYSTEM);
  }

  private SystemEvent systemEvent(
      String title, int hour, String calendar, String account, String color) {
    LocalDateTime start = today.atTime(hour, 0);
    return SystemEvent.timed(
            title,
            start,
            start.plusHours(1),
            calendar,
            Optional.of(color),
            Optional.of("Zqx place"))
        .withAccount(Optional.of(account));
  }

  private String event(String title, int hour, String more) {
    DateTimeFormatter stamp = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
    LocalDateTime start = today.atTime(hour, 0);
    return "BEGIN:VEVENT\nDTSTART:"
        + stamp.format(start)
        + "\nDTEND:"
        + stamp.format(start.plusHours(1))
        + "\nSUMMARY:"
        + title
        + "\n"
        + more
        + "END:VEVENT\n";
  }

  private static byte[] ics(String content) {
    return ("BEGIN:VCALENDAR\n" + content + "END:VCALENDAR\n")
        .replace("\n", "\r\n")
        .getBytes(StandardCharsets.UTF_8);
  }

  /** Its standup is that of the calendar of the system, as another program writes it. */
  private byte[] published() {
    return ics(
        "X-WR-CALNAME:Zqx own name\n"
            + event("ZQX  standup", 11, "")
            + event("Zqx retreat", 9, "DESCRIPTION:Zqx bring boots\nURL:https://example.org/zqx2\n")
            + "BEGIN:VTODO\nDUE;VALUE=DATE:"
            + today.format(DateTimeFormatter.BASIC_ISO_DATE)
            + "\nSUMMARY:Zqx parcel\nEND:VTODO\n");
  }

  private void startServer() throws IOException {
    byte[] body = published();
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
    server.createContext(
        "/zqx.ics",
        exchange -> {
          try (exchange) {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
          }
        });
    server.start();
    port = server.getAddress().getPort();
  }

  private void stopServer() {
    if (server != null) {
      server.stop(0);
      server = null;
    }
  }

  private int asked() {
    return Collections.frequency(calendar.calls, "ask");
  }

  // --- Support: the window ------------------------------------------------------------

  private void open() {
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS,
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
              // The one of the application, which reaches the network.
              AddressCalendar.of(files.data(), () -> ZoneOffset.UTC),
              Optional.empty());
      others = workbench.otherCalendars();
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    settle();
  }

  private void settle() {
    for (int i = 0; i < 3; i++) {
      await("window", workbench::isComplete);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private static void await(String what, BooleanSupplier condition) {
    HeadlessFx.waitUntil(what, PATIENCE, condition);
  }

  private boolean isPresent(CommandId id) {
    return fx(() -> window.commands().get(id).present().get());
  }

  private void run(CommandId id) {
    await(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    settle();
  }

  /** Changes the file of the preferences as the window of the preferences does. */
  private void write(PreferencesChange... changes) {
    AtomicReference<EditOutcome> outcome = new AtomicReference<>();
    HeadlessFx.run(() ->
        session.edit(
            session.documentProperty().get().orElseThrow(), List.of(changes), outcome::set));
    await("written", () -> outcome.get() != null);
    assertEquals(EditOutcome.Written.class, outcome.get().getClass());
    settle();
  }

  private static PreferencesChange set(String table, String key, Object value) {
    return new PreferencesChange.Set(PreferencePath.of(table, key), value);
  }

  private Optional<Object> written(String key) {
    return fx(() ->
        session
            .documentProperty()
            .get()
            .orElseThrow()
            .value(PreferencePath.of("calendar", key))
            .map(Object.class::cast));
  }

  private List<Kind> notices() {
    return fx(
        () -> window.banners().banners().stream().map(banner -> banner.subject().kind()).toList());
  }

  private Banner notice(Kind kind) {
    return fx(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.subject().kind() == kind)
            .findFirst()
            .orElseThrow());
  }

  private static boolean says(Node node, String words) {
    return node.getAccessibleText() != null
        && node.getAccessibleText().toLowerCase(Locale.ROOT).contains(words);
  }

  /** What is drawn in a part of the window with a title, in any case. */
  private List<Node> drawn(Node in, String styleClass, String words) {
    return fx(() ->
        EntryWindow.all(in)
            .filter(node -> node.getStyleClass().contains(styleClass))
            .filter(EntryWindow::isInSight)
            .filter(node -> says(node, words))
            .toList());
  }

  private void awaitDrawn(Node in, String styleClass, String words, int count) {
    await(
        count + " " + words + " as " + styleClass,
        () -> drawn(in, styleClass, words).size() == count);
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitChip(String title, int count) {
    awaitDrawn(workbench.calendar().node(), "entry-chip", title, count);
  }

  private Node chip(String title) {
    return drawn(workbench.calendar().node(), "entry-chip", title).getFirst();
  }

  private void assertColor(String color, Node node) {
    assertEquals(Tint.of(Optional.of(color), Tint.NEUTRAL).style(), fx(node::getStyle));
  }

  private boolean hasGroup() {
    return fx(() ->
        workbench.sidebar().rows().stream()
            .anyMatch(row -> row.key() == SidebarItem.Section.CALENDARS));
  }

  private Node panel() {
    run(CommandId.CALENDARS);
    await("panel", () -> workbench.calendarsPanel().popover().isPresent());
    HeadlessFx.awaitLayout(scene);
    return fx(() -> workbench.calendarsPanel().popover().orElseThrow());
  }

  private void tick(String calendar) {
    HeadlessFx.click(drawn(panel(), "calendar-line", calendar).getFirst());
    HeadlessFx.type(KeyCode.ESCAPE);
    settle();
  }

  /** The texts of the popover of an item, from the top; nothing if there is none. */
  private List<String> popover() {
    return fx(() ->
        EntryWindow.all(scene.getRoot())
            .filter(node -> node.getStyleClass().contains("event-popover"))
            .flatMap(EntryWindow::all)
            .filter(Labeled.class::isInstance)
            .map(node -> ((Labeled) node).getText())
            .toList());
  }

  private List<String> popoverOf(Node node) {
    HeadlessFx.click(node);
    HeadlessFx.awaitLayout(scene);
    List<String> texts = popover();
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(List.of(), popover());
    return texts;
  }

  private static void assertHas(List<String> texts, String... wanted) {
    for (String one : wanted) {
      assertTrue(texts.stream().anyMatch(text -> text.contains(one)), one + " in " + texts);
    }
  }

  private boolean isSaid(String words) {
    return fx(() ->
        EntryWindow.all(scene.getRoot())
            .filter(EntryWindow::isInSight)
            .anyMatch(node ->
                node instanceof Labeled label
                    && label.getText() != null
                    && label.getText().startsWith(words)));
  }

  // --- Support: the disk ---------------------------------------------------------------

  private List<Path> tree(Path of) {
    if (!Files.exists(of)) {
      return List.of();
    }
    try (Stream<Path> all = Files.walk(of)) {
      return all.filter(Files::isRegularFile).sorted().toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private List<Path> copies() {
    return tree(files.data().resolve("calendars"));
  }

  private Map<Path, String> orgFiles() {
    Map<Path, String> texts = new TreeMap<>();
    tree(files.root()).stream()
        .filter(file -> file.toString().endsWith(".org"))
        .forEach(file -> texts.put(file, files.read(file)));
    return texts;
  }

  // --- The demonstration -----------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void theDemonstration(Configuration configuration) throws IOException {
    prepare(configuration);
    final Map<Path, String> disk = orgFiles();
    startServer();
    open();

    theWindowIsAsBefore();
    aSubscriptionIsShown();
    theCopyIsShownWhileNobodyAnswers();
    theEventsOfTheSystemAreBesideThem();
    theRemindersOfTheSystemAreShown();
    anItemIsReadAndNotChanged();
    assertTrue(disk.equals(orgFiles()), "an Org file has changed");
    aRefusalLeavesTheOthers();
    theCheckSaysNumbersOnly();
    nothingIsLeftOnTheDisk();
    assertTrue(disk.equals(orgFiles()), "an Org file has changed");
  }

  /** Step 1. The command Calendars… is there too: its panel says what can be connected. */
  private void theWindowIsAsBefore() {
    assertFalse(hasGroup());
    assertEquals(List.of(), fx(others::calendars));
    for (CommandId id :
        List.of(
            CommandId.TOGGLE_SYSTEM_EVENTS,
            CommandId.REFRESH_CALENDARS,
            CommandId.SHOW_SYSTEM_REMINDERS)) {
      assertFalse(isPresent(id), id.name());
    }
    assertTrue(isPresent(CommandId.CHECK_CALENDARS));
    assertTrue(isPresent(CommandId.CALENDARS));
    assertEquals(List.of(), drawn(panel(), "calendar-line", ""));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(List.of(), notices());
    assertEquals(List.of(), calendar.calls);
    assertEquals(List.of(), reminders.calls);
    assertEquals(0, requests.get());
    assertEquals(List.of(), copies());
  }

  /** Step 2. */
  private void aSubscriptionIsShown() {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("url", "http://127.0.0.1:" + port + "/zqx.ics?key=zqx");
    item.put("name", "Zqx team");
    item.put("color", RED);
    item.put("allow_http", true);
    write(new PreferencesChange.Insert(PreferencePath.of("calendar", "subscription"), 0, item));
    run(CommandId.SHOW_WEEK);
    awaitChip("retreat", 1);
    awaitChip("standup", 1);
    assertColor(RED, chip("retreat"));
    assertColor(RED, chip("standup"));
    // One line, though it has events and reminders.
    awaitDrawn(panel(), "calendar-line", "zqx team", 1);
    HeadlessFx.type(KeyCode.ESCAPE);
    await("group", this::hasGroup);
    await("copy", () -> copies().size() == 2);
    Path copy = copies().getFirst();
    assertTrue(copy.getFileName().toString().matches("[0-9a-f]{12}\\.ics"), copy.toString());
    assertEquals(new String(published(), StandardCharsets.UTF_8), files.read(copy));
    assertEquals(1, requests.get());
  }

  /** Step 3. */
  private void theCopyIsShownWhileNobodyAnswers() throws IOException {
    stopServer();
    HeadlessFx.run(window.stage()::hide);
    open();
    run(CommandId.SHOW_WEEK);
    awaitChip("retreat", 1);
    run(CommandId.REFRESH_CALENDARS);
    await("failed", () -> others.subscriptions().getFirst().state() instanceof NotReached);
    fx(() -> {
      others.wake().look();
      return null;
    });
    settle();
    assertEquals(List.of(), notices());
    awaitChip("retreat", 1);

    // The addresses have the clock of the machine; the window has that of the test.
    clock.set(Instant.now().plus(Duration.ofHours(25)));
    others.wake().look();
    await("one notice", () -> notices().equals(List.of(Kind.CALENDAR_SUBSCRIPTIONS)));
    Banner told = notice(Kind.CALENDAR_SUBSCRIPTIONS);
    assertEquals("1 calendar by address could not be read", told.title());
    assertTrue(
        told.text()
            .matches(
                "Zqx team, not reached since .*\\d?\\d:\\d\\d: there is no network, or the server"
                    + " was not reached\\."),
        told.text());
    awaitChip("retreat", 1);
    assertEquals(1, requests.get());

    startServer();
    HeadlessFx.run(told.actions().getFirst().run());
    await("no notice", () -> notices().isEmpty());
    assertEquals(2, requests.get());
    awaitChip("retreat", 1);
    // Back to the day that the window shows.
    clock.set(today.atTime(9, 30).toInstant(ZoneOffset.UTC));
  }

  /** Step 4, and the calendar file, which needs no other source. */
  private void theEventsOfTheSystemAreBesideThem() {
    write(set("calendar", "system_events", true));
    for (String title : List.of("dentist", "review", "standup", "concert", "retreat")) {
      awaitChip(title, 1);
    }
    assertEquals(1, asked());
    assertColor(BLUE, chip("dentist"));
    write(set("calendar", "ics", List.of("~/zqx.ics")));
    awaitChip("fair", 1);

    tick("zqx work");
    awaitChip("review", 0);
    await("hidden", () -> written("hidden_calendars").equals(Optional.of(List.of("Zqx work"))));
    for (String title : List.of("dentist", "concert", "retreat", "fair")) {
      awaitChip(title, 1);
    }
    // The subscription has it too.
    await("red", () -> chip("standup").getStyle().equals(chip("retreat").getStyle()));

    tick("zqx work");
    awaitChip("review", 1);
    await("nothing hidden", () -> written("hidden_calendars").isEmpty());
    assertEquals(1, asked());
  }

  /** Step 5. */
  private void theRemindersOfTheSystemAreShown() {
    write(set("calendar", "system_reminders", true));
    awaitChip("milk", 1);
    assertEquals(1, reminders.asked());
    // The week also has it on its own day, perhaps behind a number.
    run(CommandId.SHOW_DAY);
    awaitChip("milk", 1);
    awaitChip("letter", 1);
    assertTrue(says(chip("letter"), "overdue"), "late on today");

    run(CommandId.SHOW_JOURNAL);
    Node journal = workbench.journalView();
    awaitDrawn(journal, "day-reminder", "milk", 1);
    awaitDrawn(journal, "day-reminder", "letter", 1);
    assertTrue(says(drawn(journal, "day-reminder", "letter").getFirst(), "overdue"));
    awaitDrawn(journal, "day-reminder", "idea", 0);
    if (fx(() -> !EntryWindow.isInSight(workbench.journalView().hours()))) {
      run(CommandId.TOGGLE_JOURNAL_HOURS);
    }
    awaitDrawn(workbench.journalView().hours(), "entry-chip", "milk", 1);

    run(CommandId.SHOW_SYSTEM_REMINDERS);
    List<String> wanted =
        List.of(
            "# Zqx errands",
            "Zqx letter",
            "Zqx milk",
            "Zqx idea",
            "# Zqx books",
            "Zqx atlas",
            "Zqx novel",
            "# Zqx team",
            "Zqx parcel");
    await("the page", () -> onThePage().equals(wanted));
  }

  private List<String> onThePage() {
    return fx(() ->
        workbench.systemRemindersPage().list().listProperty().get().items().stream()
            .map(item ->
                switch (item) {
                  case ReminderTitle title -> "# " + title.name();
                  case ReminderRow row -> row.title().strip();
                  default -> throw new AssertionError("neither a list nor a reminder");
                })
            .toList());
  }

  /** Step 6. */
  private void anItemIsReadAndNotChanged() {
    run(CommandId.SHOW_WEEK);
    awaitChip("dentist", 1);
    awaitChip("milk", 1);
    assertHas(
        popoverOf(chip("dentist")),
        "Zqx dentist",
        "Zqx home (Zqx cloud)",
        "Zqx notes, first line\nZqx second line",
        "https://example.org/zqx");
    assertHas(popoverOf(chip("retreat")), "Zqx bring boots", "https://example.org/zqx2");

    // The keyboard goes back to the reminder, and Enter opens it again.
    popoverOf(chip("milk"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(scene);
    assertHas(
        popover(), "Zqx milk", "Zqx errands (Zqx cloud)", "Priority: high", "Zqx two bottles");
    HeadlessFx.type(KeyCode.ESCAPE);

    for (CommandId id :
        List.of(CommandId.MARK_DONE, CommandId.SCHEDULE, CommandId.OPEN_IN_EDITOR)) {
      assertTrue(fx(() -> window.commands().get(id).disabled().get()), id.name());
    }
    altRight();
    assertTrue(isSaid("This is a reminder of the system"));
    popoverOf(chip("dentist"));
    altRight();
    assertTrue(isSaid("This is an event of the calendar of the system"));
    awaitChip("dentist", 1);
    awaitChip("milk", 1);

    assertHas(popoverOf(chip("standup")), "Calendar: Zqx work (Zqx cloud)", "Calendar: Zqx team");
    awaitChip("standup", 1);
    write(set("calendar", "merge_duplicates", false));
    awaitChip("standup", 2);
    write(set("calendar", "merge_duplicates", true));
    awaitChip("standup", 1);
  }

  private void altRight() {
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.ALT);
      robot.keyType(KeyCode.RIGHT);
      robot.keyRelease(KeyCode.ALT);
    });
    HeadlessFx.awaitLayout(scene);
  }

  /** Step 7. */
  private void aRefusalLeavesTheOthers() {
    run(CommandId.SHOW_DAY);
    awaitChip("dentist", 1);
    calendar.state = State.REFUSED;
    calendar.change();
    await("its notice", () -> notices().equals(List.of(Kind.SYSTEM_CALENDAR)));
    Banner told = notice(Kind.SYSTEM_CALENDAR);
    assertEquals("orgami may not read your calendars", told.title());
    assertTrue(told.text().contains("System Settings, then Privacy & Security, then Calendars"));
    awaitChip("dentist", 0);
    awaitChip("concert", 0);
    for (String title : List.of("retreat", "standup", "fair", "milk", "letter")) {
      awaitChip(title, 1);
    }
    assertEquals(1, asked());
  }

  /** Step 8: as it is after the refusal, and with everything allowed. */
  private void theCheckSaysNumbersOnly() {
    String refused = report();
    for (String line :
        List.of(
            "[failed] Permission: refused, by the user or by whoever manages this computer",
            "[not run] Calendars\n",
            "[ok] Lists: 2 lists, in 2 accounts",
            "[ok] Files: 1 file read; not read: 0",
            "[ok] File 1: 1 event, 0 reminders; everything understood",
            "[ok] Addresses: 1 subscription",
            ": 2 events, 1 reminder; everything understood")) {
      assertTrue(refused.contains(line), line + " in\n" + refused);
    }

    calendar.state = State.ALLOWED;
    calendar.change();
    await("allowed again", () -> notices().isEmpty());
    await("merged", () -> others.merged() == 1);
    String allowed = report();
    for (String line :
        List.of(
            "[ok] Permission: allowed",
            "[ok] Calendars: 3 calendars, in 2 accounts",
            "[ok] Events of 30 days from today: 4 events, read in ",
            "[ok] Reminders: not done: 5; done in the last seven days: 0; not done and without a"
                + " date: 2; read in ",
            "[ok] Shown once for several calendars: 1 item")) {
      assertTrue(allowed.contains(line), line + " in\n" + allowed);
    }
    assertEquals(1, asked());
    assertEquals(1, reminders.asked());
  }

  /** Runs the check with its command, and copies its report with its button. */
  private String report() {
    HeadlessFx.run(window.commands().get(CommandId.CHECK_CALENDARS)::run);
    await("ended", () -> workbench.calendarCheck().checkProperty().get().hasEnded());
    CalendarCheck check = fx(() -> workbench.calendarCheck().checkProperty().get());
    assertTrue(check.lines().stream().noneMatch(line -> line.mark() == Mark.RUNNING));
    Scene preferences = fx(() -> workbench.preferencesWindow().stage().getScene());
    HeadlessFx.awaitLayout(preferences);
    HeadlessFx.run(() ->
        EntryWindow.all(preferences.getRoot())
            .filter(
                node -> node instanceof Button button && "Copy the Report".equals(button.getText()))
            .map(Button.class::cast)
            .findFirst()
            .orElseThrow()
            .fire());
    String report = fx(() -> Clipboard.getSystemClipboard().getString());
    assertEquals(
        check.lines().size(),
        report.lines().filter(line -> line.matches("\\[(ok|failed|not run)] .*")).count(),
        report);
    assertFalse(report.toLowerCase(Locale.ROOT).contains(MARKER), report);
    assertFalse(report.contains("127.0.0.1"), report);
    HeadlessFx.run(() -> workbench.preferencesWindow().close());
    return report;
  }

  /** Step 9. The user wrote the address in the preferences, and the calendar file is theirs. */
  private void nothingIsLeftOnTheDisk() throws IOException {
    write(set("ical", "enabled", true));
    String output = fx(() -> session.stateProperty().get()).preferences().ical().output();
    Path export =
        output.startsWith("~/") ? files.home().resolve(output.substring(2)) : Path.of(output);
    Files.createDirectories(export.getParent());
    run(CommandId.EXPORT_CALENDAR);
    await("exported", () -> Files.exists(export));
    await(
        "its end",
        () ->
            !window.commands().get(CommandId.EXPORT_CALENDAR).disabled().get()
                && scene.lookup(".calendar-status") instanceof Labeled label
                && !label.getText().isEmpty());
    assertTrue(files.read(export).contains("BEGIN:VEVENT"));

    StateFile states = new StateFile(files.data());
    states.save(fx(window::state));
    states.close();
    HeadlessFx.run(window.stage()::hide);
    files.close();
    Log.sendTo(Optional.empty());
    log.close();

    List<Path> all = tree(directory);
    assertTrue(all.contains(files.data().resolve("state.toml")));
    assertTrue(
        files.read(files.data().resolve("logs").resolve("orgami.log")).contains("calendar check"));
    Path copy = copies().getFirst();
    assertEquals(
        Stream.of(files.preferencesFile(), copy, files.home().resolve("zqx.ics")).sorted().toList(),
        all.stream()
            .filter(file -> {
              String text = files.read(file).toLowerCase(Locale.ROOT);
              return text.contains(MARKER) || text.contains("127.0.0.1");
            })
            .toList());
  }
}
