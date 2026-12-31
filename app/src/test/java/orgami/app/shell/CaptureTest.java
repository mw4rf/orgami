package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.PlaceChooser;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.CapturePlace;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.Systems;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CaptureSheet;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.When;
import orgami.engine.preferences.PreferencesReader;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.store.WritePolicy;

/**
 * The capture of new entries in the window, down to the bytes of the files (plan/FIDELITY.md F11,
 * F21). Unless said otherwise the bytes expected are those that Emacs writes.
 */
@ExtendWith(HeadlessFx.class)
class CaptureTest {
  private static final Path CASES = Path.of("..", "oracle", "cases");
  private static final Pattern SETTINGS =
      Pattern.compile(":settings \"((?:[^\"\\\\]|\\\\.)*)\"", Pattern.DOTALL);
  private static final String ALL =
      "\n[[view]]\nname = \"All\"\n[[view.block]]\nquery = \"done or not done\"\n";

  /** Templates that have nothing to do with those of the samples (DEC-026). */
  private static final String OTHER_TEMPLATES =
      """
      capture.position = "last-child"
      [[capture.template]]
      name = "Seeds to order"
      key = "gs"
      target = { file = "garden.org", outline = ["Orders"] }
      keyword = "BUY"
      tags = ["seeds"]
      scheduled = "ask"
      properties = { SHOP = "none yet" }
      body = "How many:"
      [[capture.template]]
      name = "Garden log"
      key = "gl"
      target = { datetree = "garden.org", outline = ["Log"] }
      [[capture.template]]
      name = "Below this"
      key = "b"
      target = { selected = true }
      [[capture.template]]
      name = "Anywhere"
      key = "g"
      target = { ask = true }
      position = "ask"
      """;

