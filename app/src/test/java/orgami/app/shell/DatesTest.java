package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
import javafx.scene.text.Text;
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
import orgami.app.controls.ChangeSheet;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.DateTimePopover;
import orgami.app.controls.NoteSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CaptureSheet;
import orgami.engine.operations.DateMove;
import orgami.engine.operations.MoveTimestamp;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.RemoveDate;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.SetWarning;
import orgami.engine.operations.When;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.Delay;
import orgami.orgcore.timestamp.Interval;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.timestamp.Repeater;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.store.WritePolicy;

/** Dates changed in the popover, down to the bytes of the files (plan/FIDELITY.md F05 to F07). */
@ExtendWith(HeadlessFx.class)
class DatesTest {
  private static final Path CASES = Path.of("..", "oracle", "cases");
  private static final String ALL =
      "\n[[view]]\nname = \"All\"\n[[view.block]]\nquery = \"done or not done\"\n";
  private static final Pattern SETTINGS = Pattern.compile(":settings \"((?:[^\"\\\\]|\\\\.)*)\"");
  private static final String TYPED = "Date and time, typed";

  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path file;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
    files.today = LocalDate.of(2024, 2, 29);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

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

  private void open(String text, String settings) {
    file = files.write("a.org", text);
    show(settings);
  }

