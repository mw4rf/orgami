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
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyCode;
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
import orgami.app.controls.CalendarsPopover;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ClockWords;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
import orgami.app.platform.AddressCalendar;
import orgami.app.platform.CalendarInfo;
import orgami.app.platform.CalendarInfo.Origin;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;
import orgami.app.platform.SystemReminder.Priority;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.FakeSystemReminders;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.calendars.Address;
import orgami.engine.calendars.Fetch;
import orgami.engine.calendars.Subscriptions;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;
import orgami.engine.preferences.PreferencePath;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * The panel Calendars in the sidebar and in its popover, against fake sources. The names of the
 * calendars have a word that is nowhere else, but for the images.
 */
@ExtendWith(HeadlessFx.class)
class CalendarsPanelTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final String MARKER = "zqx";
  private static final String EVENTS = "calendar.system_events = true\n";
  private static final String REMINDERS = "calendar.system_reminders = true\n";
  private static final String FILES = "calendar.ics = [\"~/calendars\"]\n";
  private static final String SIDEBAR =
      "ui.sidebar.groups = [\"views\", \"files\", \"calendars\"]\n";
  private static final String ALL = EVENTS + REMINDERS + FILES + SIDEBAR;

  private static final String TEAM = subscription("team", "Zqx team", "");

  @TempDir private Path directory;

  /** What each host answers; there is no network for another. */
  private final Map<String, Fetch.Answer> answers = new ConcurrentHashMap<>();

  private final FakeSystemCalendar calendar = new FakeSystemCalendar();
  private final FakeSystemReminders reminders = new FakeSystemReminders();
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private CalendarsPanel panel;
  private Scene scene;
  private LogFile log;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = new SettableClock("2024-02-29T14:05", ZoneOffset.UTC);
    files.today = TODAY;
    files.write("a.org", "* TODO Walk\n<2024-02-29 Thu 10:00-11:00>\n");
    files.write(
        files.home().resolve("calendars").resolve("trips.ics"),
        """
        BEGIN:VCALENDAR
        BEGIN:VEVENT
        DTSTART:20240229
        SUMMARY:Ferry
        END:VEVENT
        END:VCALENDAR
        """
            .replace("\n", "\r\n")
            .getBytes(StandardCharsets.UTF_8));
    sources("Zqx ");
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  @AfterEach
  void close() {
    calendar.question.countDown();
    reminders.question.countDown();
    preferences("");
    session.refresh();
    await("all off", () -> !workbench.otherCalendars().onProperty().get());
    HeadlessFx.run(window.stage()::hide);
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
  }

  // --- Support -----------------------------------------------------------------

  /** Three calendars in two accounts, two of one name, and two lists. */
  private void sources(String prefix) {
    calendar
        .withCalendars(
            info(prefix + "Work", prefix + "Studio", "#d64545", CalendarInfo.Kind.EVENTS),
            info(prefix + "Work", prefix + "Club", "#2f9e57", CalendarInfo.Kind.EVENTS),
            info(prefix + "Home", prefix + "Club", "#ffd60a", CalendarInfo.Kind.EVENTS))
        .with(
            event("Plan", prefix + "Work", prefix + "Studio"),
            event("Match", prefix + "Work", prefix + "Club"),
            event("Dinner", prefix + "Home", prefix + "Club"));
    reminders
        .withCalendars(
            info(prefix + "Errands", prefix + "Club", "#3366cc", CalendarInfo.Kind.REMINDERS),
            info(prefix + "Books", prefix + "Club", null, CalendarInfo.Kind.REMINDERS))
        .with(reminder("Milk", prefix + "Errands", prefix + "Club"));
  }

  /**
   * @param more lines of the table
   */
  private static String subscription(String host, String name, String more) {
    return "[[calendar.subscription]]\nurl = \"https://zqx-"
        + host
        + ".test/zqx.ics?key=zqx\"\nname = \""
        + name
        + "\"\n"
        + more;
  }

  private static Fetch.Answer.Fresh fresh(String title) {
    return new Fetch.Answer.Fresh(
        ("BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nDTSTART;VALUE=DATE:20240229\r\nSUMMARY:"
                + title
                + "\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n")
            .getBytes(StandardCharsets.UTF_8),
        Optional.empty(),
        Optional.empty());
  }

  /** Leaves what an earlier run has read at the address of a host, two days ago. */
  private void leaveACopy(String host, String title) {
    String key =
        ((Address.Reading.Accepted)
                Address.read("https://zqx-" + host + ".test/zqx.ics?key=zqx", false))
            .address()
            .key();
    Path copies = files.data().resolve("calendars");
    files.write(copies.resolve(key + ".ics"), fresh(title).bytes());
    files.write(
        copies.resolve(key + ".toml"),
        "[answer]\nlast_success = \"2024-02-27T09:12:00Z\"\n".getBytes(StandardCharsets.UTF_8));
  }

  private AddressCalendar addresses() {
    Fetch fetch =
        request ->
            answers.getOrDefault(
                request.address().host(), Fetch.Answer.Failed.of(Fetch.Kind.NO_NETWORK));
    return new AddressCalendar(() ->
        new AddressCalendar.Reader(
            new Subscriptions(fetch, files.data(), () -> ZoneOffset.UTC), () -> {}));
  }

  private static CalendarInfo info(
      String name, String account, String color, CalendarInfo.Kind kind) {
    return new CalendarInfo(
        name, Optional.of(account), Optional.ofNullable(color), kind, Origin.SYSTEM);
  }

  private static SystemEvent event(String title, String calendar, String account) {
    return new SystemEvent(
        title,
        TODAY.atStartOfDay(),
        TODAY.plusDays(1).atStartOfDay(),
        true,
        calendar,
        Optional.empty(),
        Optional.empty(),
        false,
        Optional.of(account),
        Optional.empty(),
        Optional.empty());
  }

  private static SystemReminder reminder(String title, String list, String account) {
    return new SystemReminder(
        title,
        Optional.of(TODAY),
        Optional.empty(),
        false,
        Optional.empty(),
        Priority.NONE,
        list,
        Optional.of(account),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  private void preferences(String settings) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
  }

  private void open(String settings) {
    open(settings, Layout.PANES);
  }

  private void open(String settings, Layout layout) {
    preferences(settings);
    files.layout = Optional.of(layout);
    session = files.session(Optional.empty());
    HeadlessFx.run(() -> {
      window =
          new MainWindow(
              StageStyle.EXTENDED,
              () -> false,
              InterfacePreferences.DEFAULTS.with(layout),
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
      panel = workbench.calendarsPanel();
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
    run(CommandId.SHOW_WEEK);
    // The page takes the keyboard when it is there.
    await("page", () -> window.calendarsButton().isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private void openPopover() {
    run(CommandId.CALENDARS);
    await("popover", () -> panel.popover().isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    await(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
  }

  private static void await(String what, java.util.function.BooleanSupplier condition) {
    HeadlessFx.waitUntil(what, condition);
  }

  /** What is there today. To be asked on the JavaFX thread. */
  private List<String> titles() {
    return Stream.concat(
            workbench.otherCalendars().between(TODAY, TODAY).stream().map(SystemEvent::title),
            workbench.otherCalendars().reminders(TODAY, TODAY).stream().map(SystemReminder::title))
        .sorted()
        .toList();
  }

  private void awaitTitles(String... wanted) {
    await("titles " + List.of(wanted), () -> titles().equals(List.of(wanted)));
  }

  private CalendarsPopover popover() {
    return fx(() -> panel.popover().orElseThrow());
  }

  private Stream<Node> inPopover() {
    return EntryWindow.all(popover()).filter(EntryWindow::isInSight);
  }

  /** What is in the popover, top to bottom, with the boxes as a screen reader has them. */
  private List<String> lines() {
    return fx(() ->
        inPopover()
            .filter(node ->
                node instanceof Labeled label && !isInBox(node) && !label.getText().isEmpty()
                    || node.getAccessibleRole() == AccessibleRole.CHECK_BOX)
            .map(node ->
                node instanceof Labeled label ? label.getText() : "> " + node.getAccessibleText())
            .map(text -> text.replace("Zqx ", ""))
            .toList());
  }

  private static boolean isInBox(Node node) {
    return node.getParent() != null
        && node.getParent().getAccessibleRole() == AccessibleRole.CHECK_BOX;
  }

  private Node box(String spoken) {
    return fx(() ->
        inPopover()
            .filter(node -> node.getAccessibleRole() == AccessibleRole.CHECK_BOX)
            .filter(node -> node.getAccessibleText().startsWith(spoken))
            .findFirst()
            .orElseThrow(() -> new AssertionError(spoken + " not in the popover")));
  }

  private Button button(String text) {
    return fx(() ->
        inPopover()
            .filter(node -> node instanceof Button button && button.getText().equals(text))
            .map(Button.class::cast)
            .findFirst()
            .orElseThrow());
  }

  private List<String> written(String key) {
    return fx(() ->
        session
            .documentProperty()
            .get()
            .orElseThrow()
            .value(PreferencePath.of("calendar", key))
            .map(value -> ((List<?>) value).stream().map(Object::toString).toList())
            .orElse(List.of()));
  }

  private void awaitWritten(List<String> only, List<String> hidden) {
    await(
        "written",
        () ->
            written("system_calendars").equals(only) && written("hidden_calendars").equals(hidden));
  }

  /** Everything that the sources were asked for. */
  private List<Object> asked() {
    return List.of(
        List.copyOf(calendar.calls),
        calendar.calendarReadings.get(),
        List.copyOf(reminders.calls),
        reminders.calendarReadings.get());
  }

  private void awaitAll() {
    awaitTitles("Dinner", "Ferry", "Match", "Milk", "Plan");
    await("lists", () -> workbench.otherCalendars().calendars().size() >= 5);
  }

  private List<Row> others() {
    return fx(() -> {
      List<Row> rows = workbench.sidebar().rows();
      int first = rows.stream().map(Row::key).toList().indexOf(SidebarItem.Section.CALENDARS);
      return first < 0 ? List.of() : rows.subList(first, rows.size());
    });
  }

  // --- The groups ----------------------------------------------------------------

  @Test
  void theSourcesAreUnderTheirTitles() {
    open(ALL + "calendar.hidden_calendars = [\"Zqx Home\"]\n");
    awaitTitles("Ferry", "Match", "Milk", "Plan");
    await("lists", () -> workbench.otherCalendars().calendars().size() >= 5);
    openPopover();

    List<String> lines = lines();
    assertEquals(
        List.of(
            "Calendars",
            "System",
            "Club",
            "> Home, Club, hidden",
            "> Work, Club, shown",
            "Studio",
            "> Work, Studio, shown",
            "Reminders of the system",
            "> Books, Club, shown",
            "> Errands, Club, shown",
            "Files"),
        lines.subList(0, 11));
    assertEquals(
        List.of("Refresh", "System Reminders", "Other Calendars…"),
        lines.subList(lines.size() - 3, lines.size()));

    await("sidebar", () -> others().size() > 10);
    List<String> rows =
        others().stream().map(row -> row.depth() + " " + row.label().replace("Zqx ", "")).toList();
    assertEquals(
        List.of(
            "0 Calendars",
            "0 System",
            "1 Club",
            "1 Home",
            "1 Work",
            "1 Studio",
            "1 Work",
            "0 Reminders of the system",
            "1 Books",
            "1 Errands",
            "0 Files"),
        rows.subList(0, 11));
  }

  @Test
  void aFoldedSourceIsRememberedWithoutAName() {
    open(ALL);
    awaitAll();
    await("sidebar", () -> others().size() > 10);
    SidebarLines.click(scene, "System");
    await("folded", () -> others().get(2).label().equals("Reminders of the system"));
    assertTrue(fx(() -> window.sidebarGroupsProperty().get()).contains("calendars:SYSTEM"));
  }

  // --- A click -------------------------------------------------------------------

  @Test
  void aClickWritesThePreferenceAndReadsNoSource() {
    open(ALL);
    awaitAll();
    openPopover();
    List<Object> before = asked();

    HeadlessFx.click(box("Zqx Home"));
    awaitWritten(List.of(), List.of("Zqx Home"));
    awaitTitles("Ferry", "Match", "Milk", "Plan");
    HeadlessFx.click(box("Zqx Work, Zqx Studio"));
    awaitWritten(List.of(), List.of("Zqx Home", "Zqx Studio/Zqx Work"));
    awaitTitles("Ferry", "Match", "Milk");
    HeadlessFx.click(box("Zqx Errands"));
    awaitTitles("Ferry", "Match");
    assertTrue(panel.popover().isPresent(), "it stays open");

    HeadlessFx.click(box("Zqx Home"));
    HeadlessFx.click(box("Zqx Work, Zqx Studio"));
    HeadlessFx.click(box("Zqx Errands"));
    awaitWritten(List.of(), List.of());
    awaitTitles("Dinner", "Ferry", "Match", "Milk", "Plan");
    assertEquals(before, asked());
  }

  @Test
  void aNameThatHidesTwoIsLeftForTheOther() {
    open(ALL + "calendar.hidden_calendars = [\"Zqx Work\"]\n");
    awaitTitles("Dinner", "Ferry", "Milk");
    await("lists", () -> workbench.otherCalendars().calendars().size() >= 5);
    openPopover();
    HeadlessFx.click(box("Zqx Work, Zqx Studio, hidden"));
    awaitWritten(List.of(), List.of("Zqx Club/Zqx Work"));
    awaitTitles("Dinner", "Ferry", "Milk", "Plan");
    box("Zqx Work, Zqx Club, hidden");
  }

  @Test
  void withAListOfTheOnlyOnesAClickChangesThatList() {
    open(ALL + "calendar.system_calendars = [\"Zqx Home\"]\n");
    awaitTitles("Dinner");
    await("lists", () -> workbench.otherCalendars().calendars().size() >= 5);
    openPopover();
    HeadlessFx.click(box("Zqx Errands, Zqx Club, hidden"));
    awaitWritten(List.of("Zqx Home", "Zqx Errands"), List.of());
    awaitTitles("Dinner", "Milk");
    HeadlessFx.click(box("Zqx Home"));
    awaitWritten(List.of("Zqx Errands"), List.of());
    awaitTitles("Milk");
    HeadlessFx.click(box("Zqx Errands"));
    awaitWritten(List.of("Zqx Errands"), List.of("Zqx Errands"));
    awaitTitles();
  }

  /** The second and the third click come before the first one is written. */
  @Test
  void clicksThatFollowFastAreAllWritten() {
    open(ALL);
    awaitAll();
    HeadlessFx.run(() -> {
      for (var source : panel.linesProperty().get().sources()) {
        source.lines().forEach(line -> panel.toggle(line.id()));
      }
    });
    List<String> hidden =
        List.of("Zqx Home", "Zqx Club/Zqx Work", "Zqx Studio/Zqx Work", "Zqx Books", "Zqx Errands");
    await("hidden", () -> written("hidden_calendars").containsAll(hidden));
    await(
        "boxes",
        () ->
            panel.linesProperty().get().sources().stream()
                .flatMap(source -> source.lines().stream())
                .noneMatch(line -> line.shown()));
  }

  /** What another program has written meanwhile stays. */
  @Test
  void aFileThatHasChangedKeepsWhatItSays() {
    open(ALL);
    awaitAll();
    openPopover();
    preferences(ALL + "calendar.hidden_calendars = [\"Zqx Books\"]\n");
    HeadlessFx.click(box("Zqx Home"));
    awaitWritten(List.of(), List.of("Zqx Books", "Zqx Home"));
    await("box", () -> lines().contains("> Books, Club, hidden"));
  }

  @Test
  void aClickInTheSidebarDoesTheSame() {
    open(ALL);
    awaitAll();
    await("sidebar", () -> others().size() > 10);
    List<Object> before = asked();
    SidebarLines.click(scene, "Zqx Home");
    awaitWritten(List.of(), List.of("Zqx Home"));
    awaitTitles("Ferry", "Match", "Milk", "Plan");
    // The row is made anew when the lines change: it is waited for, not read at once.
    await("hidden", () -> rowText("Zqx Home").equals("Zqx Home, Zqx Club, hidden"));
    HeadlessFx.type(KeyCode.SPACE);
    awaitWritten(List.of(), List.of());
    await("shown", () -> rowText("Zqx Home").endsWith("shown"));
    HeadlessFx.type(KeyCode.DOWN, KeyCode.SPACE);
    awaitWritten(List.of(), List.of("Zqx Club/Zqx Work"));
    assertEquals(before, asked());
  }

  /** What a screen reader says of a row of the sidebar; nothing while the row is not there. */
  private String rowText(String label) {
    return fx(() ->
        scene.getRoot().lookupAll(".sidebar-row").stream()
            .filter(node ->
                node instanceof javafx.scene.control.ListCell<?> cell
                    && cell.isVisible()
                    && cell.getItem() instanceof Row row
                    && row.label().equals(label))
            .findFirst()
            .map(Node::getAccessibleText)
            .orElse(""));
  }

  @Test
  void aCalendarThatCannotBeNamedHasABoxThatStays() {
    calendar.withCalendars(
        new CalendarInfo(
            "", Optional.empty(), Optional.empty(), CalendarInfo.Kind.EVENTS, Origin.SYSTEM));
    open(EVENTS);
    await("lists", () -> !workbench.otherCalendars().calendars().isEmpty());
    openPopover();
    Node box = box("shown");
    assertEquals(messages.text("calendars.cannot-name"), fx(box::getAccessibleHelp));
    HeadlessFx.click(box);
    HeadlessFx.type(KeyCode.SPACE);
    HeadlessFx.awaitLayout(scene);
    awaitWritten(List.of(), List.of());
    box("shown");
  }

  // --- The keyboard ----------------------------------------------------------------

  @Test
  void theKeyboardReachesEveryBoxAndSpaceChangesIt() {
    open(EVENTS + REMINDERS);
    awaitTitles("Dinner", "Match", "Milk", "Plan");
    await("lists", () -> workbench.otherCalendars().calendars().size() == 5);
    openPopover();
    List<String> names =
        List.of(
            "Zqx Home", "Zqx Work, Zqx Club", "Zqx Work, Zqx Studio", "Zqx Books", "Zqx Errands");
    for (int i = 0; i < names.size(); i++) {
      if (i > 0) {
        HeadlessFx.type(KeyCode.DOWN);
      }
      Node box = box(names.get(i));
      assertTrue(fx(box::isFocused), names.get(i));
      assertEquals(true, fx(() -> box.queryAccessibleAttribute(AccessibleAttribute.SELECTED)));
      HeadlessFx.type(KeyCode.SPACE);
      int hidden = i + 1;
      await("hidden", () -> written("hidden_calendars").size() == hidden);
      assertEquals(false, fx(() -> box.queryAccessibleAttribute(AccessibleAttribute.SELECTED)));
      assertTrue(fx(box::isFocused), "the keyboard stays");
    }
    HeadlessFx.type(KeyCode.UP);
    assertTrue(fx(box("Zqx Books")::isFocused));
    HeadlessFx.type(KeyCode.TAB, KeyCode.TAB);
    assertTrue(fx(button("Refresh")::isFocused));
    HeadlessFx.type(KeyCode.TAB);
    assertTrue(fx(button("System Reminders")::isFocused));
    HeadlessFx.type(KeyCode.TAB, KeyCode.TAB);
    assertTrue(fx(box("Zqx Home")::isFocused), "it goes round");
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(fx(() -> panel.popover().isEmpty()));
  }

  // --- The sources -----------------------------------------------------------------

  @Test
  void theAccessIsAskedForOnlyWhileItNeverWas() {
    calendar.state = State.NOT_ASKED;
    open(EVENTS + REMINDERS + SIDEBAR);
    awaitTitles("Milk");
    openPopover();
    assertTrue(lines().contains("never asked"));
    await("sidebar", () -> others().stream().anyMatch(row -> row.label().equals("Ask for Access")));
    HeadlessFx.click(button("Ask for Access"));
    awaitTitles("Dinner", "Match", "Milk", "Plan");
    await("no button", () -> !lines().contains("Ask for Access"));
    assertEquals(1, calendar.calls.stream().filter("ask"::equals).count());
    assertEquals(0, reminders.asked());
    assertTrue(fx(() -> panel.popover().isPresent()), "it stays open");
    await(
        "sidebar", () -> others().stream().noneMatch(row -> row.label().equals("Ask for Access")));
  }

  @Test
  void theSidebarAsksToo() {
    reminders.state = State.NOT_ASKED;
    open(REMINDERS + SIDEBAR);
    await("sidebar", () -> others().stream().anyMatch(row -> row.label().equals("Ask for Access")));
    SidebarLines.click(scene, "Ask for Access");
    awaitTitles("Milk");
    assertEquals(1, reminders.asked());
  }

  @Test
  void aRefusedSourceSaysWhereToAllowIt() {
    calendar.state = State.REFUSED;
    open(EVENTS + REMINDERS + SIDEBAR);
    awaitTitles("Milk");
    openPopover();
    assertTrue(lines().contains("not allowed"));
    assertTrue(
        lines().stream()
            .anyMatch(line -> line.contains(messages.text("calendar.system.refused.text"))),
        lines().toString());
    assertFalse(lines().contains("Ask for Access"));
    HeadlessFx.type(KeyCode.ESCAPE);

    await("sidebar", () -> others().size() > 3);
    assertEquals("not allowed", others().get(1).count());
    SidebarLines.click(scene, messages.text("calendars.where-allowed"));
    await("popover", () -> panel.popover().isPresent());
  }

  @Test
  void refreshReadsEachSourceOnce() {
    open(EVENTS + REMINDERS);
    awaitTitles("Dinner", "Match", "Milk", "Plan");
    openPopover();
    int events = calendar.calls.stream().filter("events"::equals).toList().size();
    int lists = calendar.calendarReadings.get();
    int read = reminders.read();
    HeadlessFx.click(button("Refresh"));
    await(
        "read", () -> reminders.read() == read + 1 && calendar.calendarReadings.get() == lists + 1);
    await("events", () -> calendar.calls.stream().filter("events"::equals).count() == events + 1);
    HeadlessFx.awaitLayout(scene);
    assertEquals(read + 1, reminders.read());
    assertEquals(lists + 1, calendar.calendarReadings.get());
  }

  // --- Calendars by address --------------------------------------------------------

  /** What is at the right of a line, for a moment in the zone of the user. */
  private String notReached() {
    LocalDateTime local =
        LocalDateTime.ofInstant(Instant.parse("2024-02-27T09:12:00Z"), ZoneId.systemDefault());
    return messages.text(
        "calendar.subscription.not-reached",
        messages.text(
            "date.with-time",
            messages.text("calendar.day." + local.getDayOfWeek().getValue()),
            new ClockWords(messages, TODAY).time(local)));
  }

  @Test
  void aCalendarByAddressSaysSinceWhenItIsNotReached() {
    leaveACopy("team", "Retreat");
    open(SIDEBAR + TEAM);
    awaitTitles("Retreat");
    openPopover();
    String unread = "> team, shown, " + notReached();
    await("unread", () -> lines().contains(unread));
    await("sidebar", () -> others().size() == 3);
    assertEquals(notReached(), others().getLast().count());

    // It goes, and comes, without a click.
    answers.put("zqx-team.test", fresh("Picnic"));
    HeadlessFx.run(workbench.otherCalendars()::refreshAll);
    awaitTitles("Picnic");
    await("read", () -> lines().contains("> team, shown"));
    await("sidebar", () -> others().getLast().count().isEmpty());
    answers.remove("zqx-team.test");
    HeadlessFx.run(workbench.otherCalendars()::refreshAll);
    await(
        "unread again",
        () -> lines().stream().anyMatch(line -> line.startsWith("> team, shown, not reached")));
    awaitTitles("Picnic");
  }

  /** No name tells them apart, and with one colour nothing else does: they are in their order. */
  @ParameterizedTest
  @ValueSource(strings = {"", "color = \"#3366cc\"\n"})
  void twoOfOneNameHaveEachTheirOwnWord(String color) {
    answers.put("zqx-one.test", fresh("Picnic"));
    answers.put("zqx-two.test", Fetch.Answer.Failed.of(Fetch.Kind.NOT_A_CALENDAR));
    open(
        subscription("one", "Zqx same", color)
            + subscription("two", "Zqx same", color)
            + subscription("three", "Zqx same", color));
    awaitTitles("Picnic");
    openPopover();
    await(
        "words",
        () -> {
          List<String> lines = lines().stream().filter(line -> line.startsWith("> ")).toList();
          return lines.size() == 3
              && lines.get(0).equals("> same, shown")
              && lines.get(1).endsWith(messages.text("calendar.subscription.no-calendar"))
              && lines.get(2).contains("not reached since");
        });
  }

  // --- The page of the reminders -----------------------------------------------------

  @Test
  void thePopoverLeadsToThePageOfTheReminders() {
    open(EVENTS + REMINDERS);
    awaitTitles("Dinner", "Match", "Milk", "Plan");
    openPopover();
    HeadlessFx.click(button("System Reminders"));
    assertTrue(fx(() -> panel.popover().isEmpty()));
    await("page", () -> workbench.systemRemindersPage().node().getScene() != null);
  }

  @Test
  void theMenuOfTheSidebarLeadsThereToo() {
    open(EVENTS + REMINDERS + SIDEBAR);
    awaitTitles("Dinner", "Match", "Milk", "Plan");
    List<MenuItem> items = fx(() -> List.copyOf(panel.menu().getItems()));
    assertEquals(
        List.of("Refresh Calendars", "System Reminders", "Other Calendars…"),
        items.stream().filter(MenuItem::isVisible).map(MenuItem::getText).toList());
    assertFalse(items.get(1).isDisable());
    HeadlessFx.run(items.get(1)::fire);
    await("page", () -> workbench.systemRemindersPage().node().getScene() != null);
  }

  // --- The group of the sidebar --------------------------------------------------------

  /** It is one of the groups that are there by default, and is not seen without a source. */
  @Test
  void byDefaultTheGroupIsTheLastWhileASourceIsOn() {
    open("");
    await("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    assertEquals(List.of(), others());
    preferences(EVENTS);
    session.refresh();
    await("group", () -> others().size() == 7);
    assertEquals("Calendars", others().getFirst().label());
    preferences("");
    session.refresh();
    await("no group", () -> others().isEmpty());
  }

  // --- What is not written -----------------------------------------------------------------

  private void awaitRefusal() {
    await(
        "notice",
        () ->
            window.banners().banners().stream()
                .map(Banner::title)
                .toList()
                .equals(List.of(messages.text("calendars.not-changed"))));
  }

  @Test
  void whenTheFileCannotBeWrittenItIsSaidAndTheBoxGoesBack() throws IOException {
    open(ALL);
    awaitAll();
    openPopover();
    Path folder = files.preferencesFile().getParent();
    Set<PosixFilePermission> before = Files.getPosixFilePermissions(folder);
    String text = files.read(files.preferencesFile());
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"));
    try {
      HeadlessFx.click(box("Zqx Home"));
      awaitRefusal();
    } finally {
      Files.setPosixFilePermissions(folder, before);
    }
    await("box", () -> lines().contains("> Home, Club, shown"));
    awaitTitles("Dinner", "Ferry", "Match", "Milk", "Plan");
    assertEquals(text, files.read(files.preferencesFile()));

    HeadlessFx.click(box("Zqx Home"));
    awaitWritten(List.of(), List.of("Zqx Home"));
    await("no notice", () -> window.banners().banners().isEmpty());
  }

  /** What was read before the errors applies, and the boxes say so, not the defaults. */
  @Test
  void aFileWithErrorsIsNotWrittenAndTheBoxesStayAsWhatApplies() {
    open(ALL + "calendar.hidden_calendars = [\"Zqx Home\"]\n");
    awaitTitles("Ferry", "Match", "Milk", "Plan");
    await("lists", () -> workbench.otherCalendars().calendars().size() >= 5);
    openPopover();
    String wrong =
        ALL + "calendar.hidden_calendars = [\"Zqx Home\"]\ncalendar.merge_duplicates = 3\n";
    preferences(wrong);
    session.refresh();
    await("errors", () -> session.stateProperty().get().hasInvalidPreferences());
    String text = files.read(files.preferencesFile());
    List<String> before = lines();
    for (String name : List.of("Zqx Errands", "Zqx Home")) {
      HeadlessFx.run(window.banners()::clearReminder);
      HeadlessFx.click(box(name));
      awaitRefusal();
      await("boxes of " + name, () -> lines().equals(before));
      HeadlessFx.run(() -> window.banners().clear(Banner.Subject.Kind.PREFERENCES));
    }
    awaitTitles("Ferry", "Match", "Milk", "Plan");
    assertEquals(text, files.read(files.preferencesFile()));
  }

  /** A dry run is about the Org files: the preferences are written, as by every other control. */
  @Test
  void aDryRunWritesThePreference() {
    open("safety.dry_run = true\n" + FILES);
    awaitTitles("Ferry");
    await("calendar", () -> workbench.otherCalendars().calendars().size() == 1);
    assertEquals(List.of(), calendar.calls);
    openPopover();
    HeadlessFx.click(box("trips"));
    awaitWritten(List.of(), List.of("trips"));
    awaitTitles();
    HeadlessFx.click(box("trips"));
    awaitWritten(List.of(), List.of());
    awaitTitles("Ferry");
  }

  // --- No source, and where the popover is --------------------------------------------

  @Test
  void withNoSourceItSaysWhatCanBeConnected() {
    open(SIDEBAR);
    await("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    assertEquals(List.of(), others());
    Button button = fx(() -> (Button) window.calendarsButton().orElseThrow());
    assertEquals("Calendars", fx(button::getAccessibleText));
    HeadlessFx.click(button);
    await("popover", () -> panel.popover().isPresent());
    HeadlessFx.awaitLayout(scene);
    String said = String.join("\n", lines());
    for (String key : List.of("system", "reminders", "address", "files")) {
      assertTrue(said.contains(messages.text("calendars.empty." + key)), said);
    }
    assertEquals(
        List.of("Other Calendars…"),
        fx(() ->
            inPopover()
                .filter(Button.class::isInstance)
                .map(node -> ((Button) node).getText())
                .toList()));

    HeadlessFx.click(button("Other Calendars…"));
    await("preferences", () -> workbench.preferencesWindow() != null);
    assertTrue(fx(() -> panel.popover().isEmpty()));
    Scene preferences = fx(() -> workbench.preferencesWindow().stage().getScene());
    String field = messages.text("preferences.field.calendar.system_events");
    await(
        "page",
        () ->
            EntryWindow.all(preferences.getRoot())
                .anyMatch(node -> node instanceof Labeled label && field.equals(label.getText())));
    HeadlessFx.run(workbench.preferencesWindow()::close);
  }

  @Test
  void theButtonIsOnThePagesOfTheCalendarOnly() {
    open("");
    for (CommandId id : List.of(CommandId.SHOW_MONTH, CommandId.SHOW_LIST, CommandId.SHOW_DAY)) {
      run(id);
      await(id.action(), () -> window.calendarsButton().isPresent());
    }
    run(CommandId.SHOW_LAST_LIST);
    await("list", () -> window.calendarsButton().isEmpty());
    HeadlessFx.awaitLayout(scene);
    // The command opens it in the middle then.
    openPopover();
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(fx(() -> panel.popover().isEmpty()));
  }

  @Test
  void theTabAgendaHasTheButtonToo() {
    open("", Layout.JOURNAL);
    Node button = fx(() -> window.calendarsButton().orElseThrow());
    assertTrue(fx(() -> button.getParent() instanceof PageHead));
    run(CommandId.SHOW_JOURNAL);
    await("no button", () -> window.calendarsButton().isEmpty());
  }

  @Test
  void aListThatIsLongerThanTheWindowScrolls() {
    CalendarInfo[] many =
        Stream.iterate(10, i -> i < 90, i -> i + 1)
            .map(i -> info("Zqx " + i, "Zqx Club", "#3366cc", CalendarInfo.Kind.EVENTS))
            .toArray(CalendarInfo[]::new);
    calendar.withCalendars(many);
    open(EVENTS);
    await("lists", () -> workbench.otherCalendars().calendars().size() == many.length);
    openPopover();
    HeadlessFx.type(KeyCode.UP);
    for (int i = 0; i < 60; i++) {
      HeadlessFx.type(KeyCode.DOWN);
    }
    HeadlessFx.awaitLayout(scene);
    Node box = box("Zqx 70");
    assertTrue(fx(box::isFocused));
    Node card = fx(() -> popover().lookup(".date-card"));
    double bottom = fx(() -> box.localToScene(box.getLayoutBounds()).getMaxY());
    assertTrue(bottom < fx(() -> button("Refresh").localToScene(0, 0).getY()), "over the foot");
    assertTrue(fx(() -> card.localToScene(card.getLayoutBounds()).getMaxY()) <= scene.getHeight());
  }

  // --- Nothing leaves the screen --------------------------------------------------------

  @Test
  void theNamesAreInThePreferencesAndNowhereElse() throws IOException {
    open(ALL);
    awaitAll();
    openPopover();
    HeadlessFx.click(box("Zqx Home"));
    awaitWritten(List.of(), List.of("Zqx Home"));
    HeadlessFx.click(button("Refresh"));
    HeadlessFx.type(KeyCode.ESCAPE);
    await("sidebar", () -> others().size() > 10);
    SidebarLines.click(scene, "System");
    HeadlessFx.awaitLayout(scene);
    assertFalse(
        fx(() -> window.sidebarGroupsProperty().get().toString())
            .toLowerCase(Locale.ROOT)
            .contains(MARKER));
    Log.sendTo(Optional.empty());
    log.close();
    try (Stream<Path> paths = Files.walk(directory)) {
      assertEquals(
          List.of(files.preferencesFile()),
          paths
              .filter(Files::isRegularFile)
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

  // --- Images ---------------------------------------------------------------------------

  /** One calendar is hidden, one name is long, and the reminders are refused. */
  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    String suffix = "-" + language.name().toLowerCase(Locale.ROOT);
    sources("");
    calendar.withCalendars(
        info("Work", "Studio", "#d64545", CalendarInfo.Kind.EVENTS),
        info("Work", "Club", "#2f9e57", CalendarInfo.Kind.EVENTS),
        info("Home", "Club", "#ffd60a", CalendarInfo.Kind.EVENTS),
        info("Birthdays", "Club", null, CalendarInfo.Kind.EVENTS),
        info(
            "Meetings of the committee for the gardens and the paths of the whole valley",
            "Club",
            "#7640ad",
            CalendarInfo.Kind.EVENTS));
    reminders.state = State.REFUSED;
    open(ALL + "calendar.hidden_calendars = [\"Home\"]\n");
    awaitTitles("Ferry", "Match", "Plan");
    await("sidebar", () -> others().size() > 9);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("calendars-sidebar" + suffix, scene);
    HeadlessFx.click(fx(() -> window.calendarsButton().orElseThrow()));
    await("popover", () -> panel.popover().isPresent());
    HeadlessFx.type(KeyCode.DOWN);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("calendars-popover" + suffix, scene);
    AccessibilityAudit audit = new AccessibilityAudit();
    HeadlessFx.run(() -> audit.readNames("calendars", scene.getRoot()));
  }

  /** As the window is at first: the tab Agenda, and no source. */
  @ParameterizedTest
  @EnumSource
  void snapshotsWithoutASource(Language language) {
    messages = Messages.load(language);
    open("", Layout.JOURNAL);
    openPopover();
    Snapshots.save("calendars-none-" + language.name().toLowerCase(Locale.ROOT), scene);
  }

  @ParameterizedTest
  @EnumSource
  void snapshotsInTheAgenda(Language language) {
    messages = Messages.load(language);
    sources("");
    reminders.state = State.NOT_ASKED;
    open(ALL, Layout.JOURNAL);
    await("lists", () -> workbench.otherCalendars().calendars().size() >= 3);
    openPopover();
    Snapshots.save("calendars-agenda-" + language.name().toLowerCase(Locale.ROOT), scene);
  }

  /** One that is read, and one whose copy is shown while its address is not reached. */
  @ParameterizedTest
  @EnumSource
  void snapshotsOfThoseByAddress(Language language) {
    messages = Messages.load(language);
    boolean french = language == Language.FRENCH;
    sources("");
    answers.put("zqx-club.test", fresh("Match"));
    leaveACopy("team", "Retreat");
    open(
        EVENTS
            + REMINDERS
            + subscription("team", french ? "Équipe" : "Team", "")
            + subscription("club", "Club", ""));
    await("calendars", () -> workbench.otherCalendars().calendars().size() == 7);
    openPopover();
    await("unread", () -> lines().stream().anyMatch(line -> line.endsWith(notReached())));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("calendars-popover-address-" + language.name().toLowerCase(Locale.ROOT), scene);
  }
}
