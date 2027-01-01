package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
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
import orgami.app.journal.DayBand;
import orgami.app.model.ListItem;
import orgami.app.model.ListItem.ReminderRow;
import orgami.app.model.ListItem.ReminderTitle;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.NativeTrials;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminder.Priority;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.FakeSystemReminders;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Tint;
import orgami.app.views.SystemRemindersPage;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.Subscriptions;
import orgami.engine.preferences.InterfacePreferences;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * The page of the reminders of the system in the window, and the popover of a reminder wherever one
 * is shown (plan/UI.md §16), against fake sources. Every text is invented.
 */
@ExtendWith(HeadlessFx.class)
class SystemRemindersPageTest {
  /** A Wednesday. */
  private static final LocalDate TODAY = JournalDays.TODAY;

  private static final Duration PATIENCE = Duration.ofSeconds(20);
  private static final String ON = "calendar.system_reminders = true\n";
  private static final String DONE = ON + "calendar.reminders.show_done = true\n";
  private static final String EVENTS = "calendar.system_events = true\n";

  private static final CalendarInfo HOUSE = list("House", "Cloud");
  private static final CalendarInfo ERRANDS = list("Errands", "Cloud");
  private static final CalendarInfo GARDEN = list("Garden", "Cloud");

  @TempDir private Path directory;
  private final FakeSystemCalendar calendar = new FakeSystemCalendar();
  private final FakeSystemReminders reminders = new FakeSystemReminders();
  private final List<URI> opened = new ArrayList<>();

  /** What is at every address; there is no network without it. */
  private volatile Optional<byte[]> published = Optional.empty();

  private TestWorkspace files;
  private NativeTrials trials;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private LogFile log;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    files.write("a.org", "* TODO Walk\nSCHEDULED: <2027-02-03 Wed>\n* TODO Paint\n");
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  @AfterEach
  void close() {
    if (window != null) {
      Optional.ofNullable(workbench.preferencesWindow())
          .ifPresent(preferences -> HeadlessFx.run(preferences::close));
      HeadlessFx.run(window.stage()::hide);
      trials.close();
    }
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
  }

  // --- Support ---------------------------------------------------------------

  private static CalendarInfo list(String name, String account) {
    return new CalendarInfo(
        name, Optional.of(account), Optional.empty(), CalendarInfo.Kind.REMINDERS, Origin.SYSTEM);
  }

  private static SystemReminder in(CalendarInfo list, SystemReminder reminder) {
    return reminder.withAccount(list.account());
  }

  private static SystemReminder undated(String title, CalendarInfo list) {
    return in(list, SystemReminder.undated(title, list.name()));
  }

  private static SystemReminder due(String title, int days, CalendarInfo list) {
    return in(list, SystemReminder.onDay(title, TODAY.plusDays(days), list.name()));
  }

  private static SystemReminder done(String title, int daysAgo, CalendarInfo list) {
    return undated(title, list).withDone(Optional.of(TODAY.minusDays(daysAgo)));
  }