  private void show(String settings) {
    files.preferences(
        settings + "\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]" + ALL);
    session = files.session(Optional.empty());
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
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, 800);
    scene = fx(() -> window.stage().getScene());
    session.start();
    var opened = TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    assertInstanceOf(Ready.class, opened.phase());
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
    chooseInSidebar("All");
  }

  private void chooseInSidebar(String label) {
    SidebarLines.click(scene, label);
    HeadlessFx.waitUntil(
        "list",
        () ->
            list().listProperty().get().size() > 0
                && list().statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private AgendaListView list() {
    return workbench.list().list();
  }

  private void select(String title) {
    HeadlessFx.run(() -> {
      list().requestFocus();
      assertTrue(list().select(row -> row.plainTitle().equals(title)));
    });
    HeadlessFx.waitUntil(
        "inspector",
        () ->
            workbench
                .inspector()
                .model()
                .filter(model -> model.entry().info().title().equals(title))
                .isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(DatesTest::all))
        : Stream.of(node);
  }

  private <T extends Node> T find(Class<T> type, String accessibleText) {
    return fx(() ->
        all(scene.getRoot())
            .filter(type::isInstance)
            .map(type::cast)
            .filter(node -> accessibleText.equals(node.getAccessibleText()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no " + accessibleText)));
  }

  private Optional<DateTimePopover> popover() {
    return fx(() ->
        all(scene.getRoot())
            .filter(DateTimePopover.class::isInstance)
            .map(DateTimePopover.class::cast)
            .findFirst());
  }

  private void awaitPopover() {
    HeadlessFx.waitUntil("popover", () -> popover().isPresent());
    HeadlessFx.awaitLayout(scene);
  }

  private Button button(String key) {
    return fx(() ->
        all(popover().orElseThrow())
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(node -> messages.text(key).equals(node.getText()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no button " + key)));
  }

  private void choose(String name, String choice) {
    ChoiceButton button = find(ChoiceButton.class, name);
    HeadlessFx.run(() ->
        button.getItems().stream()
            .filter(item -> item.getText().equals(choice))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no choice " + choice))
            .fire());
  }

  private void fill(String name, String text) {
    TextField field = find(TextField.class, name);
    HeadlessFx.run(() -> field.setText(text));
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
  }

  private void awaitFile(String text) {
    HeadlessFx.waitUntil("file", () -> files.read(file).equals(text));
  }

  private static String text(String oracleCase, String name) {
    try {
      return Files.readString(CASES.resolve(oracleCase).resolve(name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private String shownText(String styleClass) {
    return fx(() ->
        all(popover().orElseThrow())
            .filter(node -> node.getStyleClass().contains(styleClass) && node.isVisible())
            .map(node -> ((Label) node).getText())
            .collect(Collectors.joining("|")));
  }

  private Node dateLabel() {
    return fx(() ->
        list().lookupAll(".date-label").stream().filter(Node::isVisible).findFirst().orElseThrow());
  }

  /**
   * Makes the gestures, one after the other: {@code type}, {@code start}, {@code end}, {@code
   * repeat} and {@code unit}, {@code warning} or {@code delay}, {@code keys}, {@code remove}.
   */
  private void gestures(String gestures) {
    for (String gesture : gestures.split(";")) {
      String[] parts = gesture.strip().split("=", 2);
      String value = parts.length > 1 ? parts[1] : "";
      switch (parts[0]) {
        case "type" -> fill(TYPED, value);
        case "time" -> choose("Time", value);
        case "start" -> fill("Start time", value);
        case "end" -> fill("End time", value);
        case "repeat" ->
            cookie(
                "Repeat", "Number of units between repetitions", "Unit of the repetition", value);
        case "warning" -> cookie("Warning", "Length of the warning", "Unit of the warning", value);
        case "delay" -> cookie("Delay", "Length of the delay", "Unit of the delay", value);
        case "keys" -> {
          Node days = fx(() -> popover().orElseThrow().lookup(".month-days"));
          HeadlessFx.run(days::requestFocus);
          for (String key : value.split(" ")) {
            HeadlessFx.type(KeyCode.valueOf(key));
          }
        }
        default -> throw new IllegalArgumentException(gesture);
      }
    }
  }

  /** {@code From this date,2,weeks} or {@code Never}. */
  private void cookie(String name, String amount, String unit, String value) {
    String[] parts = value.split("/");
    choose(name, parts[0]);
    if (parts.length > 1) {
      fill(amount, parts[1]);
      choose(unit, parts[2]);
    }
  }

  // --- The bytes that Emacs writes -------------------------------------------

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "schedule-add | type=2024-03-05",
        "schedule-add-time | type=2024-03-05 9:30",
        "schedule-add-range | type=2024-03-05 9:30-11:00",
        "schedule-add-timestamp | type=2024-03-05 9:30; repeat=From this date/1/weeks",
        "schedule-change-repeater | type=5; repeat=From the day it is done/3/days; delay=None",
        "schedule-change-catch-up | type=5;"
            + " repeat=From this date, in the future/2/weeks; delay=After the date/1/weeks",
        "schedule-give-cumulate-hour | type=5 9:30; repeat=From this date/2/hours;"
            + " delay=After the date/3/hours",
        "schedule-give-delay-month | type=5; delay=After the date/3/months",
        "deadline-give-catch-up-month | type=5; repeat=From this date, in the future/2/months;"
            + " warning=Before the date/3/months",
        "deadline-give-restart-year | type=5; repeat=From the day it is done/2/years;"
            + " warning=Before the date/3/years",
        "deadline-give-warning-week | type=5; warning=Before the date/3/weeks",
        "schedule-change-both-cookies | type=5; repeat=From this date/1/weeks;"
            + " delay=After the date/2/days",
        "schedule-change-delay | type=5; delay=After the date/2/days; repeat=Never",
        "schedule-change-keeps-repeater | type=2024-03-05",
        "schedule-change-keeps-delay | type=2024-03-05; start=",
        "schedule-change-date-only | type=2024-03-05; start=; end=",
        "schedule-change-habit-repeater | type=2024-03-05",
        "schedule-typed-keeps-time | type=2024-03-02",
        "schedule-typed-duration | type=2024-03-05 23:00+2",
        "schedule-typed-future-day | type=2-10",
        "schedule-typed-past-day | type=2-10",
        "schedule-log-note | type=2024-03-05",
        "schedule-delay-prompt-replaces | delay=After the date/5/days",
        "deadline-add | type=2024-03-05",
        "deadline-change-keeps-warning | type=2024-03-05 9:00",
        "deadline-log-note | type=2024-03-05",
        "deadline-warning-prompt | warning=Before the date/4/days",
      })
  void theFileIsWhatEmacsWritesAndUndoGivesItsBytesBack(String name, String gestures) {
    openCase(name);
    run(name.startsWith("deadline") ? CommandId.DEADLINE : CommandId.SCHEDULE);
    awaitPopover();
    gestures(gestures);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(button("popover.date.set")::fire);
    finishCase(name);
  }

  @ParameterizedTest
  @CsvSource({
    "schedule-remove, true",
    "schedule-remove, false",
    "deadline-remove, false",
    "deadline-remove-log-note, false",
  })
  void aDateIsRemovedAsEmacsDoes(String name, boolean byCommand) {
    openCase(name);
    boolean deadline = name.startsWith("deadline");
    if (byCommand) {
      run(deadline ? CommandId.REMOVE_DEADLINE : CommandId.REMOVE_SCHEDULED);
    } else {
      run(deadline ? CommandId.DEADLINE : CommandId.SCHEDULE);
      awaitPopover();
      HeadlessFx.run(button("popover.date.remove")::fire);
    }
    finishCase(name);
  }

  /** A click on a date of the text, in the list of today. */
  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "move-new-date-at-timestamp | type=2024-03-05; start=; end=",
        "move-new-range-at-timestamp | type=2024-03-05 9:00-9:45",
        "move-new-time-at-timestamp | type=2024-03-05 9:00",
        "move-end-hour | end=13:30",
        "move-day-range-both | keys=RIGHT RIGHT",
      })
  void aTimestampOfTheTextIsChangedWhereItIs(String name, String gestures) {
    openCase(name);
    chooseInSidebar("Today");
    HeadlessFx.click(dateLabel());
    awaitPopover();
    assertEquals("Date in the text", shownText("date-popover-title"));
    if (name.equals("move-day-range-both")) {
      Snapshots.save("dates-range", scene);
    }
    gestures(gestures);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(button("popover.date.set")::fire);
    finishCase(name);
  }

  private void openCase(String name) {
    String definition = text(name, "case.el");
    Matcher settings = SETTINGS.matcher(definition);
    String text = settings.find() ? settings.group(1).replace("\\\"", "\"") : "";
    open(text(name, "input.org"), text);
    select("Walk");
  }

  /** Answers the question for a note, if the case has one, and undoes. */
  private void finishCase(String name) {
    String definition = text(name, "case.el");
    int note = definition.indexOf(":note \"");
    if (note >= 0) {
      int start = note + ":note \"".length();
      String typed = definition.substring(start, definition.indexOf('"', start));
      HeadlessFx.waitUntil(
          "sheet", () -> all(scene.getRoot()).anyMatch(NoteSheet.class::isInstance));
      HeadlessFx.awaitLayout(scene);
      HeadlessFx.run(() ->
          all(scene.getRoot())
              .filter(NoteSheet.class::isInstance)
              .map(NoteSheet.class::cast)
              .findFirst()
              .orElseThrow()
              .text()
              .setText(typed));
      HeadlessFx.typeShortcut(KeyCode.ENTER);
    }
    awaitFile(text(name, "expected.org"));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    run(CommandId.UNDO);
    awaitFile(text(name, "input.org"));
  }

  // --- Several entries ---------------------------------------------------------

  /** The time, like the repeater, is that of each entry, unless the user says otherwise. */
  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "type=2024-03-05 | <2024-03-05 Tue +1w> | <2024-03-05 Tue> | <2024-03-05 Tue 10:00>"
            + " | <2024-03-05 Tue 14:00-15:30 -2d>",
        "type=2024-03-05 9:30 | <2024-03-05 Tue 09:30 +1w> | <2024-03-05 Tue 09:30>"
            + " | <2024-03-05 Tue 09:30> | <2024-03-05 Tue 09:30 -2d>",
        "time=At; start=9:30; end=11:00; type=2024-03-05"
            + " | <2024-03-05 Tue 09:30-11:00 +1w> | <2024-03-05 Tue 09:30-11:00>"
            + " | <2024-03-05 Tue 09:30-11:00> | <2024-03-05 Tue 09:30-11:00 -2d>",
        "time=No time; type=2024-03-05 | <2024-03-05 Tue +1w> | <2024-03-05 Tue>"
            + " | <2024-03-05 Tue> | <2024-03-05 Tue -2d>",
      })
  void severalEntriesGetTheSameDate(String gestures, String a, String b, String c, String d) {
    open(
        "* TODO A\nSCHEDULED: <2024-03-01 Fri +1w>\n* TODO B\n* TODO C\n"
            + "SCHEDULED: <2024-03-02 Sat 10:00>\n* TODO D\n"
            + "SCHEDULED: <2024-03-02 Sat 14:00-15:30 -2d>\n",
        "");
    selectAll();
    run(CommandId.SCHEDULE);
    awaitPopover();
    assertEquals("4 selected entries", shownText("date-popover-about"));
    assertEquals("As each has it", fx(() -> find(ChoiceButton.class, "Time").getText()));
    if (gestures.equals("type=2024-03-05")) {
      Snapshots.save("dates-several", scene);
    }
    gestures(gestures);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(button("popover.date.set")::fire);
    awaitFile(
        "* TODO A\nSCHEDULED: %s\n* TODO B\nSCHEDULED: %s\n* TODO C\nSCHEDULED: %s\n"
                .formatted(a, b, c)
            + "* TODO D\nSCHEDULED: %s\n".formatted(d));
  }

  /** An empty field is not the choice of no time. */
  @Test
  void theTimeOfSeveralEntriesIsNotRemovedByAnEmptyField() {
    open("* TODO A\nSCHEDULED: <2024-03-01 Fri 10:00>\n* TODO B\n", "");
    selectAll();
    run(CommandId.SCHEDULE);
    awaitPopover();
    gestures("time=At");
    assertEquals(messages.text("popover.date.problem.no-start"), shownText("date-reading"));
    assertTrue(button("popover.date.set").isDisabled());
    // What is typed and taken back leaves the choice that was there.
    gestures("time=As each has it; type=9:00; type=");
    assertEquals("As each has it", fx(() -> find(ChoiceButton.class, "Time").getText()));
  }

  @Test
  void aDateIsRemovedFromTheEntriesThatHaveIt() {
    open("* TODO A\nSCHEDULED: <2024-03-01 Fri>\n* TODO B\n", "");
    selectAll();
    run(CommandId.REMOVE_SCHEDULED);
    awaitFile("* TODO A\n* TODO B\n");
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    HeadlessFx.waitUntil(
        "nothing left", () -> window.commands().get(CommandId.REMOVE_SCHEDULED).disabled().get());
  }

  private void selectAll() {
    HeadlessFx.run(list()::requestFocus);
    HeadlessFx.type(KeyCode.DOWN);
    HeadlessFx.typeShortcut(KeyCode.A);
    HeadlessFx.awaitLayout(scene);
  }

  // --- Keyboard, focus and what is not possible ----------------------------------

  private static final String SIMPLE = "* TODO A\nSCHEDULED: <2024-03-01 Fri>\n";

  @Test
  void whatIsNotUnderstoodIsExplainedAndNotSet() {
    open(SIMPLE, "");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    gestures("type=2024-02-30");
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(popover().isPresent());
    assertEquals(
        messages.text("popover.date.problem.no-such-day", "2024-02-30"), shownText("date-reading"));
    gestures("type=; end=9:00");
    assertEquals(messages.text("popover.date.problem.end-alone"), shownText("date-reading"));
    gestures("end=; repeat=From this date/0/days");
    assertEquals(messages.text("popover.date.problem.number"), shownText("date-reading"));
    HeadlessFx.run(button("popover.date.set")::fire);
    assertTrue(popover().isPresent());
    assertEquals(SIMPLE, files.read(file));
  }

  @Test
  void escapeAndAPressBesideCloseWithoutChangeAndGiveTheFocusBack() {
    open(SIMPLE, "");
    select("A");
    Node owner = fx(() -> scene.getFocusOwner());
    run(CommandId.SCHEDULE);
    awaitPopover();
    assertSame(find(TextField.class, TYPED), fx(() -> scene.getFocusOwner()));
    assertTrue(fx(() -> window.commands().get(CommandId.MARK_DONE).disabled().get()));
    gestures("type=+3d");
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(popover().isEmpty());
    assertSame(owner, fx(() -> scene.getFocusOwner()));

    // In the inspector, with the keyboard.
    Button field =
        fx(() -> (Button) workbench.inspector().dateField(PlanningKeyword.SCHEDULED).orElseThrow());
    HeadlessFx.run(field::requestFocus);
    HeadlessFx.type(KeyCode.SPACE);
    awaitPopover();
    HeadlessFx.click(scene, () -> scene.lookup(".sidebar-row"));
    assertTrue(popover().isEmpty());
    assertSame(field, fx(() -> scene.getFocusOwner()));
    assertEquals(SIMPLE, files.read(file));
  }

  @Test
  void theMonthIsUsedWithTheKeyboardAlone() {
    open(SIMPLE, "");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    // Backwards from the field over the month to the last button, and on again.
    typeBackTab();
    assertTrue(fx(() -> scene.getFocusOwner().getStyleClass().contains("month-days")));
    typeBackTab();
    typeBackTab();
    typeBackTab();
    assertSame(button("popover.date.cancel"), fx(() -> scene.getFocusOwner()));
    assertTrue(fx(() -> scene.getFocusOwner().isFocusVisible()));
    HeadlessFx.type(KeyCode.TAB, KeyCode.TAB, KeyCode.TAB, KeyCode.TAB);
    assertSame(find(TextField.class, TYPED), fx(() -> scene.getFocusOwner()));
    gestures("keys=DOWN RIGHT ENTER");
    awaitFile("* TODO A\nSCHEDULED: <2024-03-09 Sat>\n");
  }

  private static void typeBackTab() {
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.SHIFT);
      robot.keyType(KeyCode.TAB);
      robot.keyRelease(KeyCode.SHIFT);
    });
  }

  /** On the way to a time there is a day, which must not stay. */
  @Test
  void aTimeTypedLetterByLetterLeavesTheDay() {
    open(SIMPLE, "");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    for (String text : List.of("1", "14", "14:", "14:0", "14:00")) {
      fill(TYPED, text);
    }
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("* TODO A\nSCHEDULED: <2024-03-01 Fri 14:00>\n");
  }

  @Test
  void whatOrgHasNoCommandForIsNotOffered() {
    String text = "* TODO A\nSCHEDULED: <2024-03-01 Fri .+2d/4d>\n";
    open(text, "");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    assertEquals(
        List.of("From this date", "From this date, in the future", "From the day it is done"),
        fx(() ->
            find(ChoiceButton.class, "Repeat").getItems().stream()
                .map(item -> item.getText())
                .toList()));
    assertTrue(shownText("date-remark").contains("4 days"));
    gestures("type=5; delay=After the date/2/days");
    HeadlessFx.run(button("popover.date.set")::fire);
    assertTrue(popover().isPresent());
    assertTrue(
        shownText("date-remark").contains(messages.text("popover.date.remark.delay-not-written")));
    assertEquals(text, files.read(file));
  }

  /** What Org drops from the old date is told before, and the file is what Emacs writes. */
  @ParameterizedTest(name = "{0}")
  @ValueSource(
      strings = {
        "schedule-change-first-delay",
        "schedule-change-cookies-apart",
        "schedule-change-habit-delay"
      })
  void aDelayThatOrgDropsIsToldBefore(String name) {
    openCase(name);
    run(CommandId.SCHEDULE);
    awaitPopover();
    assertFalse(shownText("date-remark").contains(COOKIE_LOST));
    gestures("type=2024-03-05");
    HeadlessFx.awaitLayout(scene);
    assertTrue(shownText("date-remark").contains(COOKIE_LOST));
    HeadlessFx.run(button("popover.date.set")::fire);
    finishCase(name);
  }

  private static final String COOKIE_LOST =
      Messages.load(Language.ENGLISH).text("popover.date.remark.cookie-lost");

  @Test
  void aRangeThatBecomesOneDayIsToldBefore() {
    open("* TODO A\nSCHEDULED: <2024-03-01 Fri>--<2024-03-03 Sun>\n", "");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    gestures("type=5");
    assertEquals(messages.text("popover.date.remark.range-lost"), shownText("date-remark"));
  }

  @Test
  void aReadOnlyFileSaysWhyAndOpensNothing() throws IOException {
    file = files.write("a.org", SIMPLE);
    assertTrue(file.toFile().setWritable(false));
    try {
      show("");
      select("A");
      run(CommandId.SCHEDULE);
      HeadlessFx.waitUntil("banner", () -> !window.banners().banners().isEmpty());
      Banner banner = fx(() -> window.banners().banners().getFirst());
      assertEquals(
          messages.text("write.reason.read-only") + " " + messages.text("read-only.protected"),
          banner.text());
      assertTrue(popover().isEmpty());
      HeadlessFx.click(dateLabel());
      assertTrue(popover().isEmpty());
    } finally {
      assertTrue(file.toFile().setWritable(true));
    }
  }

  // --- From a sheet ---------------------------------------------------------------

  /** As the capture sheet will: the sheet keeps the keyboard, but lets the popover have it. */
  @Test
  void aSheetOpensThePopoverAndGetsTheFocusBack() {
    open(SIMPLE, "");
    select("A");
    run(CommandId.ADD_NOTE);
    HeadlessFx.waitUntil("sheet", () -> window.sheets().openProperty().get());
    HeadlessFx.awaitLayout(scene);
    NoteSheet sheet =
        fx(() ->
            all(scene.getRoot())
                .filter(NoteSheet.class::isInstance)
                .map(NoteSheet.class::cast)
                .findFirst()
                .orElseThrow());
    HeadlessFx.run(() -> {
      sheet.text().setText("Rain.");
      sheet.text().requestFocus();
    });
    List<DateTimePopover.Answer> answers = new ArrayList<>();

    openFrom(sheet, answers);
    Snapshots.save("dates-sheet", scene);
    TextField typed = find(TextField.class, TYPED);
    assertSame(typed, fx(() -> scene.getFocusOwner()));
    HeadlessFx.type(KeyCode.DIGIT5);
    assertEquals("5", fx(typed::getText));
    HeadlessFx.type(KeyCode.TAB);
    assertTrue(popover().isPresent());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertInSheet(sheet);
    assertEquals(List.of(), answers);

    openFrom(sheet, answers);
    HeadlessFx.click(fx(() -> popover().orElseThrow()));
    assertInSheet(sheet);
    assertEquals(List.of(), answers);

    openFrom(sheet, answers);
    gestures("type=2024-03-05 9:30");
    HeadlessFx.type(KeyCode.ENTER);
    assertInSheet(sheet);
    assertEquals(
        List.of(
            PlannedDate.of(
                new When(
                    OrgDate.of(LocalDate.of(2024, 3, 5)),
                    Optional.of(new ClockTime(9, 30)),
                    Optional.empty()))),
        answers.stream()
            .map(answer -> ((DateTimePopover.Chosen) answer).draft().planned())
            .toList());
    assertEquals(SIMPLE, files.read(file));
  }

  private void openFrom(NoteSheet sheet, List<DateTimePopover.Answer> answers) {
    LocalDate today = files.today;
    HeadlessFx.run(() ->
        new DateTimePopover(
                messages,
                window.overlay(),
                today,
                DayOfWeek.MONDAY,
                List.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                DateTimePopover.Request.forNewEntry(
                    DateTimePopover.Kind.DEADLINE, "New entry", Optional.empty(), today),
                answers::add)
            .open(sheet.text()));
    awaitPopover();
  }

  /** The sheet is there as before: only the popover has gone. */
  private void assertInSheet(NoteSheet sheet) {
    assertTrue(popover().isEmpty());
    assertTrue(fx(() -> window.sheets().openProperty().get()));
    assertSame(sheet.text(), fx(() -> scene.getFocusOwner()));
    assertEquals("Rain.", fx(() -> sheet.text().getText()));
  }

  // --- The days of one click --------------------------------------------------

  private static final String SHORTCUTS =
      "dates.shortcuts = [\"next-month\", \"today\", \"tomorrow\", \"weekend\", \"next-week\"]\n";

  private List<String> shortcuts() {
    return fx(() ->
        popover().orElseThrow().lookupAll(".date-shortcuts .button").stream()
            .map(node -> ((Button) node).getText())
            .toList());
  }

  /** The same change as with the day of the month: the popover stays, and the times too. */
  @ParameterizedTest
  @CsvSource({
    "today, monday, 2024-02-29 Thu",
    "tomorrow, monday, 2024-03-01 Fri",
    "weekend, monday, 2024-03-02 Sat",
    "next-week, monday, 2024-03-04 Mon",
    "next-week, sunday, 2024-03-03 Sun",
    "next-month, monday, 2024-03-01 Fri",
  })
  void aShortcutTakesItsDay(String word, String weekStart, String day) {
    open(
        "* TODO A\nSCHEDULED: <2024-05-01 Wed 09:30>\n",
        SHORTCUTS + "agenda.week_start = \"" + weekStart + "\"\n");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    assertEquals(
        List.of("Start of next month", "Today", "Tomorrow", "Weekend", "Next week"), shortcuts());
    fill(TYPED, "nonsense");
    Button button = button("popover.date.shortcut." + word);
    HeadlessFx.run(button::requestFocus);
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(popover().isPresent());
    assertEquals("", fx(find(TextField.class, TYPED)::getText));
    HeadlessFx.run(button("popover.date.set")::fire);
    awaitFile("* TODO A\nSCHEDULED: <" + day + " 09:30>\n");
  }

  /** Today is a Thursday. */
  @Test
  void theWeekendIsThatOfTheCalendar() {
    open(
        "* TODO A\nSCHEDULED: <2024-05-01 Wed 09:30>\n",
        SHORTCUTS + "calendar.weekend_days = [\"friday\", \"saturday\"]\n");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    HeadlessFx.run(button("popover.date.shortcut.weekend")::fire);
    HeadlessFx.run(button("popover.date.set")::fire);
    awaitFile("* TODO A\nSCHEDULED: <2024-03-01 Fri 09:30>\n");
  }

  @Test
  void withoutAWeekendThereIsNoButtonForIt() {
    open(SIMPLE, SHORTCUTS + "calendar.weekend_days = []\n");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    assertEquals(List.of("Start of next month", "Today", "Tomorrow", "Next week"), shortcuts());
  }

  /** The next popover follows the file of the preferences. */
  @Test
  void theShortcutsAreThoseOfThePreferences() {
    open(SIMPLE, "");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    assertEquals(List.of(), shortcuts());
    HeadlessFx.type(KeyCode.ESCAPE);
    files.preferences("dates.shortcuts = [\"tomorrow\"]\n" + files.read(files.preferencesFile()));
    session.refresh();
    TestWorkspace.await(session, state -> !state.preferences().dates().shortcuts().isEmpty());
    HeadlessFx.awaitLayout(scene);
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    assertEquals(List.of("Tomorrow"), shortcuts());
  }

  @Test
  void theShortcutsWrapInANarrowWindow() {
    messages = Messages.load(Language.FRENCH);
    open(SIMPLE, SHORTCUTS);
    select("A");
    HeadlessFx.run(() -> {
      window.stage().setMinWidth(0);
      window.stage().setWidth(400);
    });
    HeadlessFx.awaitLayout(scene);
    run(CommandId.SCHEDULE);
    awaitPopover();
    double width = fx(scene::getWidth);
    assertTrue(width < 600, "narrow");
    for (Node node : fx(() -> popover().orElseThrow().lookupAll(".date-shortcuts .button"))) {
      Button button = (Button) node;
      Bounds place = fx(() -> button.localToScene(button.getBoundsInLocal()));
      assertTrue(place.getMinX() >= 0 && place.getMaxX() <= width, button::getText);
      assertTrue(
          fx(() -> button.getWidth() >= button.prefWidth(-1) - 1), "cut: " + button.getText());
    }
  }

  // --- In the capture sheet ---------------------------------------------------------

  private static final String PLAN = "* Plan\n** TODO A\n";
  private static final String TEMPLATE =
      """
      [[capture.template]]
      name = "Seeds"
      key = "s"
      target = { file = "a.org", outline = ["Plan"] }
      keyword = "TODO"
      scheduled = "ask"
      """;

  private CaptureSheet startCapture(String title) {
    run(CommandId.CAPTURE);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.type(KeyCode.S);
    CaptureSheet sheet = fx(() -> workbench.captures().sheet());
    HeadlessFx.run(() -> sheet.title().setText(title));
    HeadlessFx.awaitLayout(scene);
    return sheet;
  }

  private Button pickButton() {
    return find(Button.class, "Pick a date: Scheduled");
  }

  private void openPicker() {
    Button pick = pickButton();
    HeadlessFx.run(() -> {
      pick.requestFocus();
      pick.fire();
    });
    awaitPopover();
  }

  private void capture(CaptureSheet sheet) {
    HeadlessFx.run(sheet.title()::requestFocus);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("closed", () -> !window.sheets().openProperty().get());
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitAdded(CaptureSheet sheet, String text, boolean there) {
    HeadlessFx.waitUntil(
        "lines",
        () ->
            sheet.lines().lines().stream().anyMatch(line -> line.text().contains("Beans"))
                && there
                    == sheet.lines().lines().stream().anyMatch(line -> line.text().contains(text)));
  }

  /** The repeater cannot be typed: with it, the bytes are those of the entry changed later. */
  @Test
  void aPickedDateIsWrittenAsTheTypedOne() {
    open(PLAN, TEMPLATE);
    CaptureSheet sheet = startCapture("Beans");
    HeadlessFx.run(() -> sheet.date(PlanningKeyword.SCHEDULED).setText("2024-03-05 09:30-11:00"));
    capture(sheet);
    HeadlessFx.waitUntil("written", () -> !files.read(file).equals(PLAN));
    String typed = files.read(file);
    assertTrue(typed.contains("SCHEDULED: <2024-03-05 Tue 09:30-11:00>\n"));
    HeadlessFx.waitUntil(
        "row",
        () ->
            list().listProperty().get().items().stream()
                .anyMatch(
                    item -> item instanceof EntryRow row && row.plainTitle().equals("Beans")));
    select("Beans");
    run(CommandId.SCHEDULE);
    awaitPopover();
    gestures("repeat=From this date/1/weeks");
    HeadlessFx.run(button("popover.date.set")::fire);
    String repeated = typed.replace("11:00>", "11:00 +1w>");
    awaitFile(repeated);
    run(CommandId.UNDO);
    awaitFile(typed);
    run(CommandId.UNDO);
    awaitFile(PLAN);

    captureWithPopover("type=2024-03-05 9:30-11:00");
    awaitFile(typed);
    run(CommandId.UNDO);
    awaitFile(PLAN);

    captureWithPopover("type=2024-03-05 9:30-11:00; repeat=From this date/1/weeks");
    awaitFile(repeated);
  }

  private void captureWithPopover(String gestures) {
    CaptureSheet sheet = startCapture("Beans");
    openPicker();
    gestures(gestures);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(button("popover.date.set")::fire);
    assertEquals(
        "2024-03-05 09:30-11:00", fx(() -> sheet.date(PlanningKeyword.SCHEDULED).getText()));
    capture(sheet);
  }

  /** A date of the title line comes before that of the field, so a picked one takes its place. */
  @Test
  void whatIsPickedOrRemovedIsWhatIsRehearsedAndWritten() {
    open(PLAN, TEMPLATE);
    CaptureSheet sheet = startCapture("Beans sched:fri dead:+3d");
    awaitAdded(sheet, "SCHEDULED: <2024-03-01 Fri>", true);
    openPicker();
    assertEquals("Tomorrow, Friday 1 March 2024", shownText("date-reading"));
    Snapshots.save("dates-capture", scene);
    gestures("type=5 9:30; repeat=From the day it is done/2/days");
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(button("popover.date.set")::fire);
    assertEquals("Beans dead:+3d", fx(() -> sheet.title().getText()));
    assertEquals("2024-03-05 09:30", fx(() -> sheet.date(PlanningKeyword.SCHEDULED).getText()));
    awaitAdded(sheet, "SCHEDULED: <2024-03-05 Tue 09:30 .+2d>", true);
    assertSame(pickButton(), fx(() -> scene.getFocusOwner()));

    // Escape: the form is as it was, with what the text of the field does not say.
    openPicker();
    assertEquals("From the day it is done", fx(() -> find(ChoiceButton.class, "Repeat").getText()));
    gestures("type=+9d");
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(popover().isEmpty());
    assertTrue(fx(() -> window.sheets().openProperty().get()));
    assertSame(pickButton(), fx(() -> scene.getFocusOwner()));
    assertEquals("Beans dead:+3d", fx(() -> sheet.title().getText()));
    assertEquals("2024-03-05 09:30", fx(() -> sheet.date(PlanningKeyword.SCHEDULED).getText()));
    awaitAdded(sheet, "SCHEDULED: <2024-03-05 Tue 09:30 .+2d>", true);

    openPicker();
    HeadlessFx.run(button("popover.date.remove")::fire);
    assertEquals("", fx(() -> sheet.date(PlanningKeyword.SCHEDULED).getText()));
    awaitAdded(sheet, "SCHEDULED", false);

    // There is nothing to remove any more.
    openPicker();
    assertFalse(
        fx(() ->
            all(popover().orElseThrow())
                .anyMatch(node ->
                    node instanceof Button button && "Remove Date".equals(button.getText()))));
    HeadlessFx.type(KeyCode.ESCAPE);
    capture(sheet);
    awaitFile("* Plan\n** TODO Beans\nDEADLINE: <2024-03-03 Sun>\n** TODO A\n");
  }

  // --- With the safety states -------------------------------------------------------

  private static final String DATED =
      "* TODO A\nSCHEDULED: <2024-03-01 Fri>\n* TODO B\nSeen <2024-02-29 Thu 09:00>\n* TODO C\n";
  private static final List<String> ADDED = List.of("+SCHEDULED: <2024-03-05 Tue>");

  /** From where a date is changed or removed, and the lines that go and come. */
  private enum From {
    LIST("-SCHEDULED: <2024-03-01 Fri>", "+SCHEDULED: <2024-03-05 Tue>"),
    INSPECTOR("-SCHEDULED: <2024-03-01 Fri>", "+SCHEDULED: <2024-03-05 Tue>"),
    TEXT("-Seen <2024-02-29 Thu 09:00>", "+Seen <2024-03-05 Tue 09:00>"),
    REMOVAL("-SCHEDULED: <2024-03-01 Fri>"),
    REMOVAL_COMMAND("-SCHEDULED: <2024-03-01 Fri>");

    private final List<String> lines;

    From(String... lines) {
      this.lines = List.of(lines);
    }

    /** Returns {@link #DATED} once it is done. */
    private String done() {
      String before = lines.getFirst().substring(1) + "\n";
      return DATED.replace(before, lines.size() == 1 ? "" : lines.getLast().substring(1) + "\n");
    }
  }

  private Node dateLabelOf(String title) {
    return fx(() ->
        list().lookupAll(".entry-row").stream()
            .filter(row ->
                row.isVisible()
                    && all(row)
                        .anyMatch(node ->
                            node instanceof Label label && title.equals(label.getText())
                                || node instanceof Text text && title.equals(text.getText())))
            .flatMap(DatesTest::all)
            .filter(node -> node.getStyleClass().contains("date-label") && node.isVisible())
            .findFirst()
            .orElseThrow());
  }

  /** Returns what is on the disk once the folder is open for writing, which makes files too. */
  private Map<Path, String> diskWhenOpen() {
    AtomicBoolean open = new AtomicBoolean();
    HeadlessFx.run(() -> session.writer().backups(file, _ -> open.set(true), _ -> open.set(true)));
    HeadlessFx.waitUntil("open", open::get);
    return files.disk();
  }

  /** Does everything but the last press. */
  private void decide(From from) {
    if (from == From.REMOVAL_COMMAND) {
      return;
    }
    switch (from) {
      case INSPECTOR ->
          HeadlessFx.click(
              fx(() -> workbench.inspector().dateField(PlanningKeyword.SCHEDULED).orElseThrow()));
      case TEXT -> {
        chooseInSidebar("Today");
        HeadlessFx.click(dateLabelOf("B"));
      }
      default -> run(CommandId.SCHEDULE);
    }
    awaitPopover();
    if (from != From.REMOVAL) {
      gestures(from == From.TEXT ? "type=2024-03-05 9:00" : "type=2024-03-05");
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void confirm(From from) {
    switch (from) {
      case REMOVAL_COMMAND -> run(CommandId.REMOVE_SCHEDULED);
      case REMOVAL -> HeadlessFx.run(button("popover.date.remove")::fire);
      default -> HeadlessFx.run(button("popover.date.set")::fire);
    }
  }

  private void scheduleAll() {
    selectAll();
    decide(From.LIST);
    confirm(From.LIST);
  }

  private Optional<ChangeSheet> changeSheet() {
    return fx(() ->
        all(scene.getRoot())
            .filter(ChangeSheet.class::isInstance)
            .map(ChangeSheet.class::cast)
            .findFirst());
  }

  private ChangeSheet awaitChanges(int pages) {
    HeadlessFx.waitUntil(
        "changes", () -> changeSheet().filter(sheet -> sheet.pages().size() >= pages).isPresent());
    HeadlessFx.awaitLayout(scene);
    return changeSheet().orElseThrow();
  }

  private void closeChanges() {
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> changeSheet().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private static List<String> abouts(ChangeSheet sheet) {
    return fx(() -> sheet.pages().stream().map(ChangeSheet.Page::about).toList());
  }

  /** The lines that go and come, for each page. */
  private static List<List<String>> changed(ChangeSheet sheet) {
    return fx(() ->
        sheet.pages().stream()
            .map(page ->
                page.diff().orElseThrow().lines().stream()
                    .filter(line -> line.kind() != LineDiff.Kind.KEPT)
                    .map(line ->
                        (line.kind() == LineDiff.Kind.ADDED ? "+" : "-") + line.text().strip())
                    .toList())
            .toList());
  }

  private Banner awaitRefusal() {
    HeadlessFx.waitUntil("banner", () -> !window.banners().banners().isEmpty());
    Banner banner = fx(() -> window.banners().banners().getFirst());
    assertEquals(Banner.Tone.REFUSAL, banner.tone());
    return banner;
  }

  @ParameterizedTest
  @EnumSource
  void aDryRunOfADateShowsTheDifferenceAndWritesNothing(From from) {
    open(DATED, "safety.dry_run = true");
    select("A");
    Map<Path, String> before = diskWhenOpen();
    decide(from);
    confirm(from);
    ChangeSheet sheet = awaitChanges(1);
    assertEquals(List.of(from.lines), changed(sheet));
    assertTrue(popover().isEmpty());
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    assertEquals(before, files.disk());
    closeChanges();
    assertTrue(fx(() -> window.commands().get(CommandId.UNDO).disabled().get()));
    assertTrue(fx(() -> window.commands().get(CommandId.SHOW_LAST_CHANGE).disabled().get()));
    // The popover is there for the next wish.
    run(CommandId.SCHEDULE);
    awaitPopover();
  }

  @Test
  void aDryRunOfTheDateOfSeveralEntriesIsOnePageForTheirFile() {
    open(DATED, "safety.dry_run = true");
    Map<Path, String> before = diskWhenOpen();
    scheduleAll();
    ChangeSheet sheet = awaitChanges(1);
    assertEquals(List.of(together(List.of(From.LIST.lines, ADDED, ADDED))), changed(sheet));
    Snapshots.save("dates-dry-run", scene);
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    assertEquals(before, files.disk());
  }

  /** What Emacs has not saved is not written over, unless the user says so. */
  @ParameterizedTest
  @EnumSource
  void aDateThatThePolicyRefusesCanBeWrittenAnyway(From from) {
    files.policy =
        _ ->
            (_, _) ->
                new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.locked", "/x/.#a.org"));
    open(DATED, "");
    select("A");
    decide(from);
    confirm(from);
    Banner banner = awaitRefusal();
    assertEquals(messages.text("policy.emacs.locked", "/x/.#a.org"), banner.text());
    assertEquals(DATED, files.read(file));
    HeadlessFx.run(banner.actions().getFirst().run());
    awaitFile(from.done());
    HeadlessFx.waitUntil(
        "no refusal",
        () ->
            window.banners().banners().stream()
                .noneMatch(one -> one.tone() == Banner.Tone.REFUSAL));
  }

  /** Another program writes the entry while the popover is open. */
  @ParameterizedTest
  @EnumSource
  void aDateOfAnEntryThatHasChangedIsRefusedAndCanBeSetAgain(From from) {
    open(DATED, "");
    select("A");
    decide(from);
    String next = from == From.TEXT ? "* TODO C" : "* TODO B";
    files.edit(file, next, "Foreign\n" + next);
    String foreign = files.read(file);
    confirm(from);
    Banner banner = awaitRefusal();
    assertEquals(messages.text("operation.entry-content-changed"), banner.text());
    assertEquals(List.of(), banner.actions());
    assertEquals(foreign, files.read(file));

    // The window has followed the file by now, and the same wish is possible.
    HeadlessFx.awaitLayout(scene);
    decide(from);
    confirm(from);
    awaitFile(from.done().replace(next, "Foreign\n" + next));
  }

  /** There is one write for each entry, and all of them are the last change. */
  @Test
  void theLastChangeIsTheDateOfEveryEntryInOrder() {
    Path other = files.write("b.org", "* TODO D\n");
    open(DATED, "");
    scheduleAll();
    HeadlessFx.waitUntil(
        "both files", () -> files.read(other).equals("* TODO D\nSCHEDULED: <2024-03-05 Tue>\n"));
    HeadlessFx.waitUntil(
        "all told",
        () ->
            list().listProperty().get().items().stream()
                    .filter(EntryRow.class::isInstance)
                    .map(EntryRow.class::cast)
                    .filter(row -> row.entry().entry().planning().isPresent())
                    .count()
                == 4);
    run(CommandId.SHOW_LAST_CHANGE);
    ChangeSheet sheet = awaitChanges(2);
    String about = ": change of a date";
    assertEquals(List.of("a.org" + about, "b.org" + about), abouts(sheet));
    assertEquals(List.of(together(List.of(From.LIST.lines, ADDED, ADDED)), ADDED), changed(sheet));
    closeChanges();

    // An undo is of both writes, which are then the last change.
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> files.read(other).equals("* TODO D\n"));
    HeadlessFx.waitUntil("redo", () -> !window.commands().get(CommandId.REDO).disabled().get());
    run(CommandId.SHOW_LAST_CHANGE);
    assertEquals(Set.of("a.org: undo", "b.org: undo"), new HashSet<>(abouts(awaitChanges(2))));
  }

  private static List<String> together(List<List<String>> lines) {
    return lines.stream().flatMap(List::stream).toList();
  }

  @Test
  void aDryRunOfACaptureWithAPickedDateSaysSoInItsSheet() {
    open(PLAN, "safety.dry_run = true\n" + TEMPLATE);
    CaptureSheet sheet = startCapture("Beans");
    Map<Path, String> before = diskWhenOpen();
    openPicker();
    gestures("type=2024-03-05 9:30");
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(button("popover.date.set")::fire);
    awaitAdded(sheet, "SCHEDULED: <2024-03-05 Tue 09:30>", true);
    HeadlessFx.run(sheet.title()::requestFocus);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("the text", () -> !sheet.problem().isEmpty());
    assertEquals(
        "Dry run: nothing was written\nIn a.org, lines added: 2, lines removed: 0.",
        fx(sheet::problem));
    assertEquals("2024-03-05 09:30", fx(() -> sheet.date(PlanningKeyword.SCHEDULED).getText()));
    assertTrue(changeSheet().isEmpty());
    assertEquals(List.of(), fx(() -> window.banners().banners()));
    assertEquals(before, files.disk());
  }

  // --- Nothing of the operations is left out --------------------------------------

  /**
   * Returns the fields of the popover that make a part of an operation, by their names. A new
   * argument of an operation does not compile here until it is taken up, with its field or with the
   * reason why it has none.
   */
  private static Stream<String> fields(Object part) {
    return switch (part) {
      // Which date it is comes from where the popover was opened, the note from its own sheet.
      case SetDate(var _, When when, var repeater, var warning, var _) ->
          Stream.of(fields(when), fields(repeater.orElseThrow()), fields(warning.orElseThrow()))
              .flatMap(names -> names);
      case PlannedDate(When when, var repeater, var delay, _) ->
          Stream.of(fields(when), fields(repeater.orElseThrow()), fields(delay.orElseThrow()))
              .flatMap(names -> names);
      case RemoveDate(var _, var _) -> Stream.of("Remove Date");
      case SetWarning(var _, int _) -> Stream.of("Length of the delay");
      // The place and the text of a timestamp come from the row.
      case MoveTimestamp(int _, String _, DateMove move) -> fields(move);
      case DateMove move ->
          switch (move) {
            case DateMove.ByDays(int _) -> Stream.of(TYPED);
            case DateMove.ByMinutes(int _) -> Stream.of("Start time", "End time");
            case DateMove.Until(var _) -> Stream.of("End time");
            case DateMove.To(When when) -> fields(when);
          };
      case When(var _, var _, var _) -> Stream.of(TYPED, "Start time", "End time");
      // Absent: the limit of a habit, which is kept but not offered; no case shows Org given one.
      case Repeater(var _, Interval interval, var _) ->
          Stream.concat(
              Stream.of("Repeat"),
              fields(interval)
                  .map(name ->
                      name.equals("amount")
                          ? "Number of units between repetitions"
                          : "Unit of the repetition"));
      // Absent: "the first date only" (--2d), which Org loses beside a repeater.
      case Delay(boolean _, Interval interval) ->
          Stream.concat(
              Stream.of("Delay"),
              fields(interval)
                  .map(
                      name -> name.equals("amount") ? "Length of the delay" : "Unit of the delay"));
      case Interval(int _, Interval.Unit _) -> Stream.of("amount", "unit");
      default -> throw new AssertionError(part.getClass().getSimpleName());
    };
  }

  @Test
  void everyArgumentOfTheOperationsHasItsField() {
    Interval week = new Interval(1, Interval.Unit.WEEK);
    When when = When.day(OrgDate.of(LocalDate.of(2024, 3, 5)));
    var repeater = Optional.of(new Repeater(Repeater.Kind.CUMULATE, week, Optional.empty()));
    var delay = Optional.of(new Delay(false, week));
    open(SIMPLE, "");
    select("A");
    run(CommandId.SCHEDULE);
    awaitPopover();
    // In a new date there is neither, so the numbers show only once they are asked for.
    gestures("repeat=From this date/1/days; delay=After the date/1/days");
    HeadlessFx.awaitLayout(scene);
    List<String> shown =
        fx(() ->
            all(popover().orElseThrow())
                .filter(node -> node.isVisible() && !node.isDisabled())
                .flatMap(node ->
                    Stream.of(
                        String.valueOf(node.getAccessibleText()),
                        node instanceof Button button ? String.valueOf(button.getText()) : ""))
                .toList());
    Stream.of(
            new SetDate(PlanningKeyword.SCHEDULED, when, repeater, delay, new NoteInput.Unasked()),
            new RemoveDate(PlanningKeyword.SCHEDULED, new NoteInput.Unasked()),
            new SetWarning(PlanningKeyword.SCHEDULED, 1),
            new MoveTimestamp(0, "", new DateMove.To(when)),
            new DateMove.ByDays(1),
            new DateMove.ByMinutes(1),
            new PlannedDate(when, repeater, delay))
        .flatMap(DatesTest::fields)
        .forEach(name -> assertTrue(shown.contains(name), name));
    assertEquals(
        1 + Repeater.Kind.values().length,
        fx(() -> find(ChoiceButton.class, "Repeat").getItems().size()));
    for (String unit : List.of("Unit of the repetition", "Unit of the delay")) {
      assertEquals(
          Interval.Unit.values().length,
          fx(() -> find(ChoiceButton.class, unit).getItems().size()));
    }
  }

  // --- What it looks like --------------------------------------------------------

  private static final String GARDEN =
      """
      * Garden
      ** TODO [#A] Water the café plants before the holidays :garden:
      SCHEDULED: <2024-03-01 Fri 09:30-11:00 +1w -2d> DEADLINE: <2024-03-04 Mon>
      ** TODO Prune the roses
      SCHEDULED: <2024-03-02 Sat .+2d/4d>
      """;

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    messages = Messages.load(language);
    String suffix = language.name().toLowerCase(Locale.ROOT);
    open(GARDEN, "");
    select("Water the café plants before the holidays");
    HeadlessFx.click(dateLabel());
    awaitPopover();
    Snapshots.save("dates-row-" + suffix, scene);
    TextField typed = find(TextField.class, messages.text("popover.date.typed"));
    HeadlessFx.run(() -> typed.setText("2024-02-30"));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("dates-invalid-" + suffix, scene);
    HeadlessFx.type(KeyCode.ESCAPE);

    run(CommandId.SCHEDULE);
    awaitPopover();
    Snapshots.save("dates-full-" + suffix, scene);
    HeadlessFx.type(KeyCode.ESCAPE);

    run(CommandId.DEADLINE);
    awaitPopover();
    Snapshots.save("dates-inspector-" + suffix, scene);
    HeadlessFx.type(KeyCode.ESCAPE);

    select("Prune the roses");
    run(CommandId.SCHEDULE);
    awaitPopover();
    Snapshots.save("dates-habit-" + suffix, scene);
  }

  // --- Dates as the preferences ask for ----------------------------------------------

  private static final String OTHERWISE =
      """
      dates.format = "numeric"
      dates.clock = "12h"
      dates.relative = false
      dates.past_days_counted = 0
      dates.prefer_future = false
      dates.start_on = "tomorrow"
      """;

  /** How dates are shown is never how they are written. */
  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "schedule-add-range | type=2024-03-05 9:30 AM-11:00",
        "schedule-change-keeps-repeater | type=2024-03-05",
        "schedule-typed-keeps-time | type=2024-03-02",
        "schedule-typed-keeps-range | type=2024-03-02",
        "schedule-typed-duration | type=2024-03-05 23:00+2",
        "schedule-typed-past-day | type=2-10",
        "deadline-add | type=2024-03-05",
        "deadline-log-note | type=2024-03-05",
      })
  void theBytesDoNotDependOnHowDatesAreShown(String name, String gestures) {
    String given = text(name, "case.el");
    Matcher settings = SETTINGS.matcher(given);
    String text = settings.find() ? settings.group(1).replace("\\\"", "\"") + "\n" : "";
    open(text(name, "input.org"), OTHERWISE + text.replaceAll("(?m)^dates\\..*\n", ""));
    select("Walk");
    run(name.startsWith("deadline") ? CommandId.DEADLINE : CommandId.SCHEDULE);
    awaitPopover();
    gestures(gestures);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(button("popover.date.set")::fire);
    finishCase(name);
  }

  @ParameterizedTest
  @CsvSource({"today, 2024-02-29 Thu", "tomorrow, 2024-03-01 Fri"})
  void theDayThatIsProposedIsTheOneAskedFor(String day, String written) {
    open("* TODO Walk\n", "dates.start_on = \"" + day + "\"");
    select("Walk");
    run(CommandId.SCHEDULE);
    awaitPopover();
    HeadlessFx.run(button("popover.date.set")::fire);
    awaitFile("* TODO Walk\nSCHEDULED: <" + written + ">\n");
  }

  /** Without a new start, and without reading the Org files again. */
  @Test
  void theWindowFollowsAChangeOfHowDatesAreShown() {
    open("* TODO Walk\nSCHEDULED: <2024-03-01 Fri 14:30>\n", "");
    select("Walk");
    assertTrue(shows("Tomorrow"), "tomorrow");
    assertTrue(shows("14:30"), "half past two");

    String before = files.read(files.preferencesFile());
    files.preferences(OTHERWISE + before);
    session.refresh();
    HeadlessFx.waitUntil("numbers", () -> shows("01/03"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(shows("2:30 PM"), "half past two in the afternoon");
    assertFalse(shows("Tomorrow"), "tomorrow has no name");
    assertFalse(shows("14:30"), "no hour of the other clock");

    run(CommandId.SCHEDULE);
    awaitPopover();
    assertEquals("2:30 PM", fx(() -> find(TextField.class, "Start time").getText()));
    HeadlessFx.type(KeyCode.ESCAPE);

    files.preferences(before);
    session.refresh();
    HeadlessFx.waitUntil("words", () -> shows("Tomorrow") && !shows("01/03"));
  }

  /** What the entries of the calendar say is made in the background, with the state. */
  @Test
  void theCalendarFollowsAChangeOfTheClock() {
    open("* TODO Walk\nSCHEDULED: <2024-03-01 Fri 14:30>\n", "");
    run(CommandId.SHOW_WEEK);
    HeadlessFx.waitUntil("an entry", () -> says("Walk", "14:30"));
    assertTrue(shows("13:00"), "an hour");

    files.preferences("dates.clock = \"12h\"\n" + files.read(files.preferencesFile()));
    session.refresh();
    HeadlessFx.waitUntil("the entry", () -> says("Walk", "2:30 PM"));
    HeadlessFx.awaitLayout(scene);
    assertTrue(shows("1:00 PM"), "an hour");
    assertFalse(shows("13:00"), "an hour of the other clock");
  }

  private boolean says(String title, String time) {
    return fx(() ->
        all(scene.getRoot())
            .filter(Node::isVisible)
            .map(Node::getAccessibleText)
            .anyMatch(said -> said != null && said.contains(title) && said.contains(time)));
  }

  private boolean shows(String text) {
    return fx(() ->
        all(scene.getRoot())
            .filter(Labeled.class::isInstance)
            .filter(Node::isVisible)
            .map(node -> ((Labeled) node).getText())
            .anyMatch(shown -> shown != null && shown.contains(text)));
  }
}
