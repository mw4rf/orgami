package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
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
import orgami.app.platform.SystemCalendar;
import orgami.app.platform.SystemCalendar.State;
import orgami.app.platform.SystemEvent;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;
import orgami.store.ChangeDetector;
import orgami.store.Log;
import orgami.store.LogFile;

/**
 * The events of calendar files in the window (DEC-041), with files made here. The day is Thursday
 * 29 February 2024. Every text of an event has a word that is nowhere else.
 */
@ExtendWith(HeadlessFx.class)
class CalendarFilesTest {
  private static final LocalDate TODAY = LocalDate.of(2024, 2, 29);
  private static final String MARKER = "zqx";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Path calendars;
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
    files.timing =
        new ChangeDetector.Timing(Duration.ofMillis(50), Duration.ofMillis(1), Duration.ofHours(1));
    files.write("a.org", "* TODO Walk\n<2024-02-29 Thu 10:00-11:00>\n");
    calendars = files.home().resolve("calendars");
    write("home.ics", "Zqx dentist", "Zqx holiday");
    log = new LogFile(files.data().resolve("logs"));
    Log.sendTo(Optional.of(log));
  }

  @AfterEach
  void close() {
    // The thread that looks for changes ends with the preference.
    preferences("");
    session.refresh();
    awaitEvents(0);
    HeadlessFx.run(() -> Clipboard.getSystemClipboard().setContent(new ClipboardContent()));
    files.close();
    Log.sendTo(Optional.empty());
    log.close();
  }

  // --- Support -----------------------------------------------------------------

  private Path write(String name, String... titles) {
    StringBuilder text = new StringBuilder("BEGIN:VCALENDAR\r\n");
    for (String title : titles) {
      text.append("BEGIN:VEVENT\r\nDTSTART:20240229\r\nSUMMARY:")
          .append(title)
          .append("\r\nEND:VEVENT\r\n");
    }
    return files.write(
        calendars.resolve(name),
        text.append("END:VCALENDAR\r\n").toString().getBytes(StandardCharsets.UTF_8));
  }

  private void preferences(String settings) {
    files.preferences(
        settings
            + "\n[ical]\nenabled = true\noutput = "
            + TestWorkspace.quoted(files.root().resolve("orgami.ics"))
            + "\ninclude = \"not done\"\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");
  }

  private static String on(String... paths) {
    return "calendar.system_events = true\ncalendar.ics = ["
        + String.join(", ", Stream.of(paths).map(path -> '"' + path + '"').toList())
        + "]\n";
  }

  private void open(String settings, SystemCalendar system) {
    preferences(settings);
    Messages messages = Messages.load(Language.ENGLISH);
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
              system,
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), 1000, 900);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, value -> value.phase() instanceof Ready);
  }

  private void change(String settings) {
    preferences(settings);
    session.refresh();
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(CalendarFilesTest::all))
        : Stream.of(node);
  }

  private static boolean isInSight(Node node) {
    return node == null || node.isVisible() && isInSight(node.getParent());
  }

  private List<String> drawn() {
    return all(scene.getRoot())
        .filter(node ->
            node.getStyleClass().contains("event-line")
                || node.getStyleClass().contains("entry-chip")
                    && node.getPseudoClassStates().contains(PseudoClass.getPseudoClass("event")))
        .filter(CalendarFilesTest::isInSight)
        .map(Node::getAccessibleText)
        .toList();
  }

  private void awaitEvents(int count) {
    HeadlessFx.waitUntil(count + " events", () -> drawn().size() == count);
    HeadlessFx.awaitLayout(scene);
  }

  private boolean isDrawn(String title) {
    return HeadlessFx.call(() -> drawn().stream().anyMatch(text -> text.contains(title)));
  }

  private List<Banner> banners(Kind kind) {
    return HeadlessFx.call(() -> shown(kind));
  }

  private List<Banner> shown(Kind kind) {
    return window.banners().banners().stream()
        .filter(banner -> banner.subject().kind() == kind)
        .toList();
  }

  private static String text(Path path) {
    try {
      return new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  // --- Tests -------------------------------------------------------------------

  @Test
  void theyAreShownOnASystemWithoutACalendarAndFollowTheFiles() throws IOException {
    open(on("~/calendars"), SystemCalendar.NONE);
    awaitEvents(2);
    assertTrue(isDrawn("Zqx dentist"));
    // The user has named files because the system has no calendar: nothing to be said of it.
    assertEquals(List.of(), banners(Kind.SYSTEM_CALENDAR));

    write("home.ics", "Zqx baker");
    awaitEvents(1);
    assertTrue(isDrawn("Zqx baker"));

    write("work.ics", "Zqx office");
    awaitEvents(2);
    Files.delete(calendars.resolve("home.ics"));
    awaitEvents(1);
    assertTrue(isDrawn("Zqx office"));
    assertEquals(List.of(), banners(Kind.CALENDAR_FILES));
  }

  @Test
  void aFileThatCannotBeReadIsNamedOnce() {
    open(on("~/calendars", "../home/broken.ics", "~/none.ics"), SystemCalendar.NONE);
    awaitEvents(2);
    HeadlessFx.waitUntil("notice", () -> !shown(Kind.CALENDAR_FILES).isEmpty());
    Banner told = banners(Kind.CALENDAR_FILES).getFirst();
    assertEquals("2 calendar files could not be read", told.title());
    Path broken = files.home().resolve("broken.ics");
    assertEquals(
        broken
            + ": there is no such file or folder.\n"
            + files.home().resolve("none.ics")
            + ": there is no such file or folder.",
        told.text());

    files.write(broken, "zqx secret".getBytes(StandardCharsets.UTF_8));
    HeadlessFx.waitUntil(
        "another reason",
        () ->
            shown(Kind.CALENDAR_FILES).stream()
                .anyMatch(
                    banner -> banner.text().contains("broken.ics: it is not a whole iCalendar")));
    assertEquals(1, banners(Kind.CALENDAR_FILES).size());
    assertFalse(banners(Kind.CALENDAR_FILES).getFirst().text().contains("zqx"));

    change(on("~/calendars"));
    HeadlessFx.waitUntil("no notice", () -> shown(Kind.CALENDAR_FILES).isEmpty());
    awaitEvents(2);
  }

  /** The two are shown together, by the same names, and a dry run stops the native one only. */
  @Test
  void theyAreBesideThoseOfTheSystem() {
    FakeSystemCalendar system =
        new FakeSystemCalendar()
            .with(
                SystemEvent.allDay(
                    "Zqx parade", TODAY, TODAY, "Zqx town", Optional.empty(), Optional.empty()));
    open(on("~/calendars"), system);
    awaitEvents(3);

    change(on("~/calendars") + "calendar.system_calendars = [\"home\"]\n");
    awaitEvents(2);
    assertFalse(isDrawn("parade"));
    change(on("~/calendars") + "calendar.system_calendars = [\"Zqx town\"]\n");
    awaitEvents(1);

    change(on("~/calendars") + "safety.dry_run = true\n");
    awaitEvents(2);
    assertFalse(isDrawn("parade"));

    change(on());
    awaitEvents(1);
    assertTrue(isDrawn("parade"));
  }

  /** A refusal is said when there is nothing else to show. */
  @Test
  void aRefusalOfTheSystemIsSaidOnlyWithoutFiles() {
    FakeSystemCalendar system = new FakeSystemCalendar();
    system.state = State.REFUSED;
    open(on("~/calendars"), system);
    awaitEvents(2);
    assertEquals(List.of(), banners(Kind.SYSTEM_CALENDAR));

    change(on());
    HeadlessFx.waitUntil("notice", () -> !shown(Kind.SYSTEM_CALENDAR).isEmpty());
    awaitEvents(0);
  }

  @Test
  void theirFilesAreNeverWrittenAndTheirTextsGoNowhere() throws IOException {
    Path file = calendars.resolve("home.ics");
    FileTime before = Files.getLastModifiedTime(file);
    byte[] bytes = Files.readAllBytes(file);
    open(on("~/calendars", "~/none.ics"), SystemCalendar.NONE);
    awaitEvents(2);

    run(CommandId.EXPORT_CALENDAR);
    HeadlessFx.waitUntil("export", () -> Files.exists(files.root().resolve("orgami.ics")));
    run(CommandId.COPY_DIAGNOSTICS);
    HeadlessFx.waitUntil("report", () -> Clipboard.getSystemClipboard().hasString());
    String report = HeadlessFx.call(() -> Clipboard.getSystemClipboard().getString());
    assertFalse(report.toLowerCase(Locale.ROOT).contains(MARKER));
    assertFalse(report.contains("none.ics"));
    assertTrue(report.lines().anyMatch(line -> line.matches(".*calendar\\.files\\W+1")), report);
    assertTrue(report.lines().anyMatch(line -> line.matches(".*calendar\\.events\\W+2")), report);

    change("");
    awaitEvents(0);
    assertArrayEquals(bytes, Files.readAllBytes(file));
    assertEquals(before, Files.getLastModifiedTime(file));
    try (Stream<Path> paths = Files.walk(directory)) {
      assertEquals(
          List.of(file),
          paths
              .filter(Files::isRegularFile)
              .filter(path -> text(path).toLowerCase(Locale.ROOT).contains(MARKER))
              .toList());
    }
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }
}