  private void preferences(String settings) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
  }

  private void open(String settings) {
    open(settings, Language.ENGLISH, TestWorkspace.PANES, 1000, 800);
  }

  private void open(
      String settings,
      Language language,
      InterfacePreferences appearance,
      double width,
      double height) {
    if (appearance != TestWorkspace.PANES) {
      files.layout = Optional.empty();
    }
    preferences(settings);
    Messages messages = Messages.load(language);
    session = files.session(Optional.empty());
    trials = new NativeTrials(files.data(), "1.0.0");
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
              Optional.of(trials));
      workbench.setLinkOpener(opened::add);
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
    awaitWindow();
  }

  private AddressCalendar addresses() {
    Fetch fetch =
        _ ->
            published
                .<Fetch.Answer>map(
                    bytes -> new Fetch.Answer.Fresh(bytes, Optional.empty(), Optional.empty()))
                .orElseGet(() -> Fetch.Answer.Failed.of(Fetch.Kind.NO_NETWORK));
    return new AddressCalendar(() ->
        new AddressCalendar.Reader(
            new Subscriptions(fetch, files.data(), () -> ZoneOffset.UTC), () -> {}));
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

  private static void await(String what, java.util.function.BooleanSupplier condition) {
    HeadlessFx.waitUntil(what, PATIENCE, condition);
  }

  private SystemRemindersPage page() {
    return workbench.systemRemindersPage();
  }

  private AgendaListView list() {
    return page().list();
  }

  /** The lines of the page; "> " for a group that is folded, "v " for one that is not. */
  private List<String> lines() {
    return fx(() ->
        !page().list().isVisible()
            ? List.of()
            : list().listProperty().get().items().stream()
                .map(SystemRemindersPageTest::line)
                .toList());
  }

  private static String line(ListItem item) {
    return switch (item) {
      case ReminderTitle title ->
          switch (title.fold()) {
                case NONE -> "# ";
                case OPEN -> "v ";
                case CLOSED -> "> ";
              }
              + title.name()
              + ": "
              + title.count();
      case ReminderRow row ->
          Stream.of(
                  row.time(),
                  row.title(),
                  row.lateness(),
                  row.calendar().first(),
                  row.calendar().more())
              .filter(text -> !text.isEmpty())
              .reduce((a, b) -> a + " | " + b)
              .orElseThrow();
      case ListItem.Notice notice -> "! " + notice.text();
      default -> throw new AssertionError(item);
    };
  }

  private void awaitLines(String... wanted) {
    try {
      await("lines", () -> lines().equals(List.of(wanted)));
    } catch (AssertionError e) {
      assertEquals(List.of(wanted), lines());
      throw e;
    }
    awaitWindow();
  }

  private Stream<Node> shown(Node in, String styleClass) {
    return EntryWindow.all(in)
        .filter(node -> node.getStyleClass().contains(styleClass))
        .filter(EntryWindow::isInSight);
  }

  private Optional<Node> find(Node in, String styleClass, String said) {
    return fx(() ->
        shown(in, styleClass)
            .filter(
                node -> node.getAccessibleText() != null && node.getAccessibleText().contains(said))
            .findFirst());
  }

  private Node row(String title) {
    return find(list(), "system-reminder-line", title)
        .orElseThrow(() -> new AssertionError("not drawn"));
  }

  /** What stands in place of the list, its title first and its button last. */
  private List<String> said() {
    return fx(() ->
        shown(page().node(), "message-pane")
            .filter(pane -> pane.getParent() == page().node())
            .flatMap(pane -> ((javafx.scene.layout.Pane) pane).getChildren().stream())
            .map(node -> ((javafx.scene.control.Labeled) node).getText())
            .toList());
  }

  private void awaitSaid(String title) {
    await("said", () -> !said().isEmpty() && said().getFirst().equals(title));
    awaitWindow();
  }

  private Button button() {
    return fx(() -> (Button) page().node().lookup(".primary-button"));
  }

  // --- The groups ----------------------------------------------------------------

  @Test
  void theGroupsAreTheListsInTheOrderOfTheSourceEachWithTheDatedOnesFirst() {
    reminders
        .withCalendars(ERRANDS, GARDEN, HOUSE)
        .with(
            undated("Curtains", HOUSE),
            in(HOUSE, SystemReminder.at("Call the mill", TODAY.atTime(14, 0), "House")),
            in(HOUSE, SystemReminder.at("Lock", TODAY.atTime(9, 0), "House")),
            due("Lamp", 0, HOUSE),
            due("Paint", 60, HOUSE),
            due("Roof", -400, HOUSE),
            undated("Salt", ERRANDS),
            due("Book", -3, ERRANDS),
            done("Bread", 1, ERRANDS));
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitLines(
        "# Errands: 2",
        "Book | 3 days ago",
        "Salt",
        "# House: 6",
        // Late however long ago it was due: late_days is for today.
        "Roof | 30 Dec 2025",
        "3 Feb 9:00 | Lock",
        "3 Feb 14:00 | Call the mill",
        "3 Feb | Lamp",
        "4 Apr | Paint",
        "Curtains");
    Node title = find(list(), "title-line", "Errands").orElseThrow();
    assertEquals("Errands, 2 system reminders", fx(title::getAccessibleText));
    assertTrue(fx(() -> EntryWindow.isInSight(title.lookup(".list-color"))));
  }

  @Test
  void theAccountIsNamedWhenTwoListsHaveOneName() {
    CalendarInfo other = list("House", "Office");
    reminders
        .withCalendars(HOUSE, other, ERRANDS)
        .with(undated("Lamp", other), undated("Roof", HOUSE), undated("Salt", ERRANDS));
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitLines("# House (Cloud): 1", "Roof", "# House (Office): 1", "Lamp", "# Errands: 1", "Salt");
  }

  @Test
  void oneOfTwoListsIsInTheGroupOfTheFirstAndAHiddenListIsNotShown() {
    reminders
        .withCalendars(ERRANDS, HOUSE, GARDEN)
        .with(undated("Seeds", ERRANDS), undated("Seeds", HOUSE), undated("Rake", GARDEN));
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitLines("# Errands: 1", "Seeds | Errands | +1", "# Garden: 1", "Rake");

    change(ON + "calendar.hidden_calendars = [\"Garden\"]\n");
    awaitLines("# Errands: 1", "Seeds | Errands | +1");
    change(ON + "calendar.hidden_calendars = [\"Garden\", \"Errands\"]\n");
    awaitLines("# House: 1", "Seeds");
    change(ON + "calendar.merge_duplicates = false\n");
    awaitLines("# Errands: 1", "Seeds", "# House: 1", "Seeds", "# Garden: 1", "Rake");
  }

  @Test
  void thoseThatWereDoneLatelyAreFoldedAtTheEnd() {
    reminders
        .withCalendars(ERRANDS, HOUSE)
        .with(
            undated("Salt", ERRANDS),
            done("Fuse", 7, HOUSE),
            done("Milk", 0, ERRANDS),
            done("Tap", 8, HOUSE),
            undated("Nail", HOUSE).withDone(Optional.empty()));
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitLines("# Errands: 1", "Salt");
    change(DONE);
    awaitLines("# Errands: 1", "Salt", "> Done in the last seven days: 2");

    HeadlessFx.click(find(list(), "title-line", "seven days").orElseThrow());
    String[] unfolded = {
      "# Errands: 1",
      "Salt",
      "v Done in the last seven days: 2",
      "3 Feb | Milk | Errands",
      "27 Jan | Fuse | House"
    };
    awaitLines(unfolded);
    assertTrue(fx(() -> row("Milk").getPseudoClassStates().toString().contains("done")));
    assertEquals(
        "Done in the last seven days, 2 system reminders, open",
        fx(find(list(), "title-line", "seven days").orElseThrow()::getAccessibleText));

    // The same with the keyboard, which has no row to be on.
    HeadlessFx.run(list()::requestFocus);
    HeadlessFx.type(KeyCode.LEFT);
    awaitLines("# Errands: 1", "Salt", "> Done in the last seven days: 2");
    HeadlessFx.type(KeyCode.RIGHT);
    awaitLines(unfolded);

    // With nothing to do that is said, and those that were done are there.
    reminders.with(done("Milk", 0, ERRANDS));
    reminders.change();
    awaitLines("! No reminder to do", "v Done in the last seven days: 1", "3 Feb | Milk | Errands");
  }

  // --- Nothing to show -------------------------------------------------------------

  @Test
  void withoutASourceOfRemindersThePageLeadsToThePreferences() {
    open(EVENTS);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitSaid("Reminders of the system are not connected");
    assertEquals("Other Calendars…", said().getLast());
    assertEquals(List.of(), reminders.calls);
    HeadlessFx.click(scene, this::button);
    Stage preferences = workbench.preferencesWindow().stage();
    await("preferences", preferences::isShowing);
    await(
        "setting",
        () ->
            preferences.getScene().getFocusOwner() != null
                && String.valueOf(preferences.getScene().getFocusOwner().getAccessibleText())
                    .contains(
                        Messages.load(Language.ENGLISH)
                            .text("preferences.field.calendar.system_reminders")));
  }

  @Test
  void neverAskedThePageAsks() {
    reminders.state = State.NOT_ASKED;
    reminders.withCalendars(ERRANDS).with(undated("Salt", ERRANDS));
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    // The notice has the button: it is not there twice.
    awaitSaid("Reminders of the system are not shown yet");
    assertEquals(
        List.of("Reminders of the system are not shown yet", "See the notice above."), said());
    closeNotice();
    await("button", () -> said().getLast().equals("Ask for Access"));
    assertEquals(3, said().size());
    assertEquals(0, reminders.asked());
    HeadlessFx.run(page()::focus);
    // The keyboard is on it.
    assertEquals(button(), fx(scene::getFocusOwner));
    HeadlessFx.click(scene, this::button);
    awaitLines("# Errands: 1", "Salt");
    assertEquals(1, reminders.asked());
    assertEquals(List.of(), said());
  }

  @Test
  void refusedThePageSaysWhereToAllowThem() {
    reminders.state = State.REFUSED;
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitSaid("orgami may not read the reminders of the system");
    assertEquals("See the notice above.", said().getLast());
    assertTrue(
        fx(() -> window.banners().banners().getFirst().text()).contains("Privacy & Security"));
    closeNotice();
    await("whole", () -> said().getLast().contains("Privacy & Security"));
    assertEquals(2, said().size(), "no button");
    assertEquals(0, reminders.asked());
  }

  @Test
  void theButtonOfTheNoticeAsksAndThePageFollows() {
    reminders.state = State.NOT_ASKED;
    reminders.afterAsking = State.REFUSED;
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitSaid("Reminders of the system are not shown yet");
    HeadlessFx.click(
        scene,
        () ->
            fx(() ->
                shown(window.banners(), "banner-actions")
                    .flatMap(EntryWindow::all)
                    .filter(Button.class::isInstance)
                    .findFirst()
                    .orElseThrow()));
    awaitSaid("orgami may not read the reminders of the system");
    assertEquals("See the notice above.", said().getLast());
    assertEquals(1, reminders.asked());
  }

  /** Closes the one notice that is there, as the user does. */
  private void closeNotice() {
    assertEquals(1, fx(() -> window.banners().banners().size()));
    HeadlessFx.click(
        scene, () -> fx(() -> shown(window.banners(), "icon-button").findFirst().orElseThrow()));
    await("closed", () -> window.banners().banners().isEmpty());
  }

  // --- Those of files and of addresses -----------------------------------------------

  private static byte[] withTasks(String name, String color, String... titles) {
    StringBuilder text =
        new StringBuilder("BEGIN:VCALENDAR\r\n")
            .append("X-WR-CALNAME:" + name + "\r\nX-APPLE-CALENDAR-COLOR:" + color + "\r\n");
    for (String title : titles) {
      text.append("BEGIN:VTODO\r\nSUMMARY:" + title + "\r\nEND:VTODO\r\n");
    }
    return text.append("END:VCALENDAR\r\n").toString().getBytes(StandardCharsets.UTF_8);
  }

  /** The reminders of the system are off: none of it is asked for. */
  @Test
  void theRemindersOfAFileAndOfAnAddressHaveTheirGroups() {
    files.write(
        files.home().resolve("chores.ics"), withTasks("Chores", "#2F9E57", "Sweep", "Mend"));
    published = Optional.of(withTasks("Choir", "#D64545", "Learn the song"));
    open(
        "calendar.ics = [\"~/chores.ics\"]\n[[calendar.subscription]]\n"
            + "url = \"https://choir.test/choir.ics\"\n");
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    await("two groups", () -> lines().size() == 5);
    List<ReminderTitle> titles =
        fx(() ->
            list().listProperty().get().items().stream()
                .filter(ReminderTitle.class::isInstance)
                .map(ReminderTitle.class::cast)
                .toList());
    assertEquals(
        List.of("# Chores: 2", "# Choir: 1"),
        titles.stream().map(SystemRemindersPageTest::line).toList());
    assertEquals(
        List.of(
            Tint.of(Optional.of("#2f9e57"), Tint.NEUTRAL),
            Tint.of(Optional.of("#d64545"), Tint.NEUTRAL)),
        titles.stream().map(title -> title.tint().orElseThrow()).toList());
    assertEquals(List.of(), said());
    assertEquals(List.of(), reminders.calls);
  }

  /** There is nothing to do, and a source of reminders all the same. */
  @Test
  void aFileOrAnAddressAloneIsASourceOfReminders() {
    files.write(files.home().resolve("chores.ics"), withTasks("Chores", "#2F9E57", "Sweep"));
    open("calendar.ics = [\"~/chores.ics\"]\n");
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitLines("# Chores: 1", "Sweep");

    published = Optional.of(withTasks("Choir", "#D64545", "Learn the song"));
    change("[[calendar.subscription]]\nurl = \"https://choir.test/choir.ics\"\n");
    awaitLines("# Choir: 1", "Learn the song");
    change(
        "calendar.hidden_calendars = [\"Choir\"]\n"
            + "[[calendar.subscription]]\nurl = \"https://choir.test/choir.ics\"\n");
    awaitSaid("No reminder to do");
    assertEquals(List.of(), reminders.calls);
  }

  @Test
  void nothingToDoIsSaidAndHiddenIsAnotherMatter() {
    reminders.withCalendars(ERRANDS).with(done("Milk", 0, ERRANDS));
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitSaid("No reminder to do");
    assertEquals(2, said().size());

    reminders.with(undated("Salt", ERRANDS));
    reminders.change();
    awaitLines("# Errands: 1", "Salt");
    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    awaitSaid("Other calendars are hidden");
    HeadlessFx.click(scene, this::button);
    awaitLines("# Errands: 1", "Salt");

    // Every source is turned off under the page.
    change("");
    awaitSaid("Reminders of the system are not connected");
  }

  // --- The source ------------------------------------------------------------------

  @Test
  void thePageFollowsTheSourceAndKeepsItsPlace() {
    reminders
        .withCalendars(ERRANDS)
        .with(
            IntStream.range(0, 200)
                .mapToObj(i -> due("Task %03d.".formatted(i), i + 1, ERRANDS))
                .toArray(SystemReminder[]::new));
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    await("all", () -> lines().size() == 201);
    awaitWindow();
    HeadlessFx.run(() -> bar().setValue(3_000));
    awaitWindow();
    Node first =
        fx(() ->
            shown(list(), "system-reminder-line")
                .filter(node -> top(node) > top(list()) + 60)
                .min(java.util.Comparator.comparingDouble(SystemRemindersPageTest::top))
                .orElseThrow());
    String title = fx(() -> ((Label) first.lookup(".system-reminder-title")).getText());
    double before = fx(() -> top(first));

    reminders.with(
        Stream.concat(
                Stream.of(undated("Last", ERRANDS), due("First", -1, ERRANDS)),
                IntStream.range(0, 200)
                    .mapToObj(i -> due("Task %03d.".formatted(i), i + 1, ERRANDS)))
            .toArray(SystemReminder[]::new));
    reminders.change();
    await("more", () -> lines().size() == 203);
    awaitWindow();
    assertEquals("First | Yesterday", lines().get(1));
    assertEquals("Last", lines().getLast());
    assertEquals(before, fx(() -> top(row(title))), 1);
  }

  private static double top(Node node) {
    return node.localToScene(node.getLayoutBounds()).getMinY();
  }

  private ScrollBar bar() {
    return (ScrollBar) list().lookup(".scroll-bar");
  }

  /** As the lists of entries: the nodes depend on the height and not on how many there are. */
  @Test
  void twoThousandScrollWithTheNodesOfOneViewport() {
    List<CalendarInfo> lists = List.of(ERRANDS, HOUSE, GARDEN);
    reminders
        .withCalendars(lists.toArray(CalendarInfo[]::new))
        .with(
            IntStream.range(0, 2_000)
                .mapToObj(i -> due("Task " + i, i % 700 - 100, lists.get(i % 3)))
                .toArray(SystemReminder[]::new));
    open(ON);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    await("all", () -> lines().size() == 2_003);
    awaitWindow();
    double rowHeight = fx(() -> ((Region) row("Task")).getHeight());
    int limit = (int) Math.ceil(fx(list()::getHeight) / rowHeight) + 1;
    HeadlessFx.run(list()::requestFocus);
    int most = 0;
    for (int i = 0; i < 60; i++) {
      double place = (i * 37 % 61) / 60.0;
      HeadlessFx.run(() -> bar().setValue(bar().getMax() * place));
      HeadlessFx.awaitLayout(scene);
      // All that exist, hidden ones too.
      most =
          Math.max(
              most,
              fx(() ->
                  (int)
                      EntryWindow.all(list())
                          .filter(node -> node.getStyleClass().contains("system-reminder-line"))
                          .count()));
    }
    assertTrue(most > 10 && most <= limit, most + " rows, not more than " + limit + " fit");

    HeadlessFx.type(KeyCode.HOME);
    HeadlessFx.awaitLayout(scene);
    assertEquals(0, fx(() -> bar().getValue()));
    HeadlessFx.type(KeyCode.PAGE_DOWN, KeyCode.DOWN);
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(() -> bar().getValue()) > rowHeight * 5);
    HeadlessFx.type(KeyCode.END);
    HeadlessFx.awaitLayout(scene);
    assertEquals(fx(() -> bar().getMax()), fx(() -> bar().getValue()));
  }

  // --- No entry ------------------------------------------------------------------------

  @Test
  void nothingIsEverSelectedAndNoCommandApplies() {
    reminders.withCalendars(ERRANDS).with(undated("Salt", ERRANDS), due("Book", -3, ERRANDS));
    open(ON);
    // What was selected in the list before is not the target any more.
    HeadlessFx.run(() -> {
      workbench.list().list().requestFocus();
      workbench.list().list().select(row -> row.plainTitle().equals("Walk"));
    });
    await("selected", () -> workbench.selectedEntriesProperty().get().size() == 1);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitLines("# Errands: 2", "Book | 3 days ago", "Salt");
    assertNothingSelected();
    HeadlessFx.click(row("Salt"));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.run(list()::requestFocus);
    HeadlessFx.typeShortcut(KeyCode.A);
    HeadlessFx.type(KeyCode.DOWN, KeyCode.ENTER, KeyCode.SPACE);
    assertNothingSelected();
    assertTrue(popovers().isEmpty());

    int windows = fx(() -> Window.getWindows().size());
    for (Node node : List.of(row("Salt"), find(list(), "title-line", "Errands").orElseThrow())) {
      HeadlessFx.run(() ->
          node.fireEvent(
              new ContextMenuEvent(
                  ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5, 5, 5, false, null)));
    }
    assertEquals(windows, fx(() -> Window.getWindows().size()), "no menu");
    assertNothingSelected();
  }

  private void assertNothingSelected() {
    assertEquals(List.of(), fx(() -> workbench.selectedEntriesProperty().get()));
    for (CommandId id :
        List.of(
            CommandId.SET_STATE,
            CommandId.MARK_DONE,
            CommandId.SCHEDULE,
            CommandId.DELETE_ENTRY,
            CommandId.OPEN_IN_EDITOR)) {
      assertTrue(fx(() -> window.commands().get(id).disabled().get()), id.name());
    }
  }

  // --- The command -----------------------------------------------------------------------

  private long offered() {
    return fx(() ->
        Stream.concat(
                window.paletteItems().stream().map(item -> item.title()),
                ((MenuBar) scene.lookup(".menu-bar"))
                    .getMenus().stream()
                        .flatMap(menu -> menu.getItems().stream())
                        .filter(MenuItem::isVisible)
                        .map(MenuItem::getText))
            .filter("Show System Reminders"::equals)
            .count());
  }

  @Test
  void theCommandIsThereWhileAnotherCalendarIsOn() {
    open("");
    assertFalse(fx(() -> window.commands().get(CommandId.SHOW_SYSTEM_REMINDERS).present().get()));
    assertEquals(0, offered());
    for (String settings : List.of(ON, EVENTS, "calendar.ics = [\"~/calendars\"]\n")) {
      change(settings);
      await("offered in the menu and in the palette", () -> offered() == 2);
      change("");
      await("gone", () -> offered() == 0);
    }
  }

  // --- The popover -------------------------------------------------------------------------

  private static final SystemReminder CALL =
      new SystemReminder(
          "Call the mill",
          Optional.of(TODAY),
          Optional.of(java.time.LocalTime.of(14, 0)),
          false,
          Optional.empty(),
          Priority.NONE,
          "House",
          Optional.empty(),
          Optional.empty(),
          Optional.empty(),
          Optional.of("https://example.org/mill"));

  private static final SystemReminder SEEDS =
      SystemReminder.onDay("Seeds", TODAY, "House").withAddress(Optional.of("javascript:alert(1)"));

  private List<Node> popovers() {
    return fx(() -> shown(scene.getRoot(), "event-popover").toList());
  }

  private String popoverTitle() {
    List<Node> all = popovers();
    assertEquals(1, all.size(), "one popover");
    return fx(() -> ((Label) all.getFirst().lookup(".date-popover-title")).getText());
  }

  /**
   * A click opens it, Escape closes it, and so does a click elsewhere. The last click is far from
   * the next one, which would be the second half of a double click otherwise.
   */
  private void assertOpens(Supplier<Node> call, Supplier<Node> seeds) {
    HeadlessFx.click(seeds.get());
    HeadlessFx.awaitLayout(scene);
    assertEquals("Seeds", popoverTitle());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(List.of(), popovers());
    HeadlessFx.click(call.get());
    HeadlessFx.awaitLayout(scene);
    assertEquals("Call the mill", popoverTitle());
    clickElsewhere();
    assertEquals(List.of(), popovers());
    assertEquals(List.of(), fx(() -> workbench.selectedEntriesProperty().get()));
  }

  private void clickElsewhere() {
    HeadlessFx.run(() -> {
      Node cover = shown(scene.getRoot(), "event-popover").findFirst().orElseThrow();
      Bounds place = cover.localToScreen(cover.getLayoutBounds());
      Robot robot = new Robot();
      robot.mouseMove(place.getMinX() + 4, place.getMaxY() - 4);
      robot.mouseClick(MouseButton.PRIMARY);
    });
  }

  private Node in(Node place, String styleClass, String title) {
    await(title + " drawn", () -> find(place, styleClass, title).isPresent());
    HeadlessFx.awaitLayout(scene);
    return find(place, styleClass, title).orElseThrow();
  }

  private void assertOpensIn(Supplier<Node> place, String styleClass) {
    assertOpens(
        () -> in(place.get(), styleClass, "Call the mill"),
        () -> in(place.get(), styleClass, "Seeds"));
  }

  @Test
  void aReminderOfAListOfAPageAndOfTheWeekOpensOnePopover() {
    reminders.with(CALL, SEEDS);
    open(ON);
    assertOpensIn(() -> workbench.list().list(), "system-reminder-line");

    run(CommandId.SHOW_SYSTEM_REMINDERS);
    await("lines", () -> lines().size() == 3);
    assertOpensIn(this::list, "system-reminder-line");

    run(CommandId.SHOW_WEEK);
    assertOpensIn(() -> workbench.calendar().node(), "entry-chip");
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals("Call the mill", popoverTitle());

    // It goes with what it is about.
    reminders.with();
    change("");
    await("closed", () -> popovers().isEmpty());
  }

  @Test
  void aReminderOfTheJournalAndOfTheAgendaOpensOnePopover() {
    reminders.with(CALL, SEEDS);
    open(ON, Language.ENGLISH, InterfacePreferences.DEFAULTS, 1000, 900);
    run(CommandId.SHOW_JOURNAL);
    assertOpensIn(workbench::journalView, "day-reminder");
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    HeadlessFx.click(in(workbench.journalView().hours(), "entry-chip", "Call the mill"));
    assertEquals("Call the mill", popoverTitle());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals("Call the mill", popoverTitle());
    HeadlessFx.type(KeyCode.ESCAPE);

    run(CommandId.SHOW_WEEK);
    Supplier<Node> glance = () -> scene.getRoot().lookup(".agenda-panel");
    assertOpensIn(glance, "day-reminder");
    HeadlessFx.run(() -> glance.get().lookup(".day-glance-lines").requestFocus());
    HeadlessFx.type(KeyCode.END, KeyCode.ENTER);
    assertEquals(1, popovers().size());
    HeadlessFx.type(KeyCode.ESCAPE);

    run(CommandId.SHOW_MONTH);
    HeadlessFx.run(() -> {
      workbench.calendar().month().goTo(TODAY);
      workbench.calendar().requestFocus();
    });
    HeadlessFx.type(KeyCode.ENTER);
    await("band", () -> workbench.openedBand().filter(DayBand::isReady).isPresent());
    awaitWindow();
    assertOpensIn(() -> workbench.openedBand().orElseThrow().node(), "day-reminder");
  }

  @Test
  void anAddressOfTheWebIsOpenedAndNoOther() {
    SystemEvent fair =
        new SystemEvent(
            "Fair",
            TODAY.atTime(10, 0),
            TODAY.atTime(11, 0),
            false,
            "Town",
            Optional.empty(),
            Optional.empty(),
            false,
            Optional.empty(),
            Optional.empty(),
            Optional.of("https://example.org/fair"));
    calendar.with(fair);
    reminders.with(CALL, SEEDS);
    open(EVENTS + ON);
    HeadlessFx.click(in(workbench.list().list(), "event-line", "Fair"));
    HeadlessFx.click(scene, this::link);
    assertEquals(List.of(URI.create("https://example.org/fair")), opened);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.click(in(workbench.list().list(), "system-reminder-line", "Call the mill"));
    HeadlessFx.click(scene, this::link);
    assertEquals(URI.create("https://example.org/mill"), opened.getLast());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.click(in(workbench.list().list(), "system-reminder-line", "Seeds"));
    assertEquals("Seeds", popoverTitle());
    assertEquals(
        0,
        fx(() -> shown(scene.getRoot(), "hyperlink").filter(Hyperlink.class::isInstance).count()));
    assertEquals(2, opened.size());
  }

  private Node link() {
    return popovers().getFirst().lookup(".hyperlink");
  }

  // --- Nothing leaves the screen --------------------------------------------------------------

  @Test
  void noFileAndNoLogHasATextOfThem() throws IOException {
    CalendarInfo secret = list("Zqx list", "Zqx account");
    SystemReminder task =
        undated("Zqx task", secret)
            .withNotes(Optional.of("Zqx notes"))
            .withAddress(Optional.of("https://example.org/zqx"));
    reminders.withCalendars(secret).with(task, done("Zqx done", 1, secret));
    open(DONE);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitLines("# Zqx list: 1", "Zqx task", "> Done in the last seven days: 1");
    HeadlessFx.click(row("Zqx task"));
    HeadlessFx.type(KeyCode.ESCAPE);
    for (ListItem item : fx(() -> list().listProperty().get()).items()) {
      assertFalse(item.toString().toLowerCase(Locale.ROOT).contains("zqx"));
    }
    StateFile states = new StateFile(files.data());
    states.save(fx(window::state));
    states.close();
    reminders.broken = true;
    reminders.change();
    awaitSaid("The reminders of the system could not be read");
    change("");
    awaitSaid("Reminders of the system are not connected");
    Log.sendTo(Optional.empty());
    log.close();

    List<Path> all;
    try (Stream<Path> paths = Files.walk(directory)) {
      all = paths.filter(Files::isRegularFile).toList();
    }
    assertTrue(all.stream().anyMatch(path -> path.endsWith("state.toml")), all.toString());
    assertTrue(
        all.stream()
            .filter(path -> path.startsWith(files.data().resolve("logs")))
            .anyMatch(path -> text(path).contains("SYSTEM_REMINDERS")));
    assertEquals(
        List.of(),
        all.stream().filter(path -> text(path).toLowerCase(Locale.ROOT).contains("zqx")).toList());
  }

  private static String text(Path path) {
    try {
      return new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // --- Images ------------------------------------------------------------------------------------

  private void sample(boolean french) {
    CalendarInfo home = list(french ? "Maison" : "Home", "Cloud");
    CalendarInfo errands = list(french ? "Courses" : "Errands", "Cloud");
    CalendarInfo work = list(french ? "Travail" : "Work", "Cloud");
    Optional<String> blue = Optional.of("#1badf8");
    Optional<String> orange = Optional.of("#ff9500");
    Optional<String> violet = Optional.of("#cc73e1");
    String seeds = french ? "Acheter des graines" : "Buy seeds";
    reminders
        .withCalendars(home, errands, work)
        .with(
            due(french ? "Rendre le livre" : "Return the book", -3, home).withColor(blue),
            in(
                    home,
                    SystemReminder.at(
                        french ? "Appeler le plombier" : "Call the plumber",
                        TODAY.atTime(14, 0),
                        home.name()))
                .withColor(blue),
            due(
                    french
                        ? "Renouveler l’assurance de la maison et de l’atelier du jardin avant l’été"
                        : "Renew the insurance of the house and of the workshop before the summer",
                    40,
                    home)
                .withColor(blue),
            undated(french ? "Trier les photos" : "Sort the photographs", home).withColor(blue),
            due(seeds, 1, errands).withColor(orange),
            undated(french ? "Piles pour la lampe" : "Batteries for the lamp", errands)
                .withColor(orange),
            due(seeds, 1, work).withColor(violet),
            due(french ? "Envoyer le rapport" : "Send the report", 9, work).withColor(violet),
            undated(french ? "Ranger les archives" : "Tidy the archives", work).withColor(violet),
            done(french ? "Arroser les plantes" : "Water the plants", 0, home).withColor(blue),
            done(french ? "Acheter du pain" : "Buy bread", 2, errands).withColor(orange));
  }

  private void image(String name, Language language) {
    String full = "system-reminders-page-" + name + (language == Language.FRENCH ? "-fr" : "-en");
    Snapshots.save(full, scene);
    AccessibilityAudit audit = new AccessibilityAudit();
    HeadlessFx.run(() -> audit.readNames(full, page().node()));
    audit.measure(full, scene, () -> page().node());
    AccessibilityBaseline.check(full, audit);
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void imagesOfThePage(Language language) {
    boolean french = language == Language.FRENCH;
    sample(french);
    open(DONE, language, InterfacePreferences.DEFAULTS, 1000, 760);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    await("lines", () -> lines().size() == 12);
    awaitWindow();
    image("lists", language);
    HeadlessFx.click(find(list(), "title-line", french ? "sept" : "seven").orElseThrow());
    await("lines", () -> lines().size() == 14);
    awaitWindow();
    image("done", language);
    HeadlessFx.run(() -> window.stage().setWidth(WindowState.MIN_WIDTH));
    awaitWindow();
    image("narrow", language);
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void imagesOfWhatIsSaidInstead(Language language) {
    Messages messages = Messages.load(language);
    open(EVENTS, language, InterfacePreferences.DEFAULTS, 1000, 600);
    run(CommandId.SHOW_SYSTEM_REMINDERS);
    awaitSaid(messages.text("system-reminders.off.title"));
    image("off", language);
    reminders.state = State.NOT_ASKED;
    reminders.afterAsking = State.NOT_ASKED;
    change(ON);
    awaitSaid(messages.text("calendar.reminders.not-asked.title"));
    image("not-asked", language);
    closeNotice();
    await("button", () -> said().size() == 3);
    awaitWindow();
    image("not-asked-closed", language);
    reminders.state = State.REFUSED;
    reminders.change();
    awaitSaid(messages.text("calendar.reminders.refused.title"));
    image("refused", language);
    closeNotice();
    await("whole", () -> !said().getLast().equals(messages.text("system-reminders.see-notice")));
    awaitWindow();
    image("refused-closed", language);
    reminders.state = State.ALLOWED;
    reminders.change();
    awaitSaid(messages.text("system-reminders.none.title"));
    image("none", language);
    run(CommandId.TOGGLE_SYSTEM_EVENTS);
    awaitSaid(messages.text("system-reminders.hidden.title"));
    image("hidden", language);
  }
}