  private static final String GARDEN =
      "#+TODO: BUY | BOUGHT\n* Beds\n** North\n* Orders\n** BUY Peas\n* Log\n";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private WindowState state;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = LocalDate.of(2024, 2, 29);
    if (!layout().isEmpty()) {
      files.layout = Optional.empty();
    }
    WindowState first = WindowState.DEFAULT;
    state =
        new WindowState(
            first.width(),
            first.height(),
            first.position(),
            first.fullScreen(),
            first.panes(),
            first.sidebarGroups(),
            Optional.of(new WindowState.ShownView("All")),
            first.captured(),
            first.closedEntries(),
            first.systemEvents(),
            first.sidebarOrders(),
            first.entriesColumn(),
            first.tags());
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  /** Asks on the JavaFX thread, also from there. */
  private static <T> T fx(Callable<T> question) {
    if (!Platform.isFxApplicationThread()) {
      return HeadlessFx.call(question);
    }
    try {
      return question.call();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /** Further preferences, after those that have no table. */
  String layout() {
    return "";
  }

  private void open(String settings) {
    open(settings, 1000, 900);
  }

  private void open(String settings, double width, double height) {
    // Tables come last: what has no table goes before them.
    files.preferences(
        settings
            + layout()
            + "\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + ALL);
    session = files.session(Optional.empty());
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
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, now -> now.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil(
        "list", () -> list().statusProperty().get() == AgendaListView.Status.READY);
  }

  private AgendaListView list() {
    return workbench.list().list();
  }

  private void select(String title) {
    HeadlessFx.waitUntil("row", () -> list().select(row -> row.plainTitle().equals(title)));
    HeadlessFx.run(list()::requestFocus);
    HeadlessFx.waitUntil("selection", () -> workbench.selectedEntriesProperty().get().size() == 1);
  }

  private CaptureSheet start(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
    return sheet();
  }

  private CaptureSheet sheet() {
    CaptureSheet sheet = fx(() -> workbench.captures().sheet());
    assertNotNull(sheet);
    return sheet;
  }

  private boolean isOpen() {
    return HeadlessFx.call(() -> window.sheets().openProperty().get());
  }

  private void title(String text) {
    HeadlessFx.run(() -> {
      sheet().title().requestFocus();
      sheet().title().setText(text);
    });
  }

  private List<LineDiff.Line> awaitLines(String added) {
    HeadlessFx.waitUntil(
        "lines",
        () ->
            sheet().lines().lines().stream()
                .anyMatch(
                    line -> line.kind() == LineDiff.Kind.ADDED && line.text().contains(added)));
    return HeadlessFx.call(() -> sheet().lines().lines());
  }

  private void awaitClosed() {
    HeadlessFx.waitUntil("closed", () -> !window.sheets().openProperty().get());
    HeadlessFx.awaitLayout(scene);
  }

  private String awaitProblem() {
    HeadlessFx.waitUntil("problem", () -> !sheet().problem().isEmpty());
    HeadlessFx.awaitLayout(scene);
    return HeadlessFx.call(() -> sheet().problem());
  }

  private void choosePlace(String typed, String written) {
    String name = TestWorkspace.shown(written);
    PlaceChooser chooser = sheet().chooser();
    HeadlessFx.run(chooser.button()::fire);
    HeadlessFx.run(() -> chooser.field().setText(typed));
    HeadlessFx.waitUntil(
        "place " + name, () -> chooser.shown().stream().anyMatch(row -> row.name().equals(name)));
    HeadlessFx.run(() ->
        chooser.shown().stream()
            .filter(row -> row.name().equals(name))
            .findFirst()
            .orElseThrow()
            .chosen()
            .run());
    HeadlessFx.run(() -> {
      if (chooser.isOpen()) {
        chooser.button().fire();
      }
    });
  }

  private void choosePosition(String name) {
    HeadlessFx.run(() ->
        sheet().order().getItems().stream()
            .filter(item -> item.getText().equals(name))
            .findFirst()
            .orElseThrow()
            .fire());
  }

  /** In a text of several lines the key writes a tab, unless Control is held. */
  private static void tab(boolean withControl) {
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      if (withControl) {
        robot.keyPress(KeyCode.CONTROL);
      }
      robot.keyType(KeyCode.TAB);
      if (withControl) {
        robot.keyRelease(KeyCode.CONTROL);
      }
    });
  }

  private Button button(String text) {
    return HeadlessFx.call(() ->
        all(scene.getRoot())
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(node -> node.isVisible() && text.equals(node.getText()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no button " + text)));
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(CaptureTest::all))
        : Stream.of(node);
  }

  private static byte[] bytes(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String text(Path file) {
    return new String(bytes(file), StandardCharsets.UTF_8);
  }

  private static List<String> lines(String text) {
    return text.isEmpty() ? List.of() : List.of(text.split("(?<=\n)"));
  }

  /**
   * The lines that were shown are what the file has more, at the same places, down to their ends:
   * without them it is the file from before.
   */
  private static void assertShown(List<LineDiff.Line> shown, String before, String after) {
    List<String> now = lines(after);
    List<String> then = new ArrayList<>(now);
    List<LineDiff.Line> added =
        shown.stream().filter(line -> line.kind() == LineDiff.Kind.ADDED).toList();
    assertFalse(added.isEmpty());
    for (LineDiff.Line line : shown) {
      if (line.kind() != LineDiff.Kind.REMOVED) {
        assertEquals(now.get(line.number()), line.text());
      }
    }
    for (LineDiff.Line line : added.reversed()) {
      then.remove(line.number());
    }
    Iterator<LineDiff.Line> removed =
        shown.stream().filter(line -> line.kind() == LineDiff.Kind.REMOVED).iterator();
    while (removed.hasNext()) {
      LineDiff.Line line = removed.next();
      then.add(line.number(), line.text());
    }
    assertEquals(lines(before), then);
  }

  /** The preferences that an oracle case has in its Emacs string. */
  private static String settings(String name) {
    Matcher matcher = SETTINGS.matcher(text(CASES.resolve(name).resolve("case.el")));
    assertTrue(matcher.find(), name);
    return matcher.group(1).replaceAll("\\\\(.)", "$1");
  }

  // --- The bytes that Emacs writes -------------------------------------------

  @ParameterizedTest
  @ValueSource(
      strings = {
        "capture-top-level-first",
        "capture-top-level-last",
        "capture-first-child",
        "capture-last-child",
        "capture-deep-path",
        "capture-datetree-day-between",
        "capture-datetree-day-exists",
        "capture-datetree-under-heading",
        "capture-selected",
        "capture-selected-last",
        "capture-new-file",
        "capture-new-file-datetree",
        "capture-new-file-full",
        "capture-full"
      })
  void theLinesShownAreTheBytesWrittenAndThoseOfEmacs(String name) {
    boolean selected = name.startsWith("capture-selected");
    boolean creates = name.startsWith("capture-new-file");
    Path expected =
        CASES
            .resolve(name)
            .resolve(
                selected ? "expected.org" : creates ? "expected/new.org" : "expected/target.org");
    String before =
        creates
            ? ""
            : text(CASES.resolve(name).resolve(selected ? "input.org" : "files/target.org"));
    Path file = files.root().resolve(creates ? "new.org" : "target.org");
    if (creates) {
      files.write("other.org", "* Other\n");
    } else {
      files.write("target.org", before);
    }
    open(settings(name));
    if (selected) {
      select("Walk");
    }

    start(CommandId.CAPTURE);
    HeadlessFx.type(KeyCode.Z);
    assertTrue(HeadlessFx.call(() -> sheet().title().isFocused()));
    assertEquals("", HeadlessFx.call(() -> sheet().title().getText()));
    boolean full = name.equals("capture-full");
    if (full) {
      HeadlessFx.run(
          () -> sheet().date(PlanningKeyword.DEADLINE).setText("2024-03-04 10:00-11:30"));
    }
    title(full ? "New entry" : "New");
    List<LineDiff.Line> shown = awaitLines("New");
    assertEquals(!creates, Files.exists(file));
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();

    assertArrayEquals(bytes(expected), bytes(file));
    assertShown(shown, before, text(file));
    if (!creates) {
      HeadlessFx.run(window.commands().get(CommandId.UNDO)::run);
      HeadlessFx.waitUntil("undone", () -> text(file).equals(before));
    }
  }

  /** The user answers what the template of the case says: the bytes are the same. */
  @Test
  void theDestinationAndThePositionThatAreAskedForGiveTheBytesOfTheTemplate() {
    String name = "capture-last-child";
    String before = text(CASES.resolve(name).resolve("files/target.org"));
    Path file = files.write("target.org", before);
    open("capture.position = \"ask\"");
    start(CommandId.CAPTURE);
    choosePlace("plan", "target.org › Plan");
    choosePosition("Last");
    title("New");
    List<LineDiff.Line> shown = awaitLines("New");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertArrayEquals(bytes(CASES.resolve(name).resolve("expected/target.org")), bytes(file));
    assertShown(shown, before, text(file));
  }

  @Test
  void theTitleLineGivesTheStateThePriorityAndTheTags() {
    String name = "capture-priority";
    Path file = files.write("target.org", text(CASES.resolve(name).resolve("files/target.org")));
    open("");
    start(CommandId.CAPTURE);
    choosePlace("plan", "target.org › Plan");
    title("TODO [#A] New :a:");
    awaitLines("New");
    assertEquals(
        "State TODO, as Org reads the start of a title · Priority A · Tags: a",
        HeadlessFx.call(() -> sheet().reading()));
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertArrayEquals(bytes(CASES.resolve(name).resolve("expected/target.org")), bytes(file));
  }

  /** No case of the oracle: the rule of plan/CONFIG.md §8, which the tests of the engine have. */
  @Test
  void byDateTheNewEntryGoesAmongTheOpenOnes() {
    String before =
        "* A\nSCHEDULED: <2024-03-09 Sat>\n* B\nSCHEDULED: <2024-03-01 Fri>\n* DONE C\n";
    Path file = files.write("target.org", before);
    open("capture.position = \"by-date-desc\"");
    start(CommandId.CAPTURE);
    title("New sched:2024-03-04");
    List<LineDiff.Line> shown = awaitLines("New");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertEquals(
        "* A\nSCHEDULED: <2024-03-09 Sat>\n* New\nSCHEDULED: <2024-03-04 Mon>\n"
            + "* B\nSCHEDULED: <2024-03-01 Fri>\n* DONE C\n",
        text(file));
    assertShown(shown, before, text(file));
  }

  // --- Without and with templates --------------------------------------------

  @Test
  void withoutATemplateThereIsATitleATextAndAPlace() {
    Path file = files.write("a.org", "* A\n");
    open("");
    select("A");
    start(CommandId.CAPTURE);
    assertTrue(HeadlessFx.call(() -> sheet().title().isFocused()));
    assertFalse(HeadlessFx.call(() -> sheet().templates().getParent().isVisible()));
    assertFalse(HeadlessFx.call(() -> sheet().order().getParent().isVisible()));
    HeadlessFx.run(() -> sheet().body().setText("Some text."));
    title("New");
    HeadlessFx.run(sheet().body()::requestFocus);
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    awaitClosed();
    assertEquals("* New\nSome text.\n* A\n", text(file));
    HeadlessFx.waitUntil("the focus is back", () -> list().isFocused());

    Banner banner = HeadlessFx.call(() -> window.banners().banners().getFirst());
    assertEquals("New entry in a.org", banner.title());
    HeadlessFx.run(button("Show File")::fire);
    HeadlessFx.waitUntil(
        "file", () -> workbench.outline().outline().list().listProperty().get().size() > 0);
  }

  @Test
  void aTitleIsNeeded() {
    Path file = files.write("a.org", "* A\n");
    open("");
    start(CommandId.CAPTURE);
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals("Type a title.", awaitProblem());
    title("TODO sched:");
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals("One of the dates cannot be read.", awaitProblem());
    assertTrue(HeadlessFx.call(() -> sheet().reading()).startsWith("Write a date after sched:"));
    assertEquals("* A\n", text(file));
  }

  @Test
  void anotherSetOfTemplatesWorksTheSame() {
    Path file = files.write("garden.org", GARDEN);
    open(OTHER_TEMPLATES);
    CaptureSheet sheet = start(CommandId.CAPTURE);
    assertTrue(HeadlessFx.call(sheet.templates()::isFocused));

    // "g" is a key and the start of two others: it waits.
    HeadlessFx.type(KeyCode.G);
    assertTrue(HeadlessFx.call(sheet.templates()::isFocused));
    assertTrue(HeadlessFx.call(() -> sheet.order().getParent().isVisible()));
    HeadlessFx.type(KeyCode.S);
    assertTrue(HeadlessFx.call(sheet.title()::isFocused));
    assertFalse(HeadlessFx.call(() -> sheet.order().getParent().isVisible()));
    assertEquals("How many:", HeadlessFx.call(() -> sheet.body().getText()));
    assertEquals("today", HeadlessFx.call(() -> sheet.date(PlanningKeyword.SCHEDULED).getText()));
    HeadlessFx.run(() -> sheet.date(PlanningKeyword.SCHEDULED).setText("fri 9:30"));
    title("Beans :spring:");
    awaitLines("Beans");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    String ordered =
        "** BUY Beans"
            + " ".repeat(77 - "** BUY Beans".length() - ":seeds:spring:".length())
            + ":seeds:spring:\nSCHEDULED: <2024-03-01 Fri 09:30>\n"
            + ":PROPERTIES:\n:SHOP:     none yet\n:END:\nHow many:\n";
    String after = GARDEN.replace("** BUY Peas\n", "** BUY Peas\n" + ordered);
    assertEquals(after, text(file));

    start(CommandId.CAPTURE);
    HeadlessFx.type(KeyCode.G, KeyCode.L);
    title("Rain");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertEquals(
        after + "** 2024\n*** 2024-02 February\n**** 2024-02-29 Thursday\n***** Rain\n",
        text(file));
  }

  /** What the user has typed is not lost when he sees that another template fits better. */
  @Test
  void anotherTemplateKeepsWhatWasTyped() {
    files.write("garden.org", GARDEN);
    open(OTHER_TEMPLATES);
    CaptureSheet sheet = start(CommandId.CAPTURE);
    HeadlessFx.type(KeyCode.G, KeyCode.S);
    title("Beans");
    HeadlessFx.run(() -> sheet.templates().getSelectionModel().select(0));
    assertEquals("Beans", HeadlessFx.call(() -> sheet.title().getText()));
    assertEquals("", HeadlessFx.call(() -> sheet.body().getText()));
    HeadlessFx.run(() -> {
      sheet.body().setText("Mine.");
      sheet.templates().getSelectionModel().select(1);
    });
    assertEquals("Mine.", HeadlessFx.call(() -> sheet.body().getText()));
  }

  // --- Under the selected entry ----------------------------------------------

  @Test
  void theCommandForTheSelectionPutsTheEntryUnderItWhateverTheTemplate() {
    Path file = files.write("garden.org", GARDEN);
    open(OTHER_TEMPLATES);
    assertTrue(
        HeadlessFx.call(() -> window.commands().get(CommandId.CAPTURE_HERE).disabled().get()));
    select("North");
    CaptureSheet sheet = start(CommandId.CAPTURE_HERE);
    HeadlessFx.type(KeyCode.G, KeyCode.S);
    title("Beans");
    awaitLines("*** BUY Beans");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertTrue(text(file).contains("** North\n*** BUY Beans"));
    assertNotNull(sheet);
  }

  @Test
  void aTemplateForTheSelectionSaysThatThereIsNone() {
    Path file = files.write("garden.org", GARDEN);
    open(OTHER_TEMPLATES);
    HeadlessFx.run(() -> list().select(_ -> false));
    HeadlessFx.waitUntil("no selection", () -> workbench.selectedEntriesProperty().get().isEmpty());
    start(CommandId.CAPTURE);
    HeadlessFx.type(KeyCode.B);
    title("Beans");
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals(
        "The entry goes under the selected one, and no single entry is selected.", awaitProblem());
    assertEquals(GARDEN, text(file));
  }

  /** The entry is found again in a file that another program has changed meanwhile. */
  @Test
  void theSelectedEntryIsFollowedWhileTheSheetIsOpen() {
    Path file = files.write("a.org", "* A\n* B\n");
    open("");
    select("B");
    start(CommandId.CAPTURE_HERE);
    title("New");
    awaitLines("** New");
    files.edit(file, "* A\n", "* Zero\n* A\n");
    files.refresh(session, file);
    HeadlessFx.waitUntil(
        "lines", () -> sheet().lines().lines().stream().anyMatch(line -> line.number() == 3));
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertEquals("* Zero\n* A\n* B\n** New\n", text(file));
  }

  // --- Files that do not exist -----------------------------------------------

  /** plan/SAFETY.md §8: the application deletes no Org file, not even one that it made. */
  @Test
  void aNewFileIsMadeAndItsUndoIsRefused() {
    files.write("a.org", "* A\n");
    open("");
    start(CommandId.CAPTURE);
    choosePlace("ideas.org", "ideas.org");
    title("New");
    awaitLines("New");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    Path made = files.root().resolve("ideas.org");
    byte[] written = bytes(made);
    assertArrayEquals(
        bytes(CASES.resolve("capture-new-file").resolve("expected/new.org")), written);

    HeadlessFx.waitUntil("undo", () -> !window.commands().get(CommandId.UNDO).disabled().get());
    HeadlessFx.run(window.commands().get(CommandId.UNDO)::run);
    HeadlessFx.waitUntil(
        "refused",
        () ->
            window.banners().banners().stream()
                .anyMatch(banner -> banner.tone() == Banner.Tone.REFUSAL));
    assertEquals(
        messages.text("undo.created-file"),
        HeadlessFx.call(() -> window.banners().banners().getFirst().text()));
    assertArrayEquals(written, bytes(made));
  }

  /** The folder above cannot be flushed: an entry that is said to be written might be lost. */
  @Test
  void noFileIsMadeInAFolderThatTheDiskMayNotKeep() throws IOException {
    Systems.needPosix("no directory that takes a file and cannot be flushed");
    files.write("a.org", "* A\n");
    Path above = Files.createDirectories(files.root().resolve("my/notes")).getParent();
    open("notes.roots = [\"my/notes\"]");
    start(CommandId.CAPTURE);
    choosePlace("my/notes/ideas.org", "my/notes/ideas.org");
    title("New");
    awaitLines("New");
    var before = Files.getPosixFilePermissions(above);
    Files.setPosixFilePermissions(
        above, java.nio.file.attribute.PosixFilePermissions.fromString("-wx------"));
    Path made = files.root().resolve("my/notes/ideas.org");
    try {
      HeadlessFx.type(KeyCode.ENTER);
      HeadlessFx.waitUntil(
          "refused",
          () ->
              sheet().lookupAll(".label").stream()
                  .anyMatch(label ->
                      label instanceof javafx.scene.control.Label one
                          && messages
                              .text("capture.folder.not-kept", TestWorkspace.shown("my/notes"))
                              .equals(one.getText())));
    } finally {
      Files.setPosixFilePermissions(above, before);
    }
    assertFalse(Files.exists(made));

    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertTrue(Files.exists(made));
  }

  // --- The identifier --------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"lower,false", "upper,false", "lower,true"})
  void theEntryGetsAnIdentifierThatNoOtherHasAndOneUndoTakesAll(String letters, boolean here) {
    String taken = "11111111-aaaa-4aaa-8aaa-111111111111";
    String free = "22222222-bbbb-4bbb-8bbb-222222222222";
    String shown = letters.equals("upper") ? taken.toUpperCase(Locale.ROOT) : taken;
    files.write("other.org", "* O\n:PROPERTIES:\n:ID:       " + shown + "\n:END:\n");
    // The entry above has an identifier: the gate finds it by that one.
    String above = "* A\n:PROPERTIES:\n:ID:       above\n:END:\n";
    Path file = files.write("a.org", above);
    open("ids.ensure = \"created\"\nids.case = \"" + letters + "\"");
    Iterator<String> next = List.of(taken, free).iterator();
    HeadlessFx.run(() -> workbench.captures().setIdentifiers(next::next));
    select("A");
    start(here ? CommandId.CAPTURE_HERE : CommandId.CAPTURE);
    title("New");
    List<LineDiff.Line> lines = awaitLines("New");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    String id = letters.equals("upper") ? free.toUpperCase(Locale.ROOT) : free;
    String entry = " New\n:PROPERTIES:\n:ID:       " + id + "\n:END:\n";
    assertEquals(here ? above + "**" + entry : "*" + entry + above, text(file));
    assertShown(lines, above, text(file));

    HeadlessFx.run(window.commands().get(CommandId.UNDO)::run);
    HeadlessFx.waitUntil("undone", () -> text(file).equals(above));
  }

  // --- Refusals --------------------------------------------------------------

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "capture-path-missing|operation.target-not-found",
        "capture-path-duplicate|operation.several-targets"
      })
  void aRefusedCaptureSaysWhyAndKeepsWhatWasTyped(String name, String key) {
    String before = text(CASES.resolve(name).resolve("files/target.org"));
    Path file = files.write("target.org", before);
    open(settings(name));
    start(CommandId.CAPTURE);
    HeadlessFx.type(KeyCode.Z);
    HeadlessFx.run(() -> sheet().body().setText("Text."));
    title("New");
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals(messages.text(key), awaitProblem());
    assertTrue(isOpen());
    assertEquals("New", HeadlessFx.call(() -> sheet().title().getText()));
    assertEquals("Text.", HeadlessFx.call(() -> sheet().body().getText()));
    assertArrayEquals(before.getBytes(StandardCharsets.UTF_8), bytes(file));
  }

  @Test
  void aTextThatOrgWouldReadOtherwiseIsRefusedUntilItIsCorrected() {
    Path file = files.write("a.org", "* A\n");
    open("");
    start(CommandId.CAPTURE);
    HeadlessFx.run(() -> sheet().body().setText("SCHEDULED: <2024-03-01 Fri>"));
    title("New");
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals(messages.text("operation.body-read-differently"), awaitProblem());
    assertEquals("* A\n", text(file));

    HeadlessFx.run(() -> sheet().body().setText("Text."));
    HeadlessFx.waitUntil("no problem", () -> sheet().problem().isEmpty());
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertEquals("* New\nText.\n* A\n", text(file));
  }

  @Test
  void theUserMayWriteAgainstAnAdvice() {
    AtomicInteger asked = new AtomicInteger();
    files.policy =
        _ ->
            (_, _) -> {
              asked.incrementAndGet();
              return new WritePolicy.Answer.Refuse(
                  new WritePolicy.Reason("emacs.locked", "/x/.#a.org"));
            };
    Path file = files.write("a.org", "* A\n");
    open("");
    start(CommandId.CAPTURE);
    title("New");
    String advice = "Emacs has unsaved changes to this file: /x/.#a.org";
    assertEquals(advice, awaitProblem());
    awaitLines("New");
    // Enter does not go against the advice: the sheet goes on.
    int before = asked.get();
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("asked again", () -> asked.get() > before);
    HeadlessFx.awaitLayout(scene);
    assertTrue(isOpen());
    title("Newer");
    awaitLines("Newer");
    assertEquals(advice, awaitProblem());
    assertEquals("* A\n", text(file));

    HeadlessFx.run(button("Write Anyway")::fire);
    awaitClosed();
    assertEquals("* Newer\n* A\n", text(file));
    // It is a remark now, in place of the news that all went well.
    assertEquals(
        List.of(Banner.Tone.WARNING),
        HeadlessFx.call(() -> window.banners().banners().stream().map(Banner::tone).toList()));
  }

  @Test
  void aDryRunShowsTheLinesAndWritesNothing() {
    Path file = files.write("a.org", "* A\n");
    open("safety.dry_run = true");
    start(CommandId.CAPTURE);
    title("New");
    awaitLines("New");
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals(
        "Dry run: nothing was written\nIn a.org, lines added: 1, lines removed: 0.",
        awaitProblem());
    assertTrue(isOpen());
    assertEquals("* A\n", text(file));
    // The sheet of the capture shows the lines itself: no other one waits behind it.
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitClosed();
    assertFalse(HeadlessFx.call(() -> window.sheets().openProperty().get()));
  }

  // --- The draft, the recent places and the dates ----------------------------

  @Test
  void escapeKeepsWhatIsTypedForTheNextTime() {
    files.write("a.org", "* A\n");
    open("");
    select("A");
    CaptureSheet left = start(CommandId.CAPTURE);
    title("Half a thou");
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitClosed();
    HeadlessFx.waitUntil("the focus is back", () -> list().isFocused());

    assertSame(left, start(CommandId.CAPTURE));
    assertEquals("Half a thou", HeadlessFx.call(() -> sheet().title().getText()));
    HeadlessFx.run(button("Start Over")::fire);
    HeadlessFx.awaitLayout(scene);
    assertTrue(isOpen());
    assertEquals("", HeadlessFx.call(() -> sheet().title().getText()));
  }

  /** The escape key closes the places first, and what is around them after. */
  @Test
  void thePlaceIsChosenWithTheKeyboardAlone() {
    Path file = files.write("garden.org", GARDEN);
    open("");
    start(CommandId.CAPTURE);
    title("Beans");
    HeadlessFx.type(KeyCode.TAB, KeyCode.SPACE);
    PlaceChooser chooser = sheet().chooser();
    assertTrue(HeadlessFx.call(chooser::isOpen));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertFalse(HeadlessFx.call(chooser::isOpen));
    assertTrue(isOpen());
    HeadlessFx.type(KeyCode.SPACE);
    assertTrue(HeadlessFx.call(chooser::isOpen));
    assertTrue(HeadlessFx.call(chooser.field()::isFocused));
    // A field takes characters once it is drawn.
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.type(KeyCode.O, KeyCode.R, KeyCode.D, KeyCode.E, KeyCode.R);
    assertEquals("order", HeadlessFx.call(() -> chooser.field().getText()));
    assertEquals(
        List.of("garden.org › Orders", "garden.org › Orders › Peas"),
        HeadlessFx.call(() -> chooser.shown().stream().map(PlaceChooser.Row::name).toList()));
    HeadlessFx.type(KeyCode.DOWN, KeyCode.UP, KeyCode.ENTER);
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    awaitClosed();
    assertTrue(text(file).contains("* Orders\n** Beans\n"));
  }

  @Test
  void theLastPlacesAreOfferedFirstAndStayInTheStateOfTheWindow() {
    Path file = files.write("garden.org", GARDEN);
    files.write("a.org", "* A\n");
    open("");
    start(CommandId.CAPTURE);
    choosePlace("beds", "garden.org › Beds");
    title("One");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    CapturePlace beds = new CapturePlace(file, List.of("Beds"));
    assertEquals(List.of(beds), HeadlessFx.call(() -> window.state().captured()));

    state = HeadlessFx.call(window::state);
    files.close();
    HeadlessFx.run(window.stage()::close);
    open("");
    start(CommandId.CAPTURE);
    HeadlessFx.waitUntil(
        "suggested", () -> sheet().chooser().button().getText().equals("garden.org › Beds"));
    HeadlessFx.run(sheet().chooser().button()::fire);
    assertEquals(
        "Recent",
        HeadlessFx.call(() ->
            sheet().chooser().shown().stream()
                .filter(row -> row.name().equals("garden.org › Beds"))
                .findFirst()
                .orElseThrow()
                .note()));
    HeadlessFx.type(KeyCode.ESCAPE);
    title("Two");
    awaitLines("Two");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertTrue(text(file).contains("* Beds\n** Two\n** One\n"));
  }

  /** Only what finds the place again is kept: nothing else of an entry, the new one or another. */
  @Test
  void theStateOfTheWindowHoldsNothingButThePlaces() {
    Path file =
        files.write(
            "a.org",
            "* TODO [#A] Plan [0/1] :hidden:\n:PROPERTIES:\n:SECRET: hidden\n:END:\nhidden\n"
                + "** TODO hidden\n");
    open("ids.ensure = \"created\"");
    start(CommandId.CAPTURE);
    choosePlace("plan", "a.org › Plan");
    HeadlessFx.run(() -> sheet().body().setText("hidden"));
    title("TODO hidden sched:fri :hidden:");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
    assertTrue(text(file).contains("SCHEDULED: <2024-03-01 Fri>\n"));
    // The file itself has no heading.
    start(CommandId.CAPTURE);
    choosePlace("a.org", "a.org");
    title("hidden");
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();

    try (StateFile kept = new StateFile(files.data())) {
      kept.save(HeadlessFx.call(window::state));
    }
    String written = text(files.data().resolve("state.toml"));
    assertFalse(written.contains("hidden"));
    assertEquals(
        List.of(
            TestWorkspace.quoted(file), TestWorkspace.quoted(file + "\nPlan").replace("\n", "\\n")),
        written
            .lines()
            .filter(line -> line.contains("a.org"))
            .map(line -> line.strip().replaceAll(",$", ""))
            .toList());
  }

  @Test
  void aDateMayBePickedInsteadOfTyped() {
    Path file = files.write("garden.org", GARDEN);
    open(OTHER_TEMPLATES);
    HeadlessFx.run(() ->
        workbench.setDatePicker((which, now, _, picked) -> {
          assertEquals(PlanningKeyword.SCHEDULED, which);
          assertEquals(new OrgDate(2024, 2, 29), now.orElseThrow().when().date());
          picked.accept(
              Optional.of(
                  PlannedDate.of(
                      new When(
                          new OrgDate(2024, 3, 9),
                          Optional.of(new ClockTime(8, 5)),
                          Optional.empty()))));
        }));
    CaptureSheet sheet = start(CommandId.CAPTURE);
    HeadlessFx.type(KeyCode.G, KeyCode.S);
    title("Beans");
    HeadlessFx.run(() ->
        all(sheet)
            .filter(node -> "Pick a date: Scheduled".equals(node.getAccessibleText()))
            .map(Button.class::cast)
            .findFirst()
            .orElseThrow()
            .fire());
    assertEquals(
        "2024-03-09 08:05", HeadlessFx.call(() -> sheet.date(PlanningKeyword.SCHEDULED).getText()));
    awaitLines("<2024-03-09 Sat 08:05>");
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    awaitClosed();
    assertTrue(text(file).contains("SCHEDULED: <2024-03-09 Sat 08:05>\n"));
  }

  @Test
  void everyControlIsReachedByTheTabKeyAndHasAName() {
    files.write("garden.org", GARDEN);
    open(
        OTHER_TEMPLATES.replace(
            "target = { ask = true }", "target = { ask = true }\ndeadline = \"ask\""));
    CaptureSheet sheet = start(CommandId.CAPTURE);
    List<Node> visited = new ArrayList<>();
    HeadlessFx.type(KeyCode.G);
    Node now = HeadlessFx.call(scene::getFocusOwner);
    while (!visited.contains(now)) {
      visited.add(now);
      Node node = now;
      assertTrue(HeadlessFx.call(() -> all(sheet).anyMatch(node::equals)), "outside " + node);
      assertTrue(
          HeadlessFx.call(() ->
              node.getAccessibleText() != null
                  || node instanceof Button button && !button.getText().isEmpty()),
          "no name: " + node);
      tab(node == sheet.body());
      now = HeadlessFx.call(scene::getFocusOwner);
    }
    assertTrue(
        visited.containsAll(
            List.of(
                sheet.templates(),
                sheet.title(),
                sheet.chooser().button(),
                sheet.order(),
                sheet.date(PlanningKeyword.DEADLINE),
                sheet.body())));
  }

  // --- To look at ------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    String suffix = "-" + language.name().toLowerCase(Locale.ROOT);
    files.write("garden.org", GARDEN);
    files.write("notes/ideas.org", "* Ideas\n");
    open(OTHER_TEMPLATES);
    CaptureSheet sheet = start(CommandId.CAPTURE);
    HeadlessFx.waitUntil("places", () -> sheet.chooser().button().getText().contains("garden"));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("capture-empty" + suffix, scene);

    HeadlessFx.type(KeyCode.G, KeyCode.S);
    title("BUY [#A] Runner beans :spring:");
    awaitLines("Runner beans");
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("capture-template" + suffix, scene);

    files.edit(files.root().resolve("garden.org"), "* Orders\n", "* Shopping\n");
    files.refresh(session, files.root().resolve("garden.org"));
    HeadlessFx.type(KeyCode.ENTER);
    awaitProblem();
    Snapshots.save("capture-refused" + suffix, scene);

    HeadlessFx.run(() -> sheet.templates().getSelectionModel().select(0));
    HeadlessFx.run(sheet.chooser().button()::fire);
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("capture-places" + suffix, scene);
  }

  @Test
  void theSheetFitsInTheSmallestWindow() {
    files.write("garden.org", GARDEN);
    open(OTHER_TEMPLATES, WindowState.MIN_WIDTH, WindowState.MIN_HEIGHT);
    CaptureSheet sheet = start(CommandId.CAPTURE);
    HeadlessFx.type(KeyCode.G, KeyCode.S);
    title("Beans");
    awaitLines("Beans");
    HeadlessFx.run(sheet.body()::requestFocus);
    HeadlessFx.waitUntil(
        "the text in sight",
        () -> {
          ScrollPane scroll = (ScrollPane) sheet.lookup(".scroll-pane");
          var seen = scroll.localToScene(scroll.getLayoutBounds());
          var body = sheet.body().localToScene(sheet.body().getLayoutBounds());
          return body.getMinY() >= seen.getMinY() - 1 && body.getMaxY() <= seen.getMaxY() + 1;
        });
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("capture-small", scene);
    Button add = button("Add Entry");
    HeadlessFx.run(() -> {
      var area = add.localToScene(add.getLayoutBounds());
      assertTrue(area.getMaxY() <= scene.getHeight() && area.getMinY() >= 0);
    });
  }

  // --- What the preferences say of a new entry ------------------------------------

  private void change(String settings) {
    String key = settings.replaceFirst(" = .*(?s:.*)", "");
    String others =
        files
            .read(files.preferencesFile())
            .lines()
            .filter(line -> !line.startsWith(key + " = "))
            .collect(Collectors.joining("\n"));
    files.preferences(settings + "\n" + others + "\n");
    session.refresh();
    var wanted = new PreferencesReader().read(files.read(files.preferencesFile()));
    TestWorkspace.await(
        session, one -> one.preferences().capture().equals(wanted.preferences().capture()));
  }

  private void add(String title) {
    title(title);
    HeadlessFx.type(KeyCode.ENTER);
    awaitClosed();
  }

  private String place() {
    return fx(() -> sheet().chooser().button().getText());
  }

  private void awaitSuggested(String name) {
    HeadlessFx.waitUntil("suggested " + name, () -> place().equals(TestWorkspace.shown(name)));
  }

  @Test
  void aNewFormStartsWithTheTemplateOfThePreferences() {
    Path file = files.write("garden.org", GARDEN);
    open("capture.default_template = \"Seeds to order\"\n" + OTHER_TEMPLATES);
    start(CommandId.CAPTURE);
    assertEquals("How many:", HeadlessFx.call(() -> sheet().body().getText()));
    title("Beans");
    awaitLines("BUY Beans");
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitClosed();
    assertEquals(GARDEN, text(file));
  }

  /** The blank form, and a warning of the preferences. */
  @Test
  void aTemplateThatIsNotThereIsNoneAndIsSaid() {
    files.write("garden.org", GARDEN);
    open("capture.default_template = \"Gone\"\n" + OTHER_TEMPLATES);
    var read = new PreferencesReader().read(files.read(files.preferencesFile()));
    assertEquals(
        1,
        read.problems().stream()
            .filter(problem -> problem.path().toString().equals("capture.default_template"))
            .count());
    assertEquals(List.of(), read.errors());
    start(CommandId.CAPTURE);
    assertEquals("", HeadlessFx.call(() -> sheet().body().getText()));
  }

  @Test
  void anEntryWithoutATemplateHasTheStateAndTheTagsOfThePreferences() {
    Path file = files.write("a.org", "* A\n");
    open("");
    select("A");
    change("capture.default_keyword = \"TODO\"\ncapture.default_tags = [\"new\", \"home\"]");
    start(CommandId.CAPTURE);
    add("One");
    String[] first = text(file).split("\n");
    assertEquals("* TODO One :new:home:", first[0].replaceAll(" +", " "));
    start(CommandId.CAPTURE);
    add("DONE Two :own:");
    assertTrue(
        text(file)
            .lines()
            .map(line -> line.replaceAll(" +", " "))
            .toList()
            .getFirst()
            .startsWith("* DONE Two :"),
        text(file));
    assertTrue(text(file).lines().findFirst().orElseThrow().contains(":own:"));
  }

  /** The same is done as for the state of a template. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void aStateThatTheFileDoesNotKnow(boolean ofTemplate) {
    Path file = files.write("a.org", "#+TODO: ONE | TWO\n* A\n");
    open(
        ofTemplate
            ? "capture.default_template = \"T\"\n[[capture.template]]\nname = \"T\"\n"
                + "target = { file = \"a.org\" }\nkeyword = \"TODO\"\n"
            : "capture.default_keyword = \"TODO\"");
    select("A");
    start(CommandId.CAPTURE);
    title("New");
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals("The file does not have this state.", awaitProblem());
    assertEquals("#+TODO: ONE | TWO\n* A\n", text(file));
  }

  @ParameterizedTest
  @CsvSource({"recent, garden.org › Beds", "current-file, b.org", "first-file, a.org"})
  void thePlaceProposedIsThatOfThePreferences(String word, String place) {
    files.write("a.org", "* A\n");
    files.write("b.org", "* B\n");
    files.write("garden.org", GARDEN);
    open("");
    start(CommandId.CAPTURE);
    choosePlace("beds", "garden.org › Beds");
    add("One");
    select("B");
    change("capture.suggest = \"" + word + "\"");
    start(CommandId.CAPTURE);
    awaitSuggested(place);
  }

  @Test
  void theLastPlacesAreAsManyAsThePreferencesSayAndNoneIsForgotten() {
    files.write("a.org", "* A\n* B\n* C\n");
    open("");
    for (String heading : List.of("A", "B", "C")) {
      start(CommandId.CAPTURE);
      choosePlace(heading, "a.org › " + heading);
      add("new");
    }
    assertEquals(3, recent());
    change("capture.recent_count = 2");
    assertEquals(2, recent());
    change("capture.recent_count = 0");
    assertEquals(0, recent());
    assertEquals(3, HeadlessFx.call(() -> window.state().captured().size()));
  }

  /** How many places the form calls recent. */
  private long recent() {
    start(CommandId.CAPTURE);
    HeadlessFx.run(sheet().chooser().button()::fire);
    HeadlessFx.awaitLayout(scene);
    long count =
        HeadlessFx.call(() ->
            sheet().chooser().shown().stream()
                .filter(row -> row.note().startsWith("Recent"))
                .count());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitClosed();
    return count;
  }

  @ParameterizedTest
  @ValueSource(strings = {"notice", "show", "nothing"})
  void whatFollowsANewEntryIsThatOfThePreferences(String word) {
    Path file = files.write("a.org", "* A\n");
    open("");
    change("capture.after = \"" + word + "\"");
    start(CommandId.CAPTURE);
    add("New");
    HeadlessFx.waitUntil("written", () -> text(file).contains("* New"));
    if (word.equals("show")) {
      HeadlessFx.waitUntil(
          "file",
          () ->
              window.shownProperty().get().orElseThrow() instanceof WindowState.ShownFile(Path path)
                  && path.equals(file));
    } else {
      HeadlessFx.awaitLayout(scene);
      assertTrue(
          HeadlessFx.call(
              () -> window.shownProperty().get().orElseThrow() instanceof WindowState.ShownView));
    }
    assertEquals(
        word.equals("notice") ? List.of("New entry in a.org") : List.of(),
        HeadlessFx.call(() -> window.banners().banners().stream().map(Banner::title).toList()));
  }

  @Test
  void whatWasTypedIsGivenUpIfThePreferencesSaySo() {
    files.write("a.org", "* A\n");
    open("");
    change("capture.keep_draft = false");
    start(CommandId.CAPTURE);
    title("Half a thou");
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitClosed();
    start(CommandId.CAPTURE);
    assertEquals("", HeadlessFx.call(() -> sheet().title().getText()));
  }

  @Test
  void theLinesAddedAreNotShownIfThePreferencesSaySo() {
    Path file = files.write("a.org", "* A\n");
    open("");
    start(CommandId.CAPTURE);
    assertTrue(HeadlessFx.call(() -> EntryWindow.isInSight(sheet().lines())));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitClosed();
    change("capture.show_preview = false");
    start(CommandId.CAPTURE);
    assertFalse(HeadlessFx.call(() -> EntryWindow.isInSight(sheet().lines())));
    Snapshots.save("capture-without-lines", scene);
    add("New");
    assertEquals("* New\n* A\n", text(file));
  }

  @ParameterizedTest
  @CsvSource({"first-child, '* New\n* A\n'", "last-child, '* A\n* New\n'"})
  void thePositionProposedIsThatOfThePreferences(String word, String expected) {
    Path file = files.write("a.org", "* A\n");
    open("capture.position = \"ask\"\ncapture.asked_position = \"" + word + "\"");
    start(CommandId.CAPTURE);
    add("New");
    assertEquals(expected.replace("\\n", "\n"), text(file));
  }

  /** Among the open entries, as when the user chooses it: oracle {@code capture-*-by-date}. */
  @Test
  void thePositionByDateIsProposed() {
    files.write("a.org", "* A\n");
    open("capture.position = \"ask\"\ncapture.asked_position = \"by-date-desc\"");
    start(CommandId.CAPTURE);
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        messages.text("capture.position.by-date"),
        HeadlessFx.call(() -> sheet().order().getText()));
  }
}
