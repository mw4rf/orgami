package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.image.PixelReader;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem;
import orgami.app.model.ListItem.BlockTitle;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.EventRow;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.SidebarItem;
import orgami.app.platform.NativePart;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
import orgami.store.FileLook;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * The events of the calendar of the system in the window, against a fake one (DEC-040). The day is
 * Thursday 29 February 2024, at 14:05. Every text of an event has a word that is nowhere else.
 */
@ExtendWith(HeadlessFx.class)
class SystemEventsTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final Duration PATIENCE = Duration.ofSeconds(8);
  private static final String MARKER = "zqx";
  private static final String ON = "calendar.system_events = true\n";
  private static final String ORG =
      """
      * TODO Walk
      <2024-02-29 Thu 10:00-11:00>
      * Fair
      <2024-02-29 Thu>
      """;

  private static final SystemEvent DENTIST =
      SystemEvent.timed(
          "Zqx dentist",
          TODAY.atTime(10, 30),
          TODAY.atTime(11, 30),
          "Zqx home",
          Optional.of("#1badf8"),
          Optional.of("Zqx street"));
  private static final SystemEvent HOLIDAY =
      SystemEvent.allDay(
          "Zqx holiday",
          TODAY,
          TODAY.plusDays(1),
          "Zqx days off",
          Optional.of("#cc73e1"),
          Optional.empty());
  private static final SystemEvent NIGHT =
      SystemEvent.timed(
          "Zqx train",
          TODAY.atTime(22, 0),
          TODAY.plusDays(1).atTime(6, 0),
          "Zqx home",
          Optional.empty(),
          Optional.empty());

  @TempDir private Path directory;
  private FakeSystemCalendar calendar = new FakeSystemCalendar();
  private String version = "1.0.0";
  private NativeTrials trials;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private LogFile log;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = TODAY;
    files.write("a.org", ORG);
    calendar.with(DENTIST, HOLIDAY, NIGHT);
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  @AfterEach
  void close() {
    HeadlessFx.run(() -> Clipboard.getSystemClipboard().setContent(new ClipboardContent()));
    trials.close();
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
  }

  // --- Support ---------------------------------------------------------------

  private static <T> T fx(Callable<T> question) {
    if (!Platform.isFxApplicationThread()) {
      return HeadlessFx.call(question);
    }
    try {
      return question.call();
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  private void preferences(String settings) {
    files.preferences(
        settings
            + "\n[ical]\nenabled = true\noutput = "
            + TestWorkspace.quoted(files.root().resolve("orgami.ics"))
            + "\ninclude = \"done or not done\"\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");
  }

  private void open(String settings, Language language, WindowState state) {
    preferences(settings);
    Messages messages = Messages.load(language);
    session = files.session(Optional.empty());
    trials = new NativeTrials(files.data(), version);
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              TestWorkspace.PANES,
              messages,
              new Commands(messages, Map.of()),
              state);
      workbench =
          new Workbench(
              window,
              session,
              TestWorkspace.background(),
              messages,
              (_, _, _, _) -> {},
              calendar,
              Optional.of(trials));
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
    awaitList();
    // The calendar needs the room to have two chips beside each other.
    run(CommandId.TOGGLE_INSPECTOR);
  }

  private void open(String settings) {
    open(settings, Language.ENGLISH, WindowState.DEFAULT);
  }

  private void change(String settings) {
    preferences(settings);
    session.refresh();
  }

  private AgendaListView list() {
    return workbench.list().list();
  }

  private void awaitList() {
    HeadlessFx.waitUntil(
        "list",
        () ->
            list().statusProperty().get() == AgendaListView.Status.READY
                && list().listProperty().get().size() > 0);
    HeadlessFx.awaitLayout(scene);
  }

  private void show(CommandId view) {
    run(view);
    HeadlessFx.waitUntil(
        "calendar",
        () ->
            workbench.calendar().node().getScene() != null
                && workbench.calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(SystemEventsTest::all))
        : Stream.of(node);
  }

  private static boolean isInSight(Node node) {
    return node == null || node.isVisible() && isInSight(node.getParent());
  }

  private static boolean isEvent(Node node) {
    return node.getStyleClass().contains("event-line")
        || node.getStyleClass().contains("entry-chip")
            && node.getPseudoClassStates().contains(PseudoClass.getPseudoClass("event"));
  }

  /**
   * The events drawn, from the top of the window and from the left, with what a screen reader says
   * of them. The order of the nodes says nothing: a list draws its lines with those that it had, in
   * any order. To be asked on the JavaFX thread.
   */
  private List<Node> drawn() {
    return all(scene.getRoot())
        .filter(node -> isEvent(node) && isInSight(node))
        .sorted(
            Comparator.comparingDouble((Node node) -> placeOf(node).getMinY())
                .thenComparingDouble(node -> placeOf(node).getMinX()))
        .toList();
  }

  private static Bounds placeOf(Node node) {
    return node.localToScene(node.getLayoutBounds());
  }

  private List<String> events() {
    return fx(() -> drawn().stream().map(Node::getAccessibleText).toList());
  }

  private void awaitEvents(int count) {
    try {
      HeadlessFx.waitUntil(count + " events", PATIENCE, () -> drawn().size() == count);
    } catch (AssertionError e) {
      throw new AssertionError(count + " events wanted, drawn: " + events(), e);
    }
    HeadlessFx.awaitLayout(scene);
  }

  /**
   * How many are drawn when a view opens: the evening and the night are out of sight in those with
   * hours, and one that has whole days is there on each day, but once in a week of the month.
   */
  private static int inSight(CommandId view) {
    return switch (view) {
      case SHOW_DAY -> 2;
      case SHOW_MONTH -> 4;
      case SHOW_LIST -> 5;
      default -> 3;
    };
  }

  private Node event(String title) {
    return fx(() ->
        drawn().stream()
            .filter(node -> node.getAccessibleText().contains(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("not drawn")));
  }

  private boolean says(String text) {
    return fx(() -> isSaid(text));
  }

  private boolean isSaid(String text) {
    return all(scene.getRoot())
        .anyMatch(node ->
            node instanceof Labeled label && text.equals(label.getText()) && isInSight(node));
  }

  private Optional<Node> popover() {
    return fx(() ->
        all(scene.getRoot())
            .filter(node -> node.getStyleClass().contains("event-popover"))
            .findFirst());
  }

  private List<Banner> banners() {
    return fx(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.subject().kind() == Banner.Subject.Kind.SYSTEM_CALENDAR)
            .toList());
  }

  private Banner awaitBanner() {
    HeadlessFx.waitUntil(
        "banner",
        () ->
            window.banners().banners().stream()
                .anyMatch(
                    banner -> banner.subject().kind() == Banner.Subject.Kind.SYSTEM_CALENDAR));
    return banners().getFirst();
  }

  /** The files below the directory of the test that have a word of an event, except the setting. */
  private List<Path> filesWithEvents() throws IOException {
    try (Stream<Path> paths = Files.walk(directory)) {
      return paths
          .filter(Files::isRegularFile)
          .filter(path -> text(path).toLowerCase(Locale.ROOT).contains(MARKER))
          .toList();
    }
  }

  private static String text(Path path) {
    try {
      return new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  // --- The preference --------------------------------------------------------

  @Test
  void withoutThePreferenceTheSystemIsAskedNothing() {
    open("");
    show(CommandId.SHOW_WEEK);

    assertEquals(List.of(), calendar.calls);
    assertEquals(List.of(), events());
    assertEquals(List.of(), banners());
    assertFalse(fx(() -> window.commands().get(CommandId.TOGGLE_SYSTEM_EVENTS).present().get()));
  }

  /** Only what the user does may show the question of the system, never a start. */
  @Test
  void theUserIsAskedWhenThePreferenceIsTurnedOnAndNotAtTheStart() {
    calendar.state = State.NOT_ASKED;
    open(ON);
    Banner told = awaitBanner();
    assertEquals("Events of the system are not shown yet", told.title());
    assertEquals(List.of("open"), calendar.calls);

    change("");
    HeadlessFx.waitUntil("closed", () -> calendar.calls.contains("close"));
    change(ON);
    awaitEvents(3);
    assertEquals(List.of("open", "close", "open", "ask", "events"), calendar.calls);
    assertEquals(List.of(), banners());
  }

  @Test
  void theNoticeAsksToo() {
    calendar.state = State.NOT_ASKED;
    open(ON);
    Banner told = awaitBanner();
    HeadlessFx.run(told.actions().getFirst().run());
    awaitEvents(3);

    assertTrue(calendar.calls.contains("ask"));
  }

  @Test
  void turnedOffTheyAreGoneAtOnce() {
    open(ON);
    awaitEvents(3);
    HeadlessFx.click(event("dentist"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(popover().isPresent());

    change("");
    awaitEvents(0);
    assertTrue(popover().isEmpty());
    HeadlessFx.waitUntil("closed", () -> calendar.calls.getLast().equals("close"));
    int before = calendar.calls.size();
    calendar.change();
    HeadlessFx.awaitLayout(scene);
    assertEquals(before, calendar.calls.size());
  }

  @Test
  void onlyTheCalendarsNamedAreShown() {
    open(ON + "calendar.system_calendars = [\"Zqx days off\"]\n");
    awaitEvents(1);
    assertTrue(events().getFirst().contains("holiday"));

    change(ON);
    awaitEvents(3);
  }

  @Test
  void someCalendarsAndTheWholeDaysCanBeLeftOut() {
    open(ON + "calendar.hidden_calendars = [\"Zqx home\"]\n");
    awaitEvents(1);
    assertTrue(events().getFirst().contains("holiday"));

    change(ON + "calendar.all_day_events = false\n");
    awaitEvents(2);
    assertTrue(events().stream().noneMatch(event -> event.contains("holiday")));

    // Both lists at once: what is hidden is hidden.
    change(
        ON
            + "calendar.system_calendars = [\"Zqx home\", \"Zqx days off\"]\n"
            + "calendar.hidden_calendars = [\"Zqx days off\"]\n");
    awaitEvents(2);
    assertTrue(events().stream().noneMatch(event -> event.contains("holiday")));
  }

  @Test
  void theListsCanDoWithoutThem() {
    open(ON);
    awaitEvents(3);
    change(ON + "calendar.events_in_lists = false\n");
    awaitEvents(0);
    assertEquals(2, fx(() -> list().listProperty().get().rows()));

    // The calendar has them all the same.
    show(CommandId.SHOW_WEEK);
    awaitEvents(inSight(CommandId.SHOW_WEEK));
  }

  // --- The states ------------------------------------------------------------

  @ParameterizedTest
  @EnumSource(names = {"REFUSED", "NOT_AVAILABLE"})
  void whyThereAreNoneIsSaidOnce(State state) {
    calendar.state = state;
    open(ON);
    Banner told = awaitBanner();
    assertEquals(
        state == State.REFUSED
            ? "orgami may not read your calendars"
            : "Events of the system cannot be shown",
        told.title());
    HeadlessFx.run(() -> window.banners().clear(Banner.Subject.Kind.SYSTEM_CALENDAR));

    calendar.change();
    HeadlessFx.waitUntil("asked again", () -> calendar.calls.size() == 2);
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(), banners());
    assertEquals(List.of(), events());
    assertEquals(2, fx(() -> list().listProperty().get().rows()));
  }

  @Test
  void allowedInTheSettingsOfTheSystemTheyCome() {
    calendar.state = State.REFUSED;
    open(ON);
    awaitBanner();
    calendar.state = State.ALLOWED;
    calendar.change();
    awaitEvents(3);

    assertEquals(List.of(), banners());
  }

  @Test
  void aCalendarThatFailsLeavesTheEntriesAndNoText() throws IOException {
    calendar.broken = true;
    open(ON);
    assertEquals("The calendar of the system could not be read", awaitBanner().title());
    show(CommandId.SHOW_WEEK);
    assertEquals(List.of(), events());

    calendar.broken = false;
    calendar.change();
    awaitEvents(3);
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
    try (Stream<Path> logs = Files.walk(files.data().resolve("logs"))) {
      assertTrue(
          logs.filter(Files::isRegularFile)
              .anyMatch(path -> text(path).contains("calendar of the system")));
    }
    assertEquals(List.of(), filesWithEvents());
  }

  // --- What ends the process -------------------------------------------------

  private Path record() {
    return files.data().resolve("trial-system-calendar.toml");
  }

  /** Waits until what was asked of the trials is done: they do one thing after the other. */
  private void awaitTrials() {
    CompletableFuture<Object> done = new CompletableFuture<>();
    trials.begin(NativePart.CAPTURE_SHORTCUT, true, done::complete);
    done.orTimeout(1, TimeUnit.MINUTES).join();
  }

  /** Whether the next start of this version finds that the calendar has not survived. */
  private boolean isOnTrial() {
    return Files.exists(record()) && files.read(record()).contains("version = \"1.0.0\"");
  }

  /** The window and the process of the last start are gone, and what they knew. */
  private void end() {
    HeadlessFx.run(() -> window.stage().close());
    trials.close();
    calendar = new FakeSystemCalendar().with(DENTIST, HOLIDAY, NIGHT);
  }

  /** Leaves on disk what was there at a call, as a process does that the call ends. */
  private void dieIn(String call) {
    AtomicReference<String> left = new AtomicReference<>();
    calendar.before =
        now -> {
          awaitTrials();
          if (now.equals(call)) {
            left.compareAndSet(null, files.read(record()));
          }
        };
    open(ON);
    HeadlessFx.waitUntil("call", () -> left.get() != null);
    end();
    files.write(record(), left.get().getBytes(StandardCharsets.UTF_8));
  }

  @ParameterizedTest
  @ValueSource(strings = {"open", "events"})
  void aCalendarThatEndedTheApplicationIsNotCalledUntilTheUserAsks(String call) {
    dieIn(call);

    open(ON);
    assertEquals(
        "The calendar of the system ended orgami last time, and stays off", awaitBanner().title());
    change("");
    HeadlessFx.waitUntil("off", () -> window.banners().banners().isEmpty());
    change(ON);
    Banner told = awaitBanner();
    assertFalse(calendar.calls.contains("open") || calendar.calls.contains("events"));

    HeadlessFx.run(told.actions().getFirst().run());
    awaitEvents(3);
    assertEquals(List.of(), banners());
    HeadlessFx.waitUntil("survived", () -> !isOnTrial());
  }

  @Test
  void anotherVersionTriesAgain() {
    dieIn("events");
    version = "1.0.1";
    open(ON);
    awaitEvents(3);
    assertEquals(List.of(), banners());
  }

  /** The record is there until events were read, and not after: a stop by force is no fault. */
  @Test
  void theRecordStaysUntilEventsWereRead() {
    List<Boolean> onTrial = new CopyOnWriteArrayList<>();
    calendar.before =
        _ -> {
          awaitTrials();
          onTrial.add(isOnTrial());
        };
    open(ON);
    awaitEvents(3);
    HeadlessFx.waitUntil("survived", () -> !isOnTrial());
    assertEquals(List.of(true, true), onTrial.subList(0, 2));
  }

  /** Nothing more is called then, so the application may run for days, and be stopped by force. */
  @ParameterizedTest
  @EnumSource(names = {"NOT_ASKED", "REFUSED", "NOT_AVAILABLE", "FAILED"})
  void anAnswerWithoutEventsEndsTheTrialToo(State state) {
    calendar.state = state;
    open(ON);
    awaitBanner();
    assertTrue(Files.exists(record()));
    HeadlessFx.waitUntil("ended", () -> !isOnTrial());
  }

  @Test
  void withoutARecordTheCalendarIsNotCalled() throws IOException {
    dieIn("open");
    Files.delete(record());
    Files.createDirectory(record());
    open(ON);
    Banner told = awaitBanner();
    assertTrue(told.title().contains("ended orgami last time"), "it cannot be read");
    HeadlessFx.run(told.actions().getFirst().run());
    HeadlessFx.waitUntil(
        "failure",
        () ->
            window.banners().banners().stream()
                .anyMatch(banner ->
                    banner.title().equals("The calendar of the system could not be read")));
    assertEquals(List.of(), calendar.calls);
  }

  /** Neither the dry run nor its end is a wish to be asked by the system. */
  @Test
  void aDryRunCallsNothingAndSaysNothing() {
    calendar.state = State.NOT_ASKED;
    String dry = ON + "safety.dry_run = true\n";
    open(dry);
    show(CommandId.SHOW_WEEK);
    assertEquals(List.of(), calendar.calls);
    assertEquals(List.of(), banners());
    assertFalse(Files.exists(record()));

    change(ON);
    awaitBanner();
    assertEquals(List.of("open"), calendar.calls);

    change(dry);
    HeadlessFx.waitUntil("closed", () -> calendar.calls.contains("close"));
    assertEquals(List.of(), banners());
  }

  // --- The views -------------------------------------------------------------

  @Test
  void theListOfTheDayHasThemAboveItsRows() {
    open(ON);
    awaitEvents(3);
    List<ListItem> items = fx(() -> list().listProperty().get().items());

    assertEquals(
        List.of("Zqx holiday", "Zqx dentist", "Zqx train"),
        items.subList(0, 3).stream().map(item -> ((EventRow) item).title()).toList());
    assertTrue(items.subList(3, items.size()).stream().allMatch(EntryRow.class::isInstance));
    assertEquals(
        "Zqx dentist, Thursday 29 February 2024 10:30–11:30, Zqx street, "
            + "event of the calendar “Zqx home”, not in your files",
        events().get(1));

    // Nothing selects them: not the pointer, not the keyboard, not the command for all.
    HeadlessFx.click(event("dentist"));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(List.of(), fx(() -> workbench.selectedEntriesProperty().get()));
    HeadlessFx.run(list()::requestFocus);
    HeadlessFx.type(KeyCode.HOME);
    assertEquals("Walk", fx(() -> list().selectedRows().getFirst().plainTitle()));
    HeadlessFx.typeShortcut(KeyCode.A);
    assertEquals(2, fx(() -> list().selectedRows().size()));
  }

  @Test
  void theAgendaBesideTheNoteOfADayHasThemToo() {
    open(ON);
    awaitEvents(3);
    run(CommandId.SHOW_DAY_NOTE);
    AgendaListView beside = workbench.dayPage().agenda().list();
    HeadlessFx.waitUntil(
        "events",
        () ->
            beside.listProperty().get().items().stream().filter(EventRow.class::isInstance).count()
                == 3);
  }

  private void choose(String view) {
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    SidebarLines.click(scene, row -> row.key().equals(new SidebarItem.View(view)));
    HeadlessFx.waitUntil(view, () -> list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  /** The lines of the list in short: titles with their counts, events with a mark, entries. */
  private List<String> lines() {
    return fx(() ->
        list().listProperty().get().items().stream()
            .map(item ->
                switch (item) {
                  case GroupTitle title -> title.name() + ": " + title.count();
                  case EventRow row -> "~ " + row.time() + " " + row.title();
                  case EntryRow row -> row.plainTitle();
                  case BlockTitle title -> "[" + title.title() + "]";
                  case ListItem.Notice notice -> notice.text();
                  default -> item.toString();
                })
            .toList());
  }

  private void awaitLines(String... wanted) {
    try {
      HeadlessFx.waitUntil("lines", PATIENCE, () -> lines().equals(List.of(wanted)));
    } catch (AssertionError e) {
      assertEquals(List.of(wanted), lines());
    }
    HeadlessFx.awaitLayout(scene);
  }

  /** The entries are there at once; the events come under their days, two of which had nothing. */
  @Test
  void upcomingHasThemUnderTheirDays() {
    calendar.gate = new CountDownLatch(1);
    calendar.with(
        DENTIST,
        HOLIDAY,
        NIGHT,
        SystemEvent.allDay(
            "Zqx leave",
            TODAY.minusDays(3),
            TODAY.minusDays(1),
            "Zqx home",
            Optional.empty(),
            Optional.empty()),
        SystemEvent.allDay(
            "Zqx last",
            TODAY.plusDays(13),
            TODAY.plusDays(40),
            "Zqx home",
            Optional.empty(),
            Optional.empty()));
    open(ON);
    choose("Upcoming");
    awaitLines("Today, Thursday 29 February 2024: 2 entries", "Walk", "Fair");
    HeadlessFx.run(() -> list().select(row -> row.plainTitle().equals("Walk")));
    calendar.gate.countDown();
    awaitLines(
        "Today, Thursday 29 February 2024: 2 entries, 3 system events",
        "~ All day Zqx holiday",
        "~ 10:30–11:30 Zqx dentist",
        "~ 22:00 Zqx train",
        "Walk",
        "Fair",
        "Tomorrow, Friday 1 March 2024: 2 system events",
        "~ All day Zqx holiday",
        "~ Goes on Zqx train",
        "Wednesday 13 March 2024: 1 system event",
        "~ All day Zqx last");
    assertEquals("Walk", fx(() -> list().selectedRows().getFirst().plainTitle()));
    Snapshots.save("events-upcoming", scene);
    AccessibilityAudit audit = new AccessibilityAudit();
    audit("events-upcoming", audit);
    AccessibilityBaseline.check("events-upcoming", audit);

    HeadlessFx.run(list()::requestFocus);
    HeadlessFx.typeShortcut(KeyCode.A);
    assertEquals(2, fx(() -> list().selectedRows().size()));
    HeadlessFx.click(event("dentist"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(popover().isPresent());
    HeadlessFx.type(KeyCode.ESCAPE);

    calendar.with(HOLIDAY);
    calendar.change();
    awaitLines(
        "Today, Thursday 29 February 2024: 2 entries, 1 system event",
        "~ All day Zqx holiday",
        "Walk",
        "Fair",
        "Tomorrow, Friday 1 March 2024: 1 system event",
        "~ All day Zqx holiday");
    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    awaitLines("Today, Thursday 29 February 2024: 2 entries", "Walk", "Fair");
    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    awaitEvents(2);
    change("");
    awaitLines("Today, Thursday 29 February 2024: 2 entries", "Walk", "Fair");
  }

  /** Without days in the list there is no title to put them under: they say their date. */
  @Test
  void theBlocksOfAViewHaveThoseOfTheirDays() {
    open(
        ON
            + """
            [[view]]
            name = "Mixed"
            [[view.block]]
            title = "Tasks"
            query = "todo:TODO"
            group_by = "day"
            [[view.block]]
            title = "Two days"
            agenda = 2
            group_by = "category"
            [[view.block]]
            title = "Nothing"
            agenda = 2
            query = "todo:DONE"
            group_by = "day"
            """);
    choose("Mixed");
    awaitLines(
        "[Tasks]",
        "Today, Thursday 29 February 2024: 1 entry",
        "Walk",
        "[Two days]",
        "~ 29 Feb – 1 Mar Zqx holiday",
        "~ 29 Feb 10:30–11:30 Zqx dentist",
        "~ 29 Feb – 1 Mar Zqx train",
        "a: 2 entries",
        "Walk",
        "Fair",
        "[Nothing]",
        "No entry",
        "Today, Thursday 29 February 2024: 3 system events",
        "~ All day Zqx holiday",
        "~ 10:30–11:30 Zqx dentist",
        "~ 22:00 Zqx train",
        "Tomorrow, Friday 1 March 2024: 2 system events",
        "~ All day Zqx holiday",
        "~ Goes on Zqx train");
  }

  /** The next day has the end of the night and the second day of the holiday. */
  @Test
  void theListOfAnotherDayHasThoseOfThatDay() {
    open(ON);
    run(CommandId.GO_TODAY);
    awaitEvents(3);
    run(CommandId.GO_FORWARD);
    awaitLines("~ All day Zqx holiday", "~ Goes on Zqx train");
    awaitEvents(2);

    assertTrue(events().getFirst().contains("holiday"));
    assertTrue(events().getLast().contains("train"));
    assertTrue(says("Goes on"));
  }

  @ParameterizedTest
  @EnumSource(names = {"SHOW_DAY", "SHOW_THREE_DAYS", "SHOW_WEEK", "SHOW_MONTH", "SHOW_LIST"})
  void eachViewOfTheCalendarHasThem(CommandId view) {
    open(ON);
    show(view);
    awaitEvents(inSight(view));
    assertEquals("system event", event("dentist").getAccessibleRoleDescription());
    assertTrue(events().stream().allMatch(text -> text.contains("not in your files")), "a legend");

    // They are no entry for a command, are not moved, and are shown and not opened.
    HeadlessFx.click(event("dentist"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(popover().isPresent());
    assertTrue(says("Thursday 29 February 2024 10:30–11:30"));
    assertTrue(says("Place: Zqx street"));
    assertTrue(says("Calendar: Zqx home"));
    assertEquals(List.of(), fx(() -> workbench.selectedEntriesProperty().get()));
    assertTrue(fx(() -> window.commands().get(CommandId.SET_STATE).disabled().get()));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(popover().isEmpty());
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(popover().isPresent(), "the keyboard is on the event again");
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(popover().isEmpty());
  }

  /** What goes over midnight is in the hours of both days, also those out of sight. */
  @Test
  void theNightIsOnBothDays() {
    open(ON);
    show(CommandId.SHOW_WEEK);
    awaitEvents(3);

    assertEquals(
        List.of(0, 0, 0, 2, 1, 0, 0),
        fx(() ->
            workbench.calendar().grid().modelProperty().get().days().stream()
                .map(day ->
                    (int)
                        day.timed().stream()
                            .filter(shown -> shown.key().event().isPresent())
                            .count())
                .toList()));
  }

  @ParameterizedTest
  @EnumSource(names = {"SHOW_WEEK", "SHOW_MONTH"})
  void anEventIsNotMoved(CommandId view) {
    open(ON);
    byte[] before = read("a.org");
    show(view);
    awaitEvents(inSight(view));
    HeadlessFx.drag(event("dentist"), -120, 0);
    HeadlessFx.awaitLayout(scene);

    assertTrue(
        says(
            "This is an event of the calendar of the system. It is only shown here: "
                + "change it in the application that has it."));
    assertEquals(inSight(view), events().size());
    assertArrayEquals(before, read("a.org"));
  }

  /** The year counts entries: it is the same with and without events. */
  @Test
  void theYearDoesNotCountThem() {
    open(ON);
    show(CommandId.SHOW_YEAR);
    List<String> with = days();
    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    show(CommandId.SHOW_YEAR);

    assertFalse(with.isEmpty());
    assertEquals(with, days());
  }

  private List<String> days() {
    return fx(() ->
        all(workbench.calendar().node())
            .map(Node::getAccessibleText)
            .filter(text -> text != null)
            .toList());
  }

  @Test
  void aDayWithEventsOnlyIsInTheListAndIsCountedApart() {
    calendar.with(HOLIDAY);
    open(ON);
    show(CommandId.SHOW_LIST);
    awaitEvents(2);

    assertTrue(says("2 entries, 1 system event"));
    assertTrue(says("1 system event"));
  }

  @Test
  void aChangeToldByTheSystemIsShown() {
    open(ON);
    show(CommandId.SHOW_WEEK);
    awaitEvents(3);
    calendar.with(DENTIST);
    calendar.change();
    awaitEvents(1);

    assertEquals(1, events().size());
  }

  @Test
  void anotherPeriodHasItsOwn() {
    LocalDate later = TODAY.plusMonths(5);
    calendar.with(
        DENTIST,
        SystemEvent.timed(
            "Zqx later",
            later.atTime(9, 0),
            later.atTime(10, 0),
            "Zqx home",
            Optional.empty(),
            Optional.empty()));
    open(ON);
    show(CommandId.SHOW_MONTH);
    awaitEvents(1);
    for (int i = 0; i < 5; i++) {
      show(CommandId.GO_FORWARD);
    }
    awaitEvents(1);
    assertTrue(events().getFirst().contains("later"));
  }

  // --- The command -----------------------------------------------------------

  @Test
  void theCommandHidesThemAndIsRemembered() {
    open(ON);
    awaitEvents(3);
    int calls = calendar.calls.size();
    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    awaitEvents(0);
    assertFalse(fx(() -> window.state().systemEvents()));
    show(CommandId.SHOW_WEEK);
    assertEquals(List.of(), events());
    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    awaitEvents(3);

    assertTrue(fx(() -> window.state().systemEvents()));
    assertFalse(calendar.calls.subList(calls, calendar.calls.size()).contains("open"));
  }

  /** What is closed is an entry; the switch of the closed entries does nothing to an event. */
  @Test
  void theClosedEntriesAreAnotherMatter() {
    open(ON);
    show(CommandId.SHOW_WEEK);
    awaitEvents(3);
    run(CommandId.TOGGLE_CLOSED_ENTRIES);
    awaitEvents(3);
    assertEquals(3, events().size());
  }

  // --- Nothing leaves the screen ---------------------------------------------

  private byte[] read(String name) {
    try {
      return Files.readAllBytes(files.root().resolve(name));
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  private byte[] export() throws IOException {
    Path output = files.root().resolve("orgami.ics");
    Files.deleteIfExists(output);
    run(CommandId.EXPORT_CALENDAR);
    HeadlessFx.waitUntil("export", () -> FileLook.isThere(output));
    HeadlessFx.waitUntil(
        "end", () -> !window.commands().get(CommandId.EXPORT_CALENDAR).disabled().get());
    return read("orgami.ics");
  }

  @Test
  void theFilesTheExportTheLogAndTheDiagnosticsHaveNothingOfThem() throws IOException {
    open("");
    byte[] exported = export();
    change(ON + "calendar.system_calendars = []\n");
    awaitEvents(3);
    for (CommandId view : List.of(CommandId.SHOW_WEEK, CommandId.SHOW_MONTH, CommandId.SHOW_LIST)) {
      show(view);
      awaitEvents(inSight(view));
      HeadlessFx.click(event("dentist"));
      HeadlessFx.awaitLayout(scene);
      HeadlessFx.type(KeyCode.ESCAPE);
    }

    assertArrayEquals(exported, export());
    assertArrayEquals(ORG.getBytes(StandardCharsets.UTF_8), read("a.org"));
    run(CommandId.COPY_DIAGNOSTICS);
    HeadlessFx.waitUntil("copied", () -> Clipboard.getSystemClipboard().getString() != null);
    String diagnostics = fx(() -> Clipboard.getSystemClipboard().getString());
    assertTrue(diagnostics.contains("system_events"), diagnostics);
    assertFalse(diagnostics.toLowerCase(Locale.ROOT).contains(MARKER), diagnostics);
    for (Object shown :
        fx(() ->
            List.of(
                list().listProperty().get().items(),
                workbench.calendar().timeline().modelProperty().get(),
                workbench.calendar().grid().modelProperty().get(),
                workbench.calendar().month().modelProperty().get()))) {
      assertFalse(shown.toString().toLowerCase(Locale.ROOT).contains(MARKER));
    }
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
    assertEquals(List.of(), filesWithEvents());
  }

  // --- For those who do not see, and for the eye -----------------------------

  /** The baselines have nothing of an event: whatever is wrong with one is new. */
  @Test
  void eventsAreNamedAndReadable() {
    open(ON);
    awaitEvents(3);
    AccessibilityAudit audit = new AccessibilityAudit();
    audit("events-today", audit);
    HeadlessFx.click(event("dentist"));
    HeadlessFx.awaitLayout(scene);
    audit("events-popover", audit);
    HeadlessFx.type(KeyCode.ESCAPE);
    for (CommandId view : List.of(CommandId.SHOW_WEEK, CommandId.SHOW_MONTH, CommandId.SHOW_LIST)) {
      show(view);
      awaitEvents(inSight(view));
      audit("events-" + view.action(), audit);
    }
    AccessibilityBaseline.check("events", audit);
  }

  /**
   * The audit knows one colour behind a text; here it is written over stripes, whose worst pixel
   * counts, also under the event that is selected.
   */
  @ParameterizedTest
  @EnumSource
  void aTextIsReadableOverTheStripes(ColorScheme scheme) {
    calendar.with(
        Stream.of("#1badf8", "#cc73e1", "#ffd60a", "#1d1d1f", "#ffffff")
            .map(color ->
                SystemEvent.timed(
                    "Zqx " + color,
                    TODAY.atTime(9, 0),
                    TODAY.atTime(10, 0),
                    "Zqx home",
                    Optional.of(color),
                    Optional.empty()))
            .toArray(SystemEvent[]::new));
    open(ON);
    HeadlessFx.run(() -> scene.getPreferences().setColorScheme(scheme));
    awaitEvents(5);
    assertReadable("list");
    show(CommandId.SHOW_LIST);
    awaitEvents(5);
    assertReadable("days");
    HeadlessFx.click(event("#ffd60a"));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    assertReadable("selected");
  }

  private void assertReadable(String page) {
    HeadlessFx.run(() -> {
      boolean striped = false;
      PixelReader pixels = scene.snapshot(null).getPixelReader();
      for (Node node : drawn()) {
        Bounds place = node.localToScene(node.getLayoutBounds());
        List<Integer> behind = new ArrayList<>();
        // Between the title and what is at the end, there is no text.
        for (int x = (int) (place.getMinX() + place.getWidth() * 0.6);
            x < place.getMinX() + place.getWidth() * 0.75;
            x++) {
          for (int y = (int) place.getMinY() + 6; y < place.getMaxY() - 6; y++) {
            behind.add(pixels.getArgb(x, y));
          }
        }
        // One that has the colour of the page has its outline only.
        striped |= behind.stream().distinct().count() > 1;
        all(node)
            .filter(text -> text instanceof Text && isInSight(text))
            .map(text -> (Color) ((Text) text).getFill())
            .distinct()
            .forEach(fill -> {
              double worst =
                  behind.stream()
                      .mapToDouble(argb -> AccessibilityAudit.ratio(argb(fill), argb))
                      .min()
                      .orElseThrow();
              assertTrue(
                  worst >= 4.5,
                  () -> page + " " + node.getAccessibleText() + " " + fill + " " + worst);
            });
      }
      assertTrue(striped, page);
    });
  }

  private static int argb(Color color) {
    return 0xff000000
        | (int) Math.round(color.getRed() * 255) << 16
        | (int) Math.round(color.getGreen() * 255) << 8
        | (int) Math.round(color.getBlue() * 255);
  }

  private void audit(String page, AccessibilityAudit audit) {
    HeadlessFx.run(() -> {
      audit.readNames(page, scene.getRoot());
      audit.readSizes(page, scene.getRoot());
    });
    audit.measure(page, scene, scene::getRoot);
  }

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    String suffix = "-" + language.name().toLowerCase(Locale.ROOT);
    open(ON, language, WindowState.DEFAULT);
    awaitEvents(3);
    Snapshots.save("events-today" + suffix, scene);
    for (CommandId view : List.of(CommandId.SHOW_WEEK, CommandId.SHOW_MONTH, CommandId.SHOW_LIST)) {
      show(view);
      awaitEvents(inSight(view));
      Snapshots.save("events-" + view.action() + suffix, scene);
    }
    HeadlessFx.click(event("dentist"));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("events-popover" + suffix, scene);
  }

  /** Those of the preferences need no calendar of the system, and are there without a restart. */
  @ParameterizedTest
  @EnumSource(names = {"SHOW_DAY", "SHOW_WEEK", "SHOW_MONTH", "SHOW_LIST"})
  void theHolidaysOfThePreferencesAreOnTheirDays(CommandId view) {
    String holiday = "agenda.holiday = [{ name = \"Leap day\", date = \"02-29\" }]\n";
    open(holiday);
    byte[] before = read("a.org");
    show(view);
    awaitEvents(1);

    assertTrue(events().getFirst().startsWith("Leap day, "), events().toString());
    assertTrue(
        events().getFirst().endsWith("holiday of the preferences, not in your files"),
        events().toString());
    HeadlessFx.click(event("Leap day"));
    HeadlessFx.waitUntil("popover", () -> popover().isPresent());
    assertTrue(says("A holiday of the preferences. It is not in your files."));

    change("");
    awaitEvents(0);
    change(holiday.replace("02-29", "02-28").replace("}]", "}, { name = \"B\", easter = -31 }]"));
    awaitEvents(view == CommandId.SHOW_DAY ? 1 : 2);
    assertArrayEquals(before, read("a.org"));
  }

  @Test
  void aHolidayIsNotMoved() {
    open("agenda.holiday = [{ name = \"Leap day\", date = \"02-29\" }]\n");
    show(CommandId.SHOW_MONTH);
    awaitEvents(1);
    HeadlessFx.drag(event("Leap day"), -120, 0);
    HeadlessFx.awaitLayout(scene);

    assertTrue(says("This is a holiday of the preferences. Change it there."));
  }
}
