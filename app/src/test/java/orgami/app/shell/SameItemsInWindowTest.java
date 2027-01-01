package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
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
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.model.ListItem.ReminderTitle;
import orgami.app.model.SidebarItem;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.FakeSystemReminders;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Tint;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.Subscriptions;
import orgami.engine.preferences.InterfacePreferences;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * An event and a reminder that several calendars have, from the sources to the screen (DEC-053).
 * The calendar of the system and one by its address have the same meeting, and a list of the system
 * and a calendar file the same errand, but for case and blanks. Two more of each are alike in one
 * calendar. The day is Thursday 29 February 2024. Every text has a word that is nowhere else, but
 * for the images.
 */
@ExtendWith(HeadlessFx.class)
class SameItemsInWindowTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final Duration PATIENCE = Duration.ofSeconds(20);
  private static final String MARKER = "zqx";

  private static final String BLUE = "#1badf8";
  private static final String RED = "#d64545";
  private static final String VIOLET = "#cc73e1";
  private static final String GREEN = "#2f9e57";

  private static final String ON =
      "calendar.system_events = true\ncalendar.system_reminders = true\n"
          + "calendar.ics = [\"~/one.ics\"]\n";
  private static final String APART = "calendar.merge_duplicates = false\n";

  @TempDir private Path directory;
  private final FakeSystemCalendar calendar = new FakeSystemCalendar();
  private final FakeSystemReminders reminders = new FakeSystemReminders();
  private final AtomicInteger fetched = new AtomicInteger();

  /** What is at the address. */
  private volatile byte[] published;

  /** The name that the preferences give to the calendar at the address. */
  private String team = "Zqx team";

  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private OtherCalendars others;
  private Scene scene;
  private LogFile log;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = new SettableClock("2024-02-29T09:05", ZoneOffset.UTC);
    files.today = TODAY;
    files.write("a.org", "* TODO Walk\n<2024-02-29 Thu 08:00-09:00>\n");
    sources(
        "Zqx town",
        "Zqx errands",
        "Zqx file",
        "Zqx Standup",
        "Zqx Milk",
        "Zqx Hearing",
        "Zqx Bread");
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  @AfterEach
  void close() {
    Optional.ofNullable(workbench.preferencesWindow())
        .ifPresent(preferences -> HeadlessFx.run(preferences::close));
    change("");
    await("all off", () -> !others.onProperty().get());
    HeadlessFx.run(window.stage()::hide);
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
  }

  // --- Support -----------------------------------------------------------------

  private void sources(
      String town,
      String errands,
      String file,
      String meeting,
      String errand,
      String hearing,
      String bread) {
    calendar
        .withCalendars(info(town, BLUE, CalendarInfo.Kind.EVENTS))
        .with(
            event(meeting, 10, 30, town), event(hearing, 13, 0, town), event(hearing, 13, 0, town));
    reminders
        .withCalendars(info(errands, VIOLET, CalendarInfo.Kind.REMINDERS))
        .with(
            reminder(errand, 12, errands),
            reminder(bread, 15, errands),
            reminder(bread, 15, errands));
    // The same, as another program may write it.
    published =
        ics(
            "BEGIN:VEVENT\nDTSTART:20240229T103000\nDTEND:20240229T113000\nSUMMARY:"
                + other(meeting)
                + "\nEND:VEVENT\n");
    files.write(
        files.home().resolve("one.ics"),
        ics(
            "X-WR-CALNAME:"
                + file
                + "\nX-APPLE-CALENDAR-COLOR:"
                + GREEN
                + "\nBEGIN:VTODO\nDUE:20240229T120000\nSUMMARY:"
                + other(errand)
                + "\nEND:VTODO\n"));
  }

  private static String other(String title) {
    return title.toUpperCase(Locale.ROOT).replace(" ", "  ") + " ";
  }

  private static byte[] ics(String content) {
    return ("BEGIN:VCALENDAR\n" + content + "END:VCALENDAR\n")
        .replace("\n", "\r\n")
        .getBytes(StandardCharsets.UTF_8);
  }

  private static CalendarInfo info(String name, String color, CalendarInfo.Kind kind) {
    return new CalendarInfo(name, Optional.empty(), Optional.of(color), kind, Origin.SYSTEM);
  }

  private static SystemEvent event(String title, int hour, int minute, String calendar) {
    return SystemEvent.timed(
        title,
        TODAY.atTime(hour, minute),
        TODAY.atTime(hour + 1, minute),
        calendar,
        Optional.of(BLUE),
        Optional.empty());
  }

  private static SystemReminder reminder(String title, int hour, String list) {
    return SystemReminder.at(title, TODAY.atTime(hour, 0), list).withColor(Optional.of(VIOLET));
  }

  private AddressCalendar addresses() {
    Fetch fetch =
        _ -> {
          fetched.incrementAndGet();
          return new Fetch.Answer.Fresh(published, Optional.empty(), Optional.empty());
        };
    return new AddressCalendar(() ->
        new AddressCalendar.Reader(
            new Subscriptions(fetch, files.data(), () -> ZoneOffset.UTC), () -> {}));
  }

  /**
   * @param settings none for no other calendar at all
   */
  private void preferences(String settings) {
    files.preferences(
        "workspace.roots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n"
            + settings
            + (settings.isEmpty()
                ? ""
                : "[[calendar.subscription]]\nurl = \"https://zqx.test/zqx.ics?key=zqx\"\nname = \""
                    + team
                    + "\"\ncolor = \""
                    + RED
                    + "\"\n"));
  }

  private void open(String settings) {
    open(settings, TestWorkspace.PANES);
  }

  private void open(String settings, InterfacePreferences appearance) {
    if (appearance != TestWorkspace.PANES) {
      files.layout = Optional.empty();
    }
    preferences(settings);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              appearance,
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
              addresses(),
              Optional.empty());
      others = workbench.otherCalendars();
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
    awaitWindow();
    if (appearance == TestWorkspace.PANES) {
      // The room is for the calendar.
      run(CommandId.TOGGLE_INSPECTOR);
    }
    await("calendars", () -> others.calendars().size() == 4);
  }

  private void change(String settings) {
    preferences(settings);
    session.refresh();
  }

  private void run(CommandId id) {
    await(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    awaitWindow();
  }

  private void awaitWindow() {
    for (int i = 0; i < 3; i++) {
      await("window", workbench::isComplete);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private static void await(String what, BooleanSupplier condition) {
    HeadlessFx.waitUntil(what, PATIENCE, condition);
  }

  /** Everything that the sources were asked for, but the file, which is looked at now and then. */
  private List<Object> asked() {
    return List.of(
        List.copyOf(calendar.calls),
        calendar.calendarReadings.get(),
        List.copyOf(reminders.calls),
        reminders.calendarReadings.get(),
        fetched.get());
  }

  /** What is drawn with a text, in any case. To be asked on the JavaFX thread or not. */
  private List<Node> drawn(Node in, String styleClass, String title) {
    return fx(() ->
        EntryWindow.all(in)
            .filter(node -> node.getStyleClass().contains(styleClass))
            .filter(EntryWindow::isInSight)
            .filter(node -> says(node, title))
            .toList());
  }

  private static boolean says(Node node, String title) {
    return node.getAccessibleText() != null
        && node.getAccessibleText().toLowerCase(Locale.ROOT).contains(title);
  }

  private void awaitDrawn(Node in, String styleClass, String title, int count) {
    await(
        count + " " + title + " as " + styleClass,
        () -> drawn(in, styleClass, title).size() == count);
    HeadlessFx.awaitLayout(scene);
  }

  private Node calendarPage() {
    return workbench.calendar().node();
  }

  private void awaitChips(int meetings, int errands) {
    awaitDrawn(calendarPage(), "entry-chip", "standup", meetings);
    awaitDrawn(calendarPage(), "entry-chip", "milk", errands);
    // Those of one calendar are two, always.
    awaitDrawn(calendarPage(), "entry-chip", "hearing", 2);
    awaitDrawn(calendarPage(), "entry-chip", "bread", 2);
  }

  private void assertColor(String color, Node node) {
    assertEquals(Tint.of(Optional.of(color), Tint.NEUTRAL).style(), fx(node::getStyle));
  }

  private Node chip(String title) {
    return drawn(calendarPage(), "entry-chip", title).getFirst();
  }

  private boolean isSaid(Node in, String text) {
    return EntryWindow.all(in)
        .anyMatch(node ->
            node instanceof Labeled label
                && label.getText() != null
                && label.getText().endsWith(text)
                && EntryWindow.isInSight(label));
  }

  /** Those of a row that are in sight, as "+1". */
  private List<String> more(Node in) {
    return fx(() ->
        EntryWindow.all(in)
            .filter(node -> node.getStyleClass().contains("more-calendars"))
            .filter(EntryWindow::isInSight)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  // --- The popover of an item ----------------------------------------------------

  private List<String> popoverCalendars() {
    return fx(() ->
        EntryWindow.all(scene.getRoot())
            .filter(node -> node.getStyleClass().contains("calendar-of-item"))
            .flatMap(EntryWindow::all)
            .filter(Label.class::isInstance)
            .map(node -> ((Label) node).getText())
            .toList());
  }

  private long popovers() {
    return fx(() ->
        EntryWindow.all(scene.getRoot())
            .filter(node -> node.getStyleClass().contains("event-popover"))
            .count());
  }

  private void assertOpensWith(Node node, String... calendars) {
    HeadlessFx.click(node);
    HeadlessFx.awaitLayout(scene);
    assertEquals(1, popovers());
    assertEquals(List.of(calendars), popoverCalendars());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(0, popovers());
  }

  private static final String[] OF_MEETING = {"Calendar: Zqx town", "Calendar: Zqx team"};
  private static final String[] OF_ERRAND = {"List: Zqx errands", "List: Zqx file"};

  // --- On the pages ----------------------------------------------------------------

  @Test
  void theWeekHasItOnceInTheColourOfTheFirst() {
    open(ON);
    run(CommandId.SHOW_WEEK);
    awaitChips(1, 1);
    assertColor(BLUE, chip("standup"));
    assertColor(VIOLET, chip("milk"));
    for (String name : List.of("zqx town", "zqx team")) {
      assertTrue(says(chip("standup"), name), "a screen reader hears " + name);
    }
    for (String name : List.of("zqx errands", "zqx file")) {
      assertTrue(says(chip("milk"), name), "a screen reader hears " + name);
    }
    assertOpensWith(chip("standup"), OF_MEETING);
    assertOpensWith(chip("milk"), OF_ERRAND);
    assertOpensWith(chip("hearing"));
    HeadlessFx.click(chip("milk"));
    HeadlessFx.type(KeyCode.ESCAPE, KeyCode.ENTER);
    assertEquals(List.of(OF_ERRAND), popoverCalendars());
    HeadlessFx.type(KeyCode.ESCAPE);
  }

  /** Some of the day are drawn and the others are counted: together they are all. */
  @Test
  void theMonthCountsItOnce() {
    open(ON);
    run(CommandId.SHOW_MONTH);
    HeadlessFx.run(() -> window.stage().setHeight(560));
    awaitWindow();
    await("one of each", () -> ofTheMonth() == 7);
    assertTrue(fx(() -> moreOfTheMonth().isPresent()), "some are only counted");
    change(ON + APART);
    await("each", () -> ofTheMonth() == 9);
  }

  private Optional<Integer> moreOfTheMonth() {
    return EntryWindow.all(calendarPage())
        .filter(node -> node.getStyleClass().contains("more-text"))
        .filter(EntryWindow::isInSight)
        .map(node -> Integer.parseInt(((Labeled) node).getText().substring(1)))
        .findFirst();
  }

  private int ofTheMonth() {
    return (int)
            EntryWindow.all(calendarPage())
                .filter(node -> node.getStyleClass().contains("entry-chip"))
                .filter(EntryWindow::isInSight)
                .count()
        + moreOfTheMonth().orElse(0);
  }

  @Test
  void theContinuousListHasItOnceWithTheOthers() {
    open(ON);
    run(CommandId.SHOW_LIST);
    awaitChips(1, 1);
    await("title", () -> isSaid(calendarPage(), "1 entry, 3 system events, 3 system reminders"));
    assertEquals(List.of("+1"), more(chip("milk")));
    assertEquals(List.of(), more(chip("bread")));
    assertOpensWith(chip("standup"), OF_MEETING);
    assertOpensWith(chip("milk"), OF_ERRAND);

    change(ON + APART);
    awaitChips(2, 2);
    await("title", () -> isSaid(calendarPage(), "1 entry, 4 system events, 4 system reminders"));
    assertEquals(List.of(), more(calendarPage()));
  }

  private AgendaListView list() {
    return workbench.list().list();
  }

  private String countOfToday() {
    return list().listProperty().get().items().stream()
        .filter(GroupTitle.class::isInstance)
        .map(item -> ((GroupTitle) item).count())
        .findFirst()
        .orElse("");
  }

  @Test
  void theListOfTheDayHasItOnceWithTheOthers() {
    open(ON);
    await("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    SidebarLines.click(scene, row -> row.key().equals(new SidebarItem.View("Upcoming")));
    awaitWindow();
    await("title", () -> countOfToday().equals("1 entry, 3 system events, 3 system reminders"));
    awaitDrawn(list(), "event-line", "standup", 1);
    awaitDrawn(list(), "event-line", "hearing", 2);
    awaitDrawn(list(), "system-reminder-line", "milk", 1);
    awaitDrawn(list(), "system-reminder-line", "bread", 2);
    Node meeting = drawn(list(), "event-line", "standup").getFirst();
    Node errand = drawn(list(), "system-reminder-line", "milk").getFirst();
    assertEquals(List.of("+1"), more(meeting));
    assertEquals(List.of("+1"), more(errand));
    assertEquals(2, more(list()).size());
    assertOpensWith(meeting, OF_MEETING);
    assertOpensWith(errand, OF_ERRAND);

    change(ON + APART);
    await("title", () -> countOfToday().equals("1 entry, 4 system events, 4 system reminders"));
    awaitDrawn(list(), "event-line", "standup", 2);
    awaitDrawn(list(), "system-reminder-line", "milk", 2);
    assertEquals(List.of(), more(list()));
  }

  @Test
  void theJournalHasItOnceInItsPartAndInItsHours() {
    open(ON, InterfacePreferences.DEFAULTS);
    run(CommandId.SHOW_JOURNAL);
    Node journal = workbench.journalView();
    awaitDrawn(journal, "day-reminder", "milk", 1);
    awaitDrawn(journal, "day-reminder", "bread", 2);
    Node errand = drawn(journal, "day-reminder", "milk").getFirst();
    assertEquals(List.of("+1"), more(errand));
    assertOpensWith(errand, OF_ERRAND);
    if (drawn(journal, "entry-chip", "milk").isEmpty()) {
      run(CommandId.TOGGLE_JOURNAL_HOURS);
    }
    Node hours = workbench.journalView().hours();
    awaitDrawn(hours, "entry-chip", "milk", 1);
    awaitDrawn(hours, "entry-chip", "standup", 1);
    assertOpensWith(drawn(hours, "entry-chip", "milk").getFirst(), OF_ERRAND);
    assertOpensWith(drawn(hours, "entry-chip", "standup").getFirst(), OF_MEETING);

    change(ON + APART);
    awaitDrawn(hours, "entry-chip", "milk", 2);
    awaitDrawn(hours, "entry-chip", "standup", 2);
    awaitDrawn(journal, "day-reminder", "milk", 2);
  }

  /** The lines of the page System Reminders. */
  private List<String> onThePage() {
    return fx(() ->
        workbench.systemRemindersPage().list().listProperty().get().items().stream()
            .map(item ->
                switch (item) {
                  case ReminderTitle title -> "# " + title.name() + ": " + title.count();
                  case ReminderRow row -> row.title().strip() + row.calendar().more();
                  default -> throw new AssertionError(item);
                })
            .toList());
  }

  @Test
  void thePageSystemRemindersHasItInTheGroupOfTheFirst() {
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    await(
        "one",
        () ->
            onThePage()
                .equals(List.of("# Zqx errands: 3", "Zqx Milk+1", "Zqx Bread", "Zqx Bread")));
    Node page = workbench.systemRemindersPage().node();
    awaitDrawn(page, "system-reminder-line", "milk", 1);
    assertOpensWith(drawn(page, "system-reminder-line", "milk").getFirst(), OF_ERRAND);

    change(ON + APART);
    await(
        "two",
        () -> {
          List<String> lines = onThePage();
          return lines.size() == 6
              && lines.contains("# Zqx errands: 3")
              && lines.contains("# Zqx file: 1")
              && lines.stream().noneMatch(line -> line.endsWith("+1"));
        });
  }

  // --- The key ------------------------------------------------------------------------

  @Test
  void theKeyIsFollowedAtOnceAndNoSourceIsReadAgain() {
    open(ON);
    run(CommandId.SHOW_WEEK);
    awaitChips(1, 1);
    List<Object> before = asked();
    for (int i = 0; i < 2; i++) {
      change(ON + APART);
      awaitChips(2, 2);
      assertFalse(says(chip("hearing"), "zqx team"));
      assertEquals(0, fx(others::merged));
      change(ON);
      awaitChips(1, 1);
      assertEquals(2, fx(others::merged));
    }
    assertEquals(before, asked());
  }

  // --- The panel Calendars ----------------------------------------------------------------

  private void tick(String... names) {
    run(CommandId.CALENDARS);
    await("popover", () -> workbench.calendarsPanel().popover().isPresent());
    for (String name : names) {
      HeadlessFx.awaitLayout(scene);
      Node popover = fx(() -> workbench.calendarsPanel().popover().orElseThrow());
      HeadlessFx.click(drawn(popover, "calendar-line", name).getFirst());
    }
    HeadlessFx.type(KeyCode.ESCAPE);
  }

  @Test
  void withoutTheFirstCalendarItIsThatOfTheNextAndWithoutAnyItIsGone() {
    open(ON);
    run(CommandId.SHOW_LIST);
    awaitChips(1, 1);
    List<Object> before = asked();

    tick("zqx town", "zqx errands");
    await("red", () -> isOfOne("standup", "zqx town", RED) && isOfOne("milk", "errands", GREEN));
    awaitDrawn(calendarPage(), "entry-chip", "hearing", 0);
    awaitDrawn(calendarPage(), "entry-chip", "bread", 0);
    assertEquals(List.of(), more(calendarPage()));
    await("title", () -> isSaid(calendarPage(), "1 entry, 1 system event, 1 system reminder"));
    assertOpensWith(chip("standup"));

    tick("zqx team", "zqx file");
    awaitDrawn(calendarPage(), "entry-chip", "standup", 0);
    awaitDrawn(calendarPage(), "entry-chip", "milk", 0);
    awaitDrawn(calendarPage(), "entry-chip", "walk", 1);

    tick("zqx town", "zqx errands", "zqx team", "zqx file");
    awaitChips(1, 1);
    await("both", () -> says(chip("standup"), "zqx team") && says(chip("milk"), "zqx file"));
    assertColor(BLUE, chip("standup"));
    assertColor(VIOLET, chip("milk"));
    assertEquals(List.of("+1"), more(calendarPage()));
    assertEquals(before, asked());
  }

  /** Whether it is drawn once, without the calendar that is hidden. */
  private boolean isOfOne(String title, String hidden, String color) {
    List<Node> all = drawn(calendarPage(), "entry-chip", title);
    return all.size() == 1
        && !says(all.getFirst(), hidden)
        && all.getFirst().getStyle().equals(Tint.of(Optional.of(color), Tint.NEUTRAL).style());
  }

  // --- The holidays of the preferences ---------------------------------------------------------

  @Test
  void aHolidayOfThePreferencesIsNotOneWithTheEvents() {
    calendar.with(
        SystemEvent.allDay(
            "Zqx leap", TODAY, TODAY, "Zqx town", Optional.of(BLUE), Optional.empty()));
    published = ics("BEGIN:VEVENT\nDTSTART;VALUE=DATE:20240229\nSUMMARY:zqx leap\nEND:VEVENT\n");
    open(ON + "agenda.holiday = [{ name = \"Zqx leap\", date = \"02-29\" }]\n");
    run(CommandId.SHOW_WEEK);
    awaitDrawn(calendarPage(), "entry-chip", "zqx leap", 2);
    assertEquals(
        1,
        drawn(calendarPage(), "entry-chip", "zqx leap").stream()
            .filter(node -> says(node, "zqx town") && says(node, "zqx team"))
            .count());
  }

  // --- Nothing leaves the screen -----------------------------------------------------------------

  @Test
  void noLogAndNoOtherFileHasATextOfThem() throws IOException {
    open(ON, InterfacePreferences.DEFAULTS);
    for (CommandId id :
        List.of(
            CommandId.SHOW_WEEK,
            CommandId.SHOW_MONTH,
            CommandId.SHOW_LIST,
            CommandId.SHOW_JOURNAL,
            CommandId.SHOW_SYSTEM_REMINDERS,
            CommandId.SHOW_WEEK)) {
      run(id);
    }
    awaitChips(1, 1);
    HeadlessFx.click(chip("standup"));
    HeadlessFx.type(KeyCode.ESCAPE);
    tick("zqx town");
    run(CommandId.REFRESH_CALENDARS);
    await("read again", () -> fetched.get() == 2);
    calendar.broken = true;
    calendar.change();
    await("a failure is told", () -> window.banners().banners().stream().findFirst().isPresent());
    StateFile states = new StateFile(files.data());
    states.save(fx(window::state));
    states.close();
    HeadlessFx.run(window.stage()::hide);
    Log.sendTo(Optional.empty());
    log.close();

    try (Stream<Path> paths = Files.walk(directory)) {
      List<Path> all = paths.filter(Files::isRegularFile).toList();
      assertTrue(all.stream().anyMatch(path -> path.endsWith("state.toml")), all.toString());
      assertTrue(
          all.stream()
              .filter(path -> path.startsWith(files.data().resolve("logs")))
              .anyMatch(path -> text(path).contains("SYSTEM_EVENTS")));
      // The copy of what is at the address is what it is for.
      assertEquals(
          List.of(files.preferencesFile()),
          all.stream()
              .filter(path -> !path.startsWith(files.data().resolve("calendars")))
              .filter(path -> !path.startsWith(files.home()))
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

  // --- Images
  // --------------------------------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void images(Language language) {
    messages = Messages.load(language);
    boolean french = language == Language.FRENCH;
    team = french ? "Équipe" : "Team";
    sources(
        french ? "Travail" : "Work",
        french ? "Courses" : "Errands",
        french ? "Maison" : "Home",
        french ? "Réunion" : "Standup",
        french ? "Acheter du lait" : "Buy milk",
        french ? "Audience" : "Hearing",
        french ? "Pain" : "Bread");
    String name = "same-items-" + language.name().toLowerCase(Locale.ROOT) + "-";
    open(ON);
    run(CommandId.SHOW_WEEK);
    String meeting = french ? "réunion" : "standup";
    awaitDrawn(calendarPage(), "entry-chip", meeting, 1);
    awaitDrawn(calendarPage(), "entry-chip", french ? "lait" : "milk", 1);
    save(name + "week");
    HeadlessFx.click(chip(meeting));
    save(name + "week-popover");
    assertEquals(2, popoverCalendars().size());
    HeadlessFx.type(KeyCode.ESCAPE);
    run(CommandId.SHOW_LIST);
    awaitDrawn(calendarPage(), "entry-chip", french ? "lait" : "milk", 1);
    save(name + "list");
  }

  private void save(String name) {
    HeadlessFx.run(() -> new Robot().mouseMove(0, 0));
    awaitWindow();
    Snapshots.save(name, scene);
  }
}
