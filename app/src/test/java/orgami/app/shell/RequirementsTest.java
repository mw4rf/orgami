package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;
import static orgami.app.shell.EntryWindow.oracle;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.TextField;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.NoteSheet;
import orgami.app.controls.RequirementsSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.Banner;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesChange;
import orgami.orgcore.edit.LineDiff;
import orgami.store.WritePolicy;

/** States that want values ({@code requires}), from the window down to the bytes of the files. */
@ExtendWith(HeadlessFx.class)
class RequirementsTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private EntryWindow window;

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

  private static final String EFFORT = "[[property]]\nkey = \"Effort\"\ntype = \"duration\"\n";

  private static String wanted(String state, String... keys) {
    return "todo.keyword."
        + state
        + ".requires = ["
        + List.of(keys).stream().map(key -> "\"" + key + "\"").collect(Collectors.joining(", "))
        + "]\n";
  }

  private void open(String text, String settings) {
    window = EntryWindow.of(files, messages, text, settings);
  }

  private RequirementsSheet awaitSheet() {
    HeadlessFx.waitUntil(
        "requirements",
        () -> window.sheet().filter(RequirementsSheet.class::isInstance).isPresent());
    HeadlessFx.awaitLayout(window.scene);
    return (RequirementsSheet) window.sheet().orElseThrow();
  }

  private void awaitNoSheet() {
    HeadlessFx.waitUntil("no sheet", () -> window.sheet().isEmpty());
    HeadlessFx.awaitLayout(window.scene);
  }

  private void accept() {
    window.press(window.button(messages.text("requires.do")));
  }

  private NoteSheet awaitNote() {
    HeadlessFx.waitUntil(
        "note", () -> window.sheet().filter(NoteSheet.class::isInstance).isPresent());
    HeadlessFx.awaitLayout(window.scene);
    return (NoteSheet) window.sheet().orElseThrow();
  }

  private void note(String text) {
    NoteSheet sheet = awaitNote();
    HeadlessFx.run(() -> sheet.text().setText(text));
    window.press(window.button(messages.text("note.save")));
  }

  private boolean canUndo() {
    return fx(() -> !window.window.commands().get(CommandId.UNDO).disabled().get());
  }

  // --- The bytes that Emacs writes ---------------------------------------------

  @ParameterizedTest
  @ValueSource(
      strings = {
        "state-with-properties-new-drawer",
        "state-with-properties-existing-drawer",
        "state-with-properties-empty-value",
        "state-with-properties-note",
        "state-with-properties-closing-note",
        "state-with-properties-logbook",
        "state-with-properties-repeat",
        "state-with-properties-repeat-to-state",
        "state-with-properties-logging"
      })
  void oneWriteHasTheBytesOfTheCommandsOfEmacsAndIsUndoneAtOnce(String name) throws Exception {
    String input = oracle(name, "input.org");
    String expected = oracle(name, "expected.org");
    String state =
        name.endsWith("existing-drawer") ? "HOLD" : name.endsWith("-note") ? "WAIT" : "DONE";
    if (name.endsWith("closing-note")) {
      state = "DONE";
    }
    String[] keys =
        switch (name.substring("state-with-properties-".length())) {
          case "new-drawer" -> new String[] {"Effort", "Label"};
          case "repeat-to-state" -> new String[] {"REPEAT_TO_STATE"};
          case "logging" -> new String[] {"LOGGING"};
          default -> new String[] {"Effort"};
        };
    String log =
        switch (name.substring("state-with-properties-".length())) {
          case "new-drawer", "logging" -> "log.done = \"time\"\n";
          case "closing-note" -> "log.done = \"note\"\n";
          default -> "";
        };
    open(input, log + wanted(state, keys) + EFFORT);
    window.select("Walk");
    window.choose("State", state);
    awaitSheet();
    for (String key : keys) {
      window.write(
          key,
          switch (key) {
            case "Effort" -> "60";
            case "Label" -> "two words";
            case "LOGGING" -> "nil";
            default -> "NEXT";
          });
    }
    accept();
    if (name.endsWith("note")) {
      assertEquals(input, files.read(window.file));
      note(state.equals("WAIT") ? "Rain is forecast." : "All of it.");
    }
    window.awaitFile(expected);
    awaitNoSheet();
    window.run(CommandId.UNDO);
    window.awaitFile(input);
    HeadlessFx.waitUntil("one step", () -> !canUndo());
    window.run(CommandId.REDO);
    window.awaitFile(expected);
  }

  // --- One path for every way to ask -------------------------------------------

  private static final String TASK = "* TODO A\n* TODO B\n";
  private static final String TASK_DONE =
      "* DONE A\n:PROPERTIES:\n:Effort:   1:00\n:END:\n* TODO B\n";

  @ParameterizedTest
  @ValueSource(strings = {"command", "key", "checkbox", "inspector", "menu of the list"})
  void everyWayToAskGoesThroughTheSheet(String way) {
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    switch (way) {
      case "command" -> window.run(CommandId.MARK_DONE);
      case "key" -> HeadlessFx.typeShortcut(KeyCode.ENTER);
      case "checkbox" -> HeadlessFx.click(fx(() -> window.scene.lookup(".state-mark")));
      case "inspector" -> window.choose("State", "DONE");
      default -> {
        Node row = fx(() -> window.scene.lookup(".state-mark"));
        HeadlessFx.run(() ->
            Event.fireEvent(
                row,
                new ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, false, null)));
        HeadlessFx.run(() ->
            menu().getItems().stream()
                .filter(item -> item.getText().equals("DONE"))
                .findFirst()
                .orElseThrow()
                .fire());
      }
    }
    RequirementsSheet sheet = awaitSheet();
    HeadlessFx.waitUntil("lines", () -> !sheet.lines().lines().isEmpty());
    window.write("Effort", "1h");
    accept();
    window.awaitFile(TASK_DONE);
    HeadlessFx.waitUntil("shown", () -> window.keyword("A").equals("DONE"));
  }

  private static ContextMenu menu() {
    return Window.getWindows().stream()
        .filter(ContextMenu.class::isInstance)
        .map(ContextMenu.class::cast)
        .filter(ContextMenu::isShowing)
        .findFirst()
        .orElseThrow();
  }

  @Test
  void aTaskThatIsFinishedForGoodIsAskedForItsValuesToo() {
    String input = "* TODO A\nSCHEDULED: <2024-03-04 Mon +1w>\n";
    open(input, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    window.run(CommandId.MARK_DONE_STOP_REPEATING);
    awaitSheet();
    window.write("Effort", "1h");
    accept();
    window.awaitFile(
        "* DONE A\nSCHEDULED: <2024-03-04 Mon +0w>\n:PROPERTIES:\n:Effort:   1:00\n:END:\n");
    window.run(CommandId.UNDO);
    window.awaitFile(input);
  }

  @Test
  void theKeyboardIsEnough() {
    open(TASK, wanted("DONE", "Effort", "Label") + EFFORT);
    window.select("A");
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    awaitSheet();
    assertEquals(window.find(TextField.class, "Effort"), fx(() -> window.scene.getFocusOwner()));
    window.type("Effort", "soon");
    assertTrue(window.says(messages.text("property.invalid.duration")));
    assertEquals(window.find(TextField.class, "Effort"), fx(() -> window.scene.getFocusOwner()));
    window.type("Effort", "1h");
    HeadlessFx.waitUntil(
        "next field", () -> window.scene.getFocusOwner() == window.find(TextField.class, "Label"));
    // What is missing is said, and nothing is written.
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.awaitLayout(window.scene);
    assertTrue(window.says(messages.text("requires.missing", "Label")));
    window.type("Label", "x");
    HeadlessFx.waitUntil(
        "button",
        () -> window.scene.getFocusOwner() == window.button(messages.text("requires.do")));
    assertEquals(TASK, files.read(window.file));
    HeadlessFx.type(KeyCode.ENTER);
    window.awaitFile("* DONE A\n:PROPERTIES:\n:Effort:   1:00\n:Label:    x\n:END:\n* TODO B\n");
  }

  @Test
  void theLinesAreThoseThatAreWritten() {
    open(TASK, wanted("DONE", "Effort") + EFFORT + "[log]\ndone = \"time\"\n");
    window.select("A");
    window.run(CommandId.MARK_DONE);
    RequirementsSheet sheet = awaitSheet();
    window.write("Effort", "1h");
    HeadlessFx.waitUntil("lines", () -> added(sheet).size() == 5);
    List<String> shown = added(sheet);
    accept();
    String expected = String.join("\n", shown) + "\n* TODO B\n";
    window.awaitFile(expected);
  }

  /** Changes the preferences as their window does, and waits for the state that has them. */
  private void prefer(String table, String key, Object value) {
    var before = fx(() -> window.session.stateProperty().get().preferences());
    HeadlessFx.run(() ->
        window.session.edit(
            window.session.documentProperty().get().orElseThrow(),
            List.of(new PreferencesChange.Set(PreferencePath.of(table).key(key), value)),
            _ -> {}));
    TestWorkspace.await(
        window.session,
        state -> state.phase() instanceof Ready && !state.preferences().equals(before));
    HeadlessFx.awaitLayout(window.scene);
  }

  /** What is written is what was last shown, whatever the preferences were at first. */
  @ParameterizedTest
  @ValueSource(strings = {"done", "done_with_time"})
  void theLinesFollowThePreferencesThatChangeThem(String key) {
    boolean logged = key.equals("done_with_time");
    open(TASK, wanted("DONE", "Effort") + EFFORT + (logged ? "[log]\ndone = \"time\"\n" : ""));
    window.select("A");
    window.run(CommandId.MARK_DONE);
    RequirementsSheet sheet = awaitSheet();
    window.write("Effort", "1h");
    HeadlessFx.waitUntil("lines", () -> added(sheet).size() == (logged ? 5 : 4));
    List<String> old = added(sheet);
    prefer("log", key, logged ? (Object) false : "time");
    HeadlessFx.waitUntil("other lines", () -> !added(sheet).equals(old));
    List<String> shown = added(sheet);
    assertTrue(shown.get(1).startsWith("CLOSED: ["), "the record");
    accept();
    window.awaitFile(String.join("\n", shown) + "\n* TODO B\n");
    assertEquals(List.of(), fx(() -> window.window.banners().banners()));
  }

  /** A question that the new preferences bring is announced, and asked. */
  @Test
  void aNoteThatThePreferencesWantFromNowOnIsAskedFor() {
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    window.run(CommandId.MARK_DONE);
    RequirementsSheet sheet = awaitSheet();
    window.write("Effort", "1h");
    HeadlessFx.waitUntil("lines", () -> added(sheet).size() == 4);
    assertFalse(window.says(messages.text("requires.later")));
    prefer("log", "done", "note");
    HeadlessFx.waitUntil("later", () -> window.says(messages.text("requires.later")));
    accept();
    note("Fine.");
    HeadlessFx.waitUntil("written", () -> files.read(window.file).contains("Fine."));
    assertEquals(List.of(), fx(() -> window.window.banners().banners()));
  }

  @Test
  void aKeyThatChangesNothingInAFileLeavesTheSheetAlone() {
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    window.run(CommandId.MARK_DONE);
    RequirementsSheet sheet = awaitSheet();
    window.write("Effort", "1h");
    HeadlessFx.waitUntil("lines", () -> added(sheet).size() == 4);
    Node row = fx(() -> sheet.lines().getChildren().getFirst());
    Node focused = fx(() -> window.scene.getFocusOwner());
    prefer("dates", "relative", false);
    // Whatever was rehearsed for it has ended once another rehearsal has.
    AtomicReference<Runnable> release = new AtomicReference<>();
    window.session.writer().alone(release::set);
    HeadlessFx.waitUntil("its turn", () -> release.get() != null);
    release.get().run();
    HeadlessFx.awaitLayout(window.scene);
    assertSame(row, fx(() -> sheet.lines().getChildren().getFirst()));
    assertSame(focused, fx(() -> window.scene.getFocusOwner()));
    accept();
    window.awaitFile(TASK_DONE);
    assertEquals(List.of(), fx(() -> window.window.banners().banners()));
  }

  /**
   * To show lines is no change: they come while a command holds the writer, and hold up none. No
   * command starts while the sheet is there.
   */
  @Test
  void theLinesNeitherWaitForACommandNorHoldOneUp() {
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    assertFalse(isDisabled(CommandId.DELETE_ENTRY));
    AtomicReference<Runnable> release = new AtomicReference<>();
    window.session.writer().alone(release::set);
    HeadlessFx.waitUntil("held", () -> release.get() != null);
    window.run(CommandId.MARK_DONE);
    RequirementsSheet sheet = awaitSheet();
    HeadlessFx.waitUntil("lines", () -> !sheet.lines().lines().isEmpty());
    for (CommandId id :
        List.of(CommandId.DELETE_ENTRY, CommandId.REFILE, CommandId.PROMOTE, CommandId.MARK_DONE)) {
      assertTrue(isDisabled(id), id.name());
    }
    release.get().run();

    // Nothing is left on its way by the rehearsals: another one has its turn at once.
    release.set(null);
    window.write("Effort", "1h");
    window.session.writer().alone(release::set);
    HeadlessFx.waitUntil("its turn", () -> release.get() != null);
    release.get().run();
    giveUp();
    assertFalse(isDisabled(CommandId.DELETE_ENTRY));
    assertEquals(TASK, files.read(window.file));
  }

  private boolean isDisabled(CommandId id) {
    return fx(() -> window.window.commands().get(id).disabled().get());
  }

  private static List<String> added(RequirementsSheet sheet) {
    return fx(() -> sheet.lines().lines()).stream()
        .filter(line -> line.kind() == LineDiff.Kind.ADDED)
        .map(line -> line.text().stripTrailing())
        .toList();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void givingUpWritesNothingAndLeavesTheState(boolean byKey) {
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    window.choose("State", "DONE");
    awaitSheet();
    window.write("Effort", "1h");
    if (byKey) {
      HeadlessFx.type(KeyCode.ESCAPE);
    } else {
      window.press(window.button("Change Nothing"));
    }
    awaitNoSheet();
    assertEquals(TASK, files.read(window.file));
    assertEquals("TODO", window.keyword("A"));
    HeadlessFx.waitUntil(
        "state shown",
        () ->
            window.find(orgami.app.controls.ChoiceButton.class, "State").getText().equals("TODO")
                && !window
                    .find(orgami.app.controls.ChoiceButton.class, "State")
                    .getPseudoClassStates()
                    .contains(javafx.css.PseudoClass.getPseudoClass("waiting")));
    assertTrue(!canUndo());
    assertEquals(List.of(), fx(() -> window.window.banners().banners()));
  }

  // --- When nothing is asked -----------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"none", "present", "inherited", "other state", "read-only"})
  void aStateThatLacksNothingAsksNothing(String why) {
    String input =
        switch (why) {
          case "present" -> "* TODO A\n:PROPERTIES:\n:X: 1\n:END:\n";
          case "inherited" -> "#+PROPERTY: X 1\n* TODO A\n";
          default -> "* TODO A\n";
        };
    open(
        input,
        switch (why) {
          case "none" -> "";
          case "inherited" ->
              wanted("DONE", "X") + "[[property]]\nkey = \"X\"\ntype = \"text\"\ninherit = true\n";
          case "read-only" ->
              wanted("DONE", "X")
                  + "[[property]]\nkey = \"X\"\ntype = \"text\"\nread_only = true\n";
          case "other state" -> wanted("TODO", "X");
          default -> wanted("DONE", "X");
        });
    window.select("A");
    window.run(CommandId.MARK_DONE);
    window.awaitFile(input.replace("* TODO", "* DONE"));
    assertTrue(window.sheet().isEmpty());
    assertEquals("Undo: change of state", window.window.commands().get(CommandId.UNDO).title());
  }

  @Test
  void aValueFromAboveCountsOnlyIfThePropertyInherits() {
    open(
        "* TODO P\n:PROPERTIES:\n:Effort: 1:00\n:END:\n** TODO A\n",
        wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    window.run(CommandId.MARK_DONE);
    awaitSheet();
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
  }

  /** Another program may leave such an entry: it is shown as it is, and nothing is asked. */
  @Test
  void aFileEditedElsewhereIsShownAsItIs() {
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    String edited = "* DONE A\n* TODO B\n";
    files.edit(window.file, "* TODO A", "* DONE A");
    files.refresh(window.session, window.file);
    HeadlessFx.waitUntil("read again", () -> window.keyword("A").equals("DONE"));
    window.select("A");
    assertTrue(window.sheet().isEmpty());
    assertEquals(List.of(), fx(() -> window.window.banners().banners()));
    assertEquals(0, fx(() -> window.session.stateProperty().get().problems().size()));
    assertEquals(edited, files.read(window.file));
    // The same state again asks nothing either.
    window.choose("State", "DONE");
    HeadlessFx.awaitLayout(window.scene);
    assertTrue(window.sheet().isEmpty());
    assertEquals(edited, files.read(window.file));
  }

  /** Before the refusal that is certain, no value is asked for. */
  @Test
  void aFileThatCannotBeWrittenIsRefusedWithoutASheet() {
    assertTrue(files.write("a.org", TASK).toFile().setWritable(false));
    window = EntryWindow.on(files, messages, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    window.run(CommandId.MARK_DONE);
    awaitRefusal("write-protected");
    assertEquals(TASK, files.read(window.file));
    assertTrue(window.file.toFile().setWritable(true));
  }

  @Test
  void withPreferencesThatAreNotValidTheChangeIsRefusedWithoutASheet() {
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    files.preferences(files.read(files.preferencesFile()) + "\n[ui]\ntheme = 3\n");
    window.session.refresh();
    HeadlessFx.waitUntil(
        "not valid", () -> window.session.stateProperty().get().hasInvalidPreferences());
    window.run(CommandId.MARK_DONE);
    awaitRefusal(messages.text("write.blocked.invalid-preferences"));
    assertEquals(TASK, files.read(window.file));
  }

  private void awaitRefusal(String text) {
    HeadlessFx.waitUntil(
        "a sheet or a refusal",
        () ->
            window.sheet().isPresent()
                || window.window.banners().banners().stream()
                    .anyMatch(banner -> banner.tone() == Banner.Tone.REFUSAL));
    assertTrue(window.sheet().isEmpty(), "no sheet");
    assertTrue(
        fx(() ->
            window.window.banners().banners().stream()
                .anyMatch(banner -> banner.text().contains(text))));
  }

  // --- Values that are kept -----------------------------------------------------

  private String effortAskedFor(String title, String state) {
    window.select(title);
    window.choose("State", state);
    awaitSheet();
    return fx(() -> window.find(TextField.class, "Effort").getText());
  }

  private void giveUp() {
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
  }

  @Test
  void valuesAreKeptForTheSameEntryAndStateOnly() {
    String input = "#+TODO: TODO WAIT(w@) HOLD | DONE\n* TODO A\n* TODO B\n";
    open(
        input,
        "[todo.keyword]\nWAIT.requires = [\"Effort\"]\nHOLD.requires = [\"Effort\"]\n" + EFFORT);
    assertEquals("", effortAskedFor("A", "WAIT"));
    window.write("Effort", "1h");
    accept();
    awaitNote();
    window.press(window.button(messages.text("note.cancel")));
    awaitNoSheet();

    assertEquals("", effortAskedFor("B", "WAIT"));
    giveUp();
    assertEquals("", effortAskedFor("A", "HOLD"));
    giveUp();
    assertEquals("1:00", effortAskedFor("A", "WAIT"));
    giveUp();
    assertEquals(input, files.read(window.file));
  }

  @Test
  void valuesThatWereWrittenAreNotOfferedAgain() {
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    assertEquals("", effortAskedFor("A", "DONE"));
    window.write("Effort", "1h");
    accept();
    window.awaitFile(TASK_DONE);
    HeadlessFx.waitUntil("can undo", this::canUndo);
    window.run(CommandId.UNDO);
    window.awaitFile(TASK);
    HeadlessFx.waitUntil("shown", () -> window.keyword("A").equals("TODO"));
    assertEquals("", effortAskedFor("A", "DONE"));
    giveUp();
  }

  // --- An identifier -------------------------------------------------------------

  /**
   * The gate wants an entry whose identifier changes to be found by its content. Of two lines Org
   * reads the last one, which is empty here, and replaces the first one (oracle {@code
   * property-replace-duplicate}), which still finds the entry.
   */
  @ParameterizedTest
  @ValueSource(strings = {"", ":ID:\n", ":ID: old\n:ID:\n"})
  void anIdentifierCanBeRequired(String lines) {
    String drawer = lines.isEmpty() ? "" : ":PROPERTIES:\n" + lines + ":END:\n";
    open("* TODO A\n" + drawer, wanted("DONE", "ID"));
    window.select("A");
    window.run(CommandId.MARK_DONE);
    awaitSheet();
    window.write("ID", "new");
    accept();
    String rest = lines.contains("old") ? ":ID:\n" : "";
    window.awaitFile("* DONE A\n:PROPERTIES:\n:ID:       new\n" + rest + ":END:\n");
    assertEquals(List.of(), fx(() -> window.window.banners().banners()));
  }

  // --- With what the change itself asks --------------------------------------------

  /** First the values, then whether to go on over many repetitions, then the note. */
  @Test
  void theQuestionsComeInOneOrder() {
    String input = "* TODO A\nSCHEDULED: <2024-01-01 Mon ++1d>\n";
    open(input, wanted("DONE", "Effort") + EFFORT + "[log]\nrepeat = \"note\"\n");
    window.select("A");
    window.run(CommandId.MARK_DONE);
    awaitSheet();
    window.write("Effort", "1h");
    HeadlessFx.waitUntil("later", () -> window.says(messages.text("requires.later")));
    accept();
    HeadlessFx.waitUntil(
        "repetitions", () -> window.sheet().filter(ConfirmSheet.class::isInstance).isPresent());
    HeadlessFx.awaitLayout(window.scene);
    window.press(window.button(messages.text("repetition.many.yes")));
    note("Fine.");
    HeadlessFx.waitUntil("written", () -> files.read(window.file).contains("Fine."));
    String text = files.read(window.file);
    assertTrue(text.contains(":Effort:   1:00\n:LAST_REPEAT:"));
    assertTrue(text.startsWith("* TODO A\nSCHEDULED: <2024-03-01 Fri ++1d>\n"));
    window.run(CommandId.UNDO);
    window.awaitFile(input);
  }

  @Test
  void aNoteThatIsGivenUpWritesNothingAndTheValuesAreThereAgain() {
    String input = "#+TODO: TODO WAIT(w@) | DONE\n* TODO A\n";
    open(input, wanted("WAIT", "Effort") + EFFORT);
    window.select("A");
    window.choose("State", "WAIT");
    awaitSheet();
    window.write("Effort", "1h");
    accept();
    awaitNote();
    window.press(window.button(messages.text("note.cancel")));
    awaitNoSheet();
    assertEquals(input, files.read(window.file));

    window.choose("State", "WAIT");
    awaitSheet();
    assertEquals("1:00", fx(() -> window.find(TextField.class, "Effort").getText()));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNoSheet();
  }

  @Test
  void aRefusedChangeCanBeWrittenAnywayWithItsValues() {
    files.policy =
        _ -> (_, _) -> new WritePolicy.Answer.Refuse(new WritePolicy.Reason("emacs.locked", "x"));
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    window.run(CommandId.MARK_DONE);
    awaitSheet();
    window.write("Effort", "1h");
    accept();
    HeadlessFx.waitUntil("refused", () -> window.says(messages.text("write.anyway")));
    assertEquals(TASK, files.read(window.file));
    window.press(window.button(messages.text("write.anyway")));
    window.awaitFile(TASK_DONE);
    // They are written now, and do not come back.
    HeadlessFx.waitUntil("written", () -> window.keyword("A").equals("DONE"));
    files.write("a.org", TASK);
    files.refresh(window.session, window.file);
    HeadlessFx.waitUntil("shown", () -> window.keyword("A").equals("TODO"));
    assertEquals("", effortAskedFor("A", "DONE"));
    giveUp();
  }

  /** Has every write refused for a reason, or none if it is empty. */
  private void refuseFor(AtomicReference<String> reason) {
    files.policy =
        _ ->
            (_, _) ->
                reason.get().isEmpty()
                    ? new WritePolicy.Answer.Allow()
                    : new WritePolicy.Answer.Refuse(
                        new WritePolicy.Reason("emacs.locked", reason.get()));
  }

  /** Asks for a state, with an effort. */
  private void ask(String title, String state, String effort) {
    effortAskedFor(title, state);
    window.write("Effort", effort);
    accept();
    awaitNoSheet();
  }

  private List<Banner> refusals() {
    return fx(() ->
        window.window.banners().keptProperty().get().stream()
            .filter(banner -> banner.tone() == Banner.Tone.REFUSAL)
            .toList());
  }

  private void awaitRefusals(String... abouts) {
    HeadlessFx.waitUntil(
        "refusals of " + List.of(abouts),
        () -> refusals().stream().map(Banner::about).toList().equals(List.of(abouts)));
    HeadlessFx.awaitLayout(window.scene);
  }

  private void writeAnyway(Banner banner) {
    HeadlessFx.run(banner.actions().getFirst().run());
  }

  private static final String WITH_PROPERTIES = "”: change of state with its properties";

  @ParameterizedTest
  @ValueSource(strings = {"x", "y"})
  void aChangeThatIsRefusedAgainIsOfferedOnceWithTheLastValues(String second) {
    AtomicReference<String> reason = new AtomicReference<>("x");
    refuseFor(reason);
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    ask("A", "DONE", "2h");
    awaitRefusals("“A" + WITH_PROPERTIES);
    Banner first = refusals().getFirst();
    reason.set(second);
    assertEquals("2:00", effortAskedFor("A", "DONE"));
    window.write("Effort", "1h");
    accept();
    HeadlessFx.waitUntil("again", () -> !refusals().isEmpty() && refusals().getFirst() != first);
    awaitRefusals("“A" + WITH_PROPERTIES);
    writeAnyway(refusals().getFirst());
    window.awaitFile(TASK_DONE);
    awaitRefusals();
  }

  /** A state that wants nothing is refused under another name of its operation. */
  @Test
  void ofTwoStatesThatWereRefusedTheLastOneIsOffered() {
    String input = "#+TODO: TODO HOLD | DONE\n* TODO A\n";
    refuseFor(new AtomicReference<>("x"));
    open(input, wanted("DONE", "Effort") + EFFORT);
    window.select("A");
    window.choose("State", "HOLD");
    awaitRefusals("“A”: change of state");
    ask("A", "DONE", "1h");
    awaitRefusals("“A" + WITH_PROPERTIES);
    window.choose("State", "HOLD");
    awaitRefusals("“A”: change of state");
    writeAnyway(refusals().getFirst());
    window.awaitFile(input.replace("TODO A", "HOLD A"));
    awaitRefusals();
  }

  @Test
  void aRefusedStateIsSettledByAnyLaterChangeOfItsEntry() {
    AtomicReference<String> reason = new AtomicReference<>("x");
    refuseFor(reason);
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    ask("A", "DONE", "1h");
    ask("B", "DONE", "2h");
    awaitRefusals("“B" + WITH_PROPERTIES, "“A" + WITH_PROPERTIES);
    reason.set("");
    ask("A", "DONE", "1h");
    window.awaitFile(TASK_DONE);
    awaitRefusals("“B" + WITH_PROPERTIES);
    HeadlessFx.waitUntil("shown", () -> window.keyword("A").equals("DONE"));
    window.select("B");
    window.run(CommandId.TOGGLE_ARCHIVE_TAG);
    awaitRefusals();
    assertTrue(files.read(window.file).startsWith(TASK_DONE.replace("* TODO B\n", "")));
  }

  @Test
  void theValuesOfARefusalStayWhenThoseOfAnotherEntryAreWritten() {
    refuseFor(new AtomicReference<>("x"));
    open(TASK, wanted("DONE", "Effort") + EFFORT);
    ask("A", "DONE", "1h");
    awaitRefusals("“A" + WITH_PROPERTIES);
    ask("B", "DONE", "2h");
    awaitRefusals("“B" + WITH_PROPERTIES, "“A" + WITH_PROPERTIES);
    writeAnyway(refusals().getLast());
    window.awaitFile(TASK_DONE);
    awaitRefusals("“B" + WITH_PROPERTIES);
    HeadlessFx.waitUntil("shown", () -> window.keyword("A").equals("DONE"));
    // What the sheet offers is what the banner would write.
    assertEquals("2:00", effortAskedFor("B", "DONE"));
    giveUp();
    awaitRefusals("“B" + WITH_PROPERTIES);
    writeAnyway(refusals().getFirst());
    window.awaitFile(
        TASK_DONE.replace("* TODO B\n", "* DONE B\n:PROPERTIES:\n:Effort:   2:00\n:END:\n"));
    awaitRefusals();
  }

  // --- Several entries ---------------------------------------------------------------

  // --- What it looks like ------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void snapshotsOfTheSheet(Language language) {
    messages = Messages.load(language);
    open(
        "#+TODO: TODO | BILLED(b@)\n* TODO Water the plants\nTwice a day.\n",
        wanted("BILLED", "Effort", "KIND", "Label", "DAY")
            + EFFORT
            + "[[property]]\nkey = \"KIND\"\nlabel = \"Kind\"\ntype = \"enum\"\n"
            + "values = [\"small\", \"large\"]\n"
            + "[[property]]\nkey = \"DAY\"\nlabel = \"Day\"\ntype = \"date\"\n");
    window.select("Water the plants");
    window.run(CommandId.MARK_DONE);
    RequirementsSheet sheet = awaitSheet();
    window.choose("Kind", "large");
    window.type("Effort", "soon");
    HeadlessFx.waitUntil(
        "lines", () -> added(sheet).stream().anyMatch(line -> line.contains("large")));
    HeadlessFx.awaitLayout(window.scene);
    Snapshots.save("requirements-" + language.name().toLowerCase(Locale.ROOT), window.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
  }
}
