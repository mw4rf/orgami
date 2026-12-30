package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.command.Command;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.command.PaletteItem;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.session.CalendarOutcome;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;

/** The calendar exported from the window. */
@ExtendWith(HeadlessFx.class)
class CalendarActionsTest {
  private static final String TEXT =
      "* TODO First\nSCHEDULED: <2026-12-02 Wed 10:00>\n"
          + "* TODO Second\nDEADLINE: <2026-12-04 Fri>\n"
          + "* Third\n<2026-12-05 Sat>\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Scene scene;
  private Path org;
  private Path output;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    org = files.write("a.org", TEXT);
    output = files.root().resolve("orgami.ics");
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void preferences(String output, String more) {
    files.preferences(
        "[ical]\nenabled = true\noutput = "
            + TestWorkspace.quoted(output)
            + "\n"
            + more
            + "\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n");
  }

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
      new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.awaitLayout(scene);
  }

  private Command command() {
    return window.commands().get(CommandId.EXPORT_CALENDAR);
  }

  private String status() {
    Label label = (Label) scene.lookup(".calendar-status");
    return HeadlessFx.call(() -> label.isVisible() ? label.getText() : "");
  }

  /** Exports, and returns what the status bar says of it. */
  private String export() {
    HeadlessFx.waitUntil("enabled", () -> !command().disabled().get());
    HeadlessFx.run(command()::run);
    HeadlessFx.waitUntil(
        "end", () -> !((Label) scene.lookup(".calendar-status")).getText().isEmpty());
    HeadlessFx.awaitLayout(scene);
    return status();
  }

  private String failure(String reason) {
    assertEquals("Calendar not exported: " + reason, export());
    return refusals().getFirst().text();
  }

  private List<Banner> refusals() {
    return HeadlessFx.call(() ->
        window.banners().banners().stream()
            .filter(banner -> banner.tone() == Banner.Tone.REFUSAL)
            .toList());
  }

  private List<String> offered() {
    return HeadlessFx.call(() -> {
      List<String> names =
          new ArrayList<>(window.paletteItems().stream().map(PaletteItem::title).toList());
      ((MenuBar) scene.lookup(".menu-bar"))
          .getMenus().getFirst().getItems().stream().map(MenuItem::getText).forEach(names::add);
      return names.stream().filter("Export Calendar"::equals).toList();
    });
  }

  @Test
  void theCommandWritesTheCalendarAndNothingElseDoes() {
    preferences(output.toString(), "");
    open();
    assertEquals(2, offered().size());
    assertEquals("", status());
    files.edit(org, "Third", "Fourth");
    session.refresh();
    TestWorkspace.await(
        session,
        state ->
            state.content().listedFiles().stream()
                .flatMap(file -> file.entries().stream())
                .anyMatch(entry -> entry.title().equals("Fourth")));
    assertFalse(Files.exists(output));

    assertEquals("Calendar exported: 2 events in orgami.ics", export());
    String first = files.read(output);
    assertTrue(first.startsWith("BEGIN:VCALENDAR\r\n"));
    assertTrue(first.contains("First") && first.contains("Second"));
    assertEquals(List.of(), refusals());

    // It replaces its own file.
    files.edit(org, "Second", "Renamed");
    session.refresh();
    TestWorkspace.await(
        session,
        state ->
            state.content().listedFiles().stream()
                .flatMap(file -> file.entries().stream())
                .anyMatch(entry -> entry.title().equals("Renamed")));
    export();
    assertTrue(files.read(output).contains("Renamed"));
  }

  @Test
  void thereIsNoCommandWithoutThePreference() {
    files.preferences("[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
    open();
    assertEquals(List.of(), offered());
    HeadlessFx.run(command()::run);
    AtomicReference<CalendarOutcome> outcome = new AtomicReference<>();
    session.exportCalendar(outcome::set);
    HeadlessFx.waitUntil("answer", () -> outcome.get() != null);
    assertInstanceOf(CalendarOutcome.NotStarted.class, outcome.get());
    assertFalse(Files.exists(output));
  }

  @Test
  void aFileThatOrgamiDidNotWriteIsLeftAsItIs() {
    String foreign = "BEGIN:VCALENDAR\r\nPRODID:-//another//EN\r\nEND:VCALENDAR\r\n";
    files.write("orgami.ics", foreign);
    preferences(output.toString(), "");
    open();
    assertTrue(failure("orgami did not make the file that is there").contains(output.toString()));
    assertEquals(foreign, files.read(output));

    // Once it is moved away the export works, and the explanation goes.
    try {
      Files.move(output, files.root().resolve("other.ics"));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    assertTrue(export().startsWith("Calendar exported"));
    assertEquals(List.of(), refusals());
  }

  /** The include pattern makes a file of the workspace of one whose name does not say so. */
  @Test
  void aFileOfTheWorkspaceIsNeverTheOutput() {
    Path notes = files.write("notes.txt", "* Note\n");
    files.preferences(
        "[ical]\nenabled = true\noutput = "
            + TestWorkspace.quoted(notes)
            + "\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\ninclude = [\"*.org\", \"*.txt\"]\n");
    open();
    failure("the file is one of the folder that is open");
    assertEquals("* Note\n", files.read(notes));
    assertEquals(TEXT, files.read(org));
  }

  @Test
  void otherFailuresSayWhy() {
    preferences(directory.resolve("nowhere/orgami.ics").toString(), "");
    open();
    failure("the folder of the file does not exist");
    change(output.toString(), "include = \"(\"");
    assertTrue(export().startsWith("Calendar not exported: the query of the entries is not valid"));
    change("orgami.ics", "");
    failure("the path of the file is not complete");
    change(output.toString(), "[safety]\ndry_run = true");
    failure("this is a dry run");
    assertFalse(Files.exists(output));
  }

  private void change(String output, String more) {
    preferences(output, more);
    AtomicReference<SessionState> before = new AtomicReference<>();
    HeadlessFx.run(() -> before.set(session.stateProperty().get()));
    session.refresh();
    TestWorkspace.await(session, state -> !state.preferences().equals(before.get().preferences()));
  }

  /** Whatever holds the writes of Org files holds this one: git may have the file as well. */
  @Test
  void nothingIsWrittenWhileWritesAreHeld() {
    preferences(output.toString(), "");
    open();
    session.writer().hold();
    failure("a synchronisation is running");
    assertFalse(Files.exists(output));
    session.writer().release();
    assertTrue(export().startsWith("Calendar exported"));
  }

  @Test
  void theWorkIsNotDoneOnTheThreadOfTheInterface() {
    AtomicReference<Boolean> onInterface = new AtomicReference<>();
    preferences(output.toString(), "");
    var loader = files.loader;
    files.loader =
        work ->
            loader.execute(() -> {
              onInterface.set(Platform.isFxApplicationThread());
              work.run();
            });
    open();
    onInterface.set(null);
    export();
    assertEquals(false, onInterface.get());
  }

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    String name = "calendar-" + language.name().toLowerCase(Locale.ROOT) + "-";
    preferences(output.toString(), "");
    open();
    export();
    Snapshots.save(name + "done", scene.lookup(".status-bar"));
    files.write(output, "foreign".getBytes(StandardCharsets.UTF_8));
    export();
    Snapshots.save(name + "refused", scene);
  }
}
