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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.input.KeyCode;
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
import orgami.app.controls.CalendarsPopover;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarModel.Row;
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

  @TempDir private Path directory;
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
        List.of("Refresh", "Other Calendars…"), lines.subList(lines.size() - 2, lines.size()));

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
    Node row = row("Zqx Home");
    assertEquals("Zqx Home, Zqx Club, hidden", fx(row::getAccessibleText));
    HeadlessFx.type(KeyCode.SPACE);
    awaitWritten(List.of(), List.of());
    await("shown", () -> row("Zqx Home").getAccessibleText().endsWith("shown"));
    HeadlessFx.type(KeyCode.DOWN, KeyCode.SPACE);
    awaitWritten(List.of(), List.of("Zqx Club/Zqx Work"));
    assertEquals(before, asked());
  }

  private Node row(String label) {
    return fx(() ->
        scene.getRoot().lookupAll(".sidebar-row").stream()
            .filter(node ->
                node instanceof javafx.scene.control.ListCell<?> cell
                    && cell.isVisible()
                    && cell.getItem() instanceof Row row
                    && row.label().equals(label))
            .findFirst()
            .orElseThrow());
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
}
