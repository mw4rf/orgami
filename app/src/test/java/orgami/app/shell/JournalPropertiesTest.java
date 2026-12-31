package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Collectors;
import javafx.event.Event;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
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
import orgami.app.controls.PropertyEditor;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.JournalLevel;
import orgami.app.journal.JournalPage;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.journal.DayProperties;
import orgami.engine.journal.DayProperties.Change;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Situation;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.text.SourceText;

/** The properties of the day in the head of its note (plan/UI.md §3), down to the bytes. */
@ExtendWith(HeadlessFx.class)
class JournalPropertiesTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Invented. */
  private static final String NOTE =
      """
      :PROPERTIES:
      :Mood: good
      :Sleep: 7:30
      :END:
      #+title: 2026-12-02
      The ground was frozen this morning.
      * TODO Order the bulbs
      """;

  private static final String TREE =
      """
      * 2026
      ** 2026-12 December
      *** 2026-12-02 Wednesday
      :PROPERTIES:
      :Mood: good
      :END:
      Words of the day.
      """;

  private static final String DATETREE = "mode = \"datetree\"\ndatetree_file = \"tree.org\"\n";
  private static final String TEMPLATE = "template = [\"#+title: Day {yyyy}-{MM}-{dd}\", \"\"]\n";
  private static final String MOOD =
      property("Mood", "enum", "values = [\"good\", \"fair\", \"low\"]\n");
  private static final String SLEEP = property("Sleep", "duration", "");
  private static final String WEIGHT = property("Weight", "decimal", "");
  private static final String WEATHER = property("Weather", "text", "");
  private static final String FOUR = MOOD + SLEEP + WEIGHT + WEATHER;
  private static final String NAMES =
      "properties = [\"Mood\", \"Sleep\", \"Weight\", \"Weather\"]\n";

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Path note;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = new SettableClock("2026-12-02T09:40:00", ZoneOffset.UTC);
    note = files.write("days/2026-12-02.org", NOTE);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private static String property(String key, String type, String more) {
    return "[[property]]\nkey = \"" + key + "\"\ntype = \"" + type + "\"\n" + more + "\n";
  }

  private void open(String before, String notes, double width) {
    files.preferences(
        before
            + "[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + notes
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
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
              new FakeSystemCalendar(),
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, 760);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  private void open(String before, String notes) {
    open(before, notes, 1000);
  }

  private JournalPage page() {
    return workbench.journalView();
  }

  private void awaitPage() {
    HeadlessFx.waitUntil("page", () -> page().getScene() != null && page().isReady());
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.waitUntil("page", () -> page().isReady());
    HeadlessFx.awaitLayout(scene);
  }

  private void type(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void write(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .forEach(letter ->
                Event.fireEvent(
                    scene.getFocusOwner(),
                    new KeyEvent(
                        KeyEvent.KEY_TYPED,
                        Character.toString(letter),
                        Character.toString(letter),
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false))));
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void go(int days) {
    HeadlessFx.run(() -> page().days().requestFocus());
    for (int i = 0; i < Math.abs(days); i++) {
      type(days > 0 ? KeyCode.RIGHT : KeyCode.LEFT);
    }
    awaitPage();
  }

  private Path day(int number) {
    return files.root().resolve("days/2026-12-%02d.org".formatted(number));
  }

  private Parent line() {
    return (Parent) scene.lookup(".journal-properties");
  }

  /** The item of a property. */
  private Node item(String name) {
    return line().getChildrenUnmodifiable().stream()
        .filter(item ->
            item.lookup(".journal-property-name") instanceof Label label
                && label.getText().equals(name))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no property " + name));
  }

  private Labeled value(String name) {
    return (Labeled) item(name).lookup(".journal-property-value");
  }

  /** What the line says. */
  private String said() {
    return fx(() ->
        line().getChildrenUnmodifiable().stream()
            .map(item -> {
              String name = ((Label) item.lookup(".journal-property-name")).getText();
              Node value = item.lookup(".journal-property-value");
              return name + " " + (value == null ? "?" : ((Labeled) value).getText());
            })
            .collect(Collectors.joining(" | ")));
  }

  private void awaitSaid(String text) {
    HeadlessFx.waitUntil("says " + text, () -> said().equals(text));
    awaitPage();
    assertEquals(text, said());
  }

  private PropertyEditor editor() {
    return (PropertyEditor) line().lookup(".property-editor");
  }

  private void edit(String name) {
    HeadlessFx.click(scene, () -> value(name));
    HeadlessFx.waitUntil("editor", () -> editor() != null);
    HeadlessFx.awaitLayout(scene);
  }

  private void enter(String name, String text) {
    edit(name);
    HeadlessFx.run(() -> ((TextField) editor().lookup(".text-field")).setText(text));
    type(KeyCode.ENTER);
  }

  private void choose(String name, String text) {
    edit(name);
    HeadlessFx.run(() -> {
      MenuButton list = (MenuButton) editor().lookup(".choice-button");
      assertTrue(list.isShowing());
      MenuItem chosen =
          list.getItems().stream()
              .filter(one -> one.getText().equals(text))
              .findFirst()
              .orElseThrow();
      list.hide();
      chosen.fire();
    });
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitFile(Path file, String text) {
    HeadlessFx.waitUntil("written", () -> Files.exists(file) && files.read(file).equals(text));
    awaitPage();
  }

  /** What the engine makes of a change (M14-T06), which its tests compare with the oracle. */
  private String engine(LocalDate day, String name, Optional<String> value) {
    SessionState state = session.stateProperty().get();
    DayProperties properties =
        new DayProperties(
            state.preferences(),
            () -> "none",
            LocalDateTime.of(2026, 12, 2, 9, 40),
            DateNames.ENGLISH,
            state.content().index(),
            state.content().roots());
    Change change =
        (value.isPresent() ? properties.set(day, name, value.get()) : properties.remove(day, name))
            .orElseThrow();
    return switch (change) {
      case Change.OfFile(Path path, Operation operation) ->
          applied(
              operation,
              state.content().outline(path).orElseThrow().file(),
              OptionalInt.empty(),
              state);
      case Change.OfHeading(EntryInfo heading, Operation operation) ->
          applied(
              operation,
              heading.file(),
              OptionalInt.of(heading.file().document().allEntries().indexOf(heading.entry())),
              state);
      case Change.InNewFile(Path path, Operation operation) ->
          applied(
              operation,
              new SettingsReader(state.preferences()).read(path, SourceText.of("")),
              OptionalInt.empty(),
              state);
      case Change.Unneeded _, Change.Refused _ -> throw new AssertionError(change.toString());
    };
  }

  private static String applied(
      Operation operation, OrgFile file, OptionalInt entry, SessionState state) {
    Outcome outcome =
        operation.plan(
            new Situation(file, entry, state.preferences(), LocalDateTime.of(2026, 12, 2, 9, 40)));
    return assertInstanceOf(Outcome.Planned.class, outcome)
        .plan()
        .apply(file.document().source())
        .text()
        .text();
  }

  private Optional<String> refusal(CommandId id) {
    return fx(() -> window.commands().get(id).disabledReason());
  }

  private boolean isFocused(Node node) {
    return fx(() -> scene.getFocusOwner() == node);
  }

  private static String spoken(Node node) {
    return fx(() -> String.valueOf(node.queryAccessibleAttribute(AccessibleAttribute.TEXT)));
  }

  // --- The line ----------------------------------------------------------------------

  @Test
  void theLineHasEachNameWithItsValueOrADash() {
    open(FOUR, NAMES);
    assertEquals("Mood good | Sleep 7:30 | Weight — | Weather —", said());
    assertEquals("Mood, good", spoken(value("Mood")));
    assertEquals("Weight —, None", spoken(value("Weight")));
    go(1);
    assertEquals("Mood — | Sleep — | Weight — | Weather —", said());
    assertFalse(Files.exists(day(3)));
    HeadlessFx.run(() -> page().openEntry(taskOfTheNote()));
    awaitPage();
    assertFalse(fx(() -> EntryWindow.isInSight(line())));
  }

  private EntryInfo taskOfTheNote() {
    return session.stateProperty().get().content().outline(note).orElseThrow().entries().getFirst();
  }

  @Test
  void theNamesAreThoseOfThePreferences() {
    open(property("Mood", "text", "label = \"State of mind\"\n"), "properties = [\"Mood\"]\n");
    assertEquals("State of mind good", said());
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "mode = \"off\"\nproperties = [\"Mood\"]\n"})
  void nothingIsShownWithoutNamesOrNotes(String notes) {
    open(FOUR, notes);
    assertFalse(fx(() -> line().isVisible() || line().isManaged()));
    assertEquals(List.of(), fx(() -> List.copyOf(line().getChildrenUnmodifiable())));
    assertEquals(
        Optional.of(
            messages.text(notes.isEmpty() ? "palette.reason.no-day-properties" : "journal.off")),
        refusal(CommandId.EDIT_DAY_PROPERTIES));
  }

  @Test
  void aValueChangedOnDiskIsShownAfterTheRefresh() {
    open(FOUR, NAMES);
    files.write("days/2026-12-02.org", NOTE.replace("good", "low").replace("7:30", "6:15"));
    HeadlessFx.run(session::refresh);
    awaitSaid("Mood low | Sleep 6:15 | Weight — | Weather —");
  }

  /** What is typed stays, with a word on what the file has. */
  @Test
  void aDraftStaysWhenTheFileChanges() {
    open(FOUR, NAMES);
    edit("Sleep");
    write("9");
    files.write("days/2026-12-02.org", NOTE.replace("7:30", "6:15").replace("good", "low"));
    HeadlessFx.run(session::refresh);
    HeadlessFx.waitUntil("changed", () -> value("Mood").getText().equals("low"));
    String typed = fx(() -> ((TextField) editor().lookup(".text-field")).getText());
    assertTrue(typed.contains("9"), typed);
    type(KeyCode.ESCAPE);
    awaitSaid("Mood low | Sleep 6:15 | Weight — | Weather —");
    // What was given up is not written later either: the next write is another one.
    choose("Mood", "fair");
    awaitSaid("Mood fair | Sleep 6:15 | Weight — | Weather —");
    assertTrue(files.read(note).contains(":Sleep: 6:15\n"), files.read(note));
  }

  /** Whoever goes over several days never sees the values of one of them on another. */
  @Test
  void theValuesOfADayThatIsNotWantedAnyMoreAreDropped() {
    open(FOUR, NAMES);
    go(1);
    go(-1);
    assertEquals("Mood good | Sleep 7:30 | Weight — | Weather —", said());
    go(1);
    assertEquals("Mood — | Sleep — | Weight — | Weather —", said());
  }

  // --- The editors -------------------------------------------------------------------

  @Test
  void theEditorsAreThoseOfTheInspector() {
    open(FOUR, NAMES);
    for (String name : List.of("Mood", "Sleep", "Weight", "Weather")) {
      edit(name);
      assertEquals(PropertyEditor.class, editor().getClass());
      assertTrue(isFocusInEditor(), name);
      assertEquals(!name.equals("Mood"), fx(() -> editor().isField()), name);
      if (name.equals("Mood")) {
        // The list is open: closing it is enough.
        HeadlessFx.run(() -> ((MenuButton) editor().lookup(".choice-button")).hide());
        HeadlessFx.waitUntil("closed", () -> editor() == null);
      } else {
        type(KeyCode.ESCAPE);
      }
      assertNull(editor());
      assertTrue(isFocused(value(name)), name);
    }
    assertEquals(NOTE, files.read(note));
  }

  private boolean isFocusInEditor() {
    return fx(() -> editor().isFocusWithin());
  }

  @Test
  void aValueThatDoesNotMatchItsTypeIsNotWritten() {
    open(FOUR, NAMES);
    enter("Weight", "heavy");
    assertTrue(fx(() -> editor().isWrong()));
    Node why = editor().lookup(".field-problem");
    assertTrue(
        fx(() ->
            why.localToScene(why.getLayoutBounds()).getMaxY()
                <= line().localToScene(line().getLayoutBounds()).getMaxY() + 0.5),
        "it has its room");
    assertEquals(NOTE, files.read(note));
    type(KeyCode.ESCAPE);
    assertEquals("Mood good | Sleep 7:30 | Weight — | Weather —", said());
  }

  @Test
  void whatIsReadOnlyAndAUuidHaveNoEditor() {
    open(
        property("Mood", "text", "read_only = true\n") + property("Key", "uuid", "") + SLEEP,
        "properties = [\"Mood\", \"Key\", \"Sleep\"]\n");
    assertEquals("Mood good | Key — | Sleep 7:30", said());
    for (String name : List.of("Mood", "Key")) {
      assertInstanceOf(Label.class, value(name));
      assertFalse(fx(() -> value(name).isFocusTraversable()));
      HeadlessFx.click(scene, () -> value(name));
      HeadlessFx.awaitLayout(scene);
      assertNull(editor());
    }
    run(CommandId.EDIT_DAY_PROPERTIES);
    assertTrue(isFocused(value("Sleep")));
  }

  @Test
  void theCommandIsRefusedIfNoValueCanBeChanged() {
    open(property("Mood", "text", "read_only = true\n"), "properties = [\"Mood\"]\n");
    assertEquals(
        Optional.of(messages.text("palette.reason.fixed-day-properties")),
        refusal(CommandId.EDIT_DAY_PROPERTIES));
  }

  @Test
  void aDryRunOffersNoEditor() {
    open("[safety]\ndry_run = true\n" + FOUR, NAMES);
    String reason = messages.text("write.blocked.dry-run");
    assertTrue(fx(() -> value("Mood").isDisabled()));
    assertEquals(reason, fx(() -> value("Mood").getAccessibleHelp()));
    assertEquals(Optional.of(reason), refusal(CommandId.EDIT_DAY_PROPERTIES));
  }

  @Test
  void aFileThatCannotBeWrittenOffersNoEditor() {
    assertTrue(note.toFile().setWritable(false));
    try {
      open(FOUR, NAMES);
      assertTrue(fx(() -> value("Mood").isDisabled()));
      assertEquals(
          refusal(CommandId.EDIT_DAY_PROPERTIES),
          Optional.of(fx(() -> value("Mood").getAccessibleHelp())));
      go(1);
      assertFalse(fx(() -> value("Mood").isDisabled()));
    } finally {
      assertTrue(note.toFile().setWritable(true));
    }
  }

  // --- The bytes ---------------------------------------------------------------------

  @Test
  void aValueOfADayWithoutANoteCreatesTheNoteInOneStep() {
    open(FOUR, NAMES + TEMPLATE);
    go(1);
    String expected = engine(TODAY.plusDays(1), "Mood", Optional.of("fair"));
    choose("Mood", "fair");
    awaitFile(day(3), expected);
    assertEquals(":PROPERTIES:\n:Mood:     fair\n:END:\n#+title: Day 2026-12-03\n\n", expected);
    awaitSaid("Mood fair | Sleep — | Weight — | Weather —");
    assertTrue(isFocused(value("Mood")));
    // One step, which is that of the note: orgami deletes no file (plan/SAFETY.md §8).
    run(CommandId.UNDO);
    HeadlessFx.waitUntil("one step", () -> window.commands().get(CommandId.UNDO).disabled().get());
    assertEquals(expected, files.read(day(3)));
  }

  @Test
  void aValueIsChangedAndRemovedInTheDrawerOfTheFile() {
    open(FOUR, NAMES);
    String longer = engine(TODAY, "Sleep", Optional.of("8:00"));
    enter("Sleep", "8h");
    awaitFile(note, longer);
    awaitSaid("Mood good | Sleep 8:00 | Weight — | Weather —");
    String weather = engine(TODAY, "Weather", Optional.of("Frost, then sun"));
    enter("Weather", "Frost, then sun");
    awaitFile(note, weather);
    awaitSaid("Mood good | Sleep 8:00 | Weight — | Weather Frost, then sun");
    String without = engine(TODAY, "Sleep", Optional.empty());
    enter("Sleep", "");
    awaitFile(note, without);
    awaitSaid("Mood good | Sleep — | Weight — | Weather Frost, then sun");
    for (String before : List.of(weather, longer, NOTE)) {
      run(CommandId.UNDO);
      awaitFile(note, before);
    }
    awaitSaid("Mood good | Sleep 7:30 | Weight — | Weather —");
  }

  @Test
  void aValueThatIsChosenIsRemovedInItsList() {
    open(FOUR, NAMES);
    String expected = engine(TODAY, "Mood", Optional.empty());
    choose("Mood", messages.text("inspector.none"));
    awaitFile(note, expected);
    awaitSaid("Mood — | Sleep 7:30 | Weight — | Weather —");
  }

  @Test
  void theDaysOfADateTreeHaveThemUnderTheirHeadings() {
    Path tree = files.write("tree.org", TREE);
    open(FOUR, NAMES + DATETREE);
    assertEquals("Mood good | Sleep — | Weight — | Weather —", said());
    String changed = engine(TODAY, "Sleep", Optional.of("7:00"));
    enter("Sleep", "7:00");
    awaitFile(tree, changed);
    String removed = engine(TODAY, "Mood", Optional.empty());
    choose("Mood", messages.text("inspector.none"));
    awaitFile(tree, removed);
    go(1);
    String added = engine(TODAY.plusDays(1), "Weight", Optional.of("71.5"));
    enter("Weight", "71.5");
    awaitFile(tree, added);
    assertTrue(
        added.endsWith("*** 2026-12-03 Thursday\n:PROPERTIES:\n:Weight:   71.5\n:END:\n"), added);
    awaitSaid("Mood — | Sleep — | Weight 71.5 | Weather —");
    run(CommandId.UNDO);
    awaitFile(tree, removed);
  }

  /** The second one is planned once the first one has made the note. */
  @Test
  void twoValuesInARowAreBothWritten() {
    open(FOUR, NAMES + TEMPLATE);
    go(1);
    enter("Sleep", "7:00");
    enter("Weight", "70");
    HeadlessFx.waitUntil(
        "both", () -> Files.exists(day(3)) && files.read(day(3)).contains(":Weight:"));
    assertEquals(
        ":PROPERTIES:\n:Sleep: 7:00\n:Weight: 70\n:END:\n#+title: Day 2026-12-03\n\n",
        files.read(day(3)).replaceAll(":(\\w+): +", ":$1: "));
    awaitSaid("Mood — | Sleep 7:00 | Weight 70 | Weather —");
  }

  @Test
  void aRefusedValueSaysWhyAndChangesNothing() {
    open(FOUR, NAMES + "template = [\"* Morning\"]\n");
    go(1);
    enter("Sleep", "7:00");
    String why = messages.text("operation.no-text-before-headlines");
    HeadlessFx.waitUntil(
        "said",
        () -> window.banners().banners().stream().anyMatch(banner -> banner.title().equals(why)));
    assertFalse(Files.exists(day(3)));
    awaitSaid("Mood — | Sleep — | Weight — | Weather —");
  }

  /** The text is saved and left before the editor of the value is there. */
  @Test
  void whatIsTypedInTheNoteIsNotLost() {
    open(FOUR, NAMES);
    HeadlessFx.run(page().pane()::focusPage);
    run(CommandId.OPEN_IN_EDITOR);
    HeadlessFx.waitUntil(
        "keyboard", () -> fx(() -> workbench.notes().editor().focusedProperty().get()));
    write("Seeds too.");
    enter("Sleep", "8:00");
    HeadlessFx.waitUntil("written", () -> files.read(note).contains("8:00"));
    awaitPage();
    assertTrue(files.read(note).contains("Seeds too."));
    assertFalse(fx(() -> workbench.notes().isOpen()));
  }

  /** A pale page that is written becomes the note first, which then gets the value. */
  @Test
  void whatIsTypedOnAPalePageIsNotLost() {
    open(FOUR, NAMES + TEMPLATE);
    go(1);
    HeadlessFx.waitUntil("draft", () -> page().pane().isDraft() && page().isReady());
    HeadlessFx.run(page().pane()::focusPage);
    write("Rain");
    HeadlessFx.waitUntil("editor", () -> workbench.notes().isOpen());
    enter("Sleep", "8:00");
    HeadlessFx.waitUntil(
        "written", () -> Files.exists(day(3)) && files.read(day(3)).contains("8:00"));
    assertTrue(files.read(day(3)).contains("Rain"));
  }

  /** The value is for the day on which it was typed. */
  @Test
  void aValueThatIsLeftForAnotherDayIsWrittenForItsOwn() {
    open(FOUR, NAMES);
    edit("Sleep");
    HeadlessFx.run(() -> ((TextField) editor().lookup(".text-field")).setText("5:00"));
    run(CommandId.GO_FORWARD);
    HeadlessFx.waitUntil("written", () -> files.read(note).contains("5:00"));
    assertFalse(Files.exists(day(9)));
    HeadlessFx.waitUntil("next week", () -> said().startsWith("Mood — | Sleep —"));
  }

  // --- The keyboard ------------------------------------------------------------------

  @Test
  void eachValueIsOneStopAfterTheHeadAndBeforeTheText() {
    open(FOUR, NAMES);
    run(CommandId.EDIT_DAY_PROPERTIES);
    for (String name : List.of("Mood", "Sleep", "Weight", "Weather")) {
      assertTrue(isFocused(value(name)), name);
      type(KeyCode.TAB);
    }
    assertTrue(fx(() -> page().pane().isFocusWithin()));
    run(CommandId.EDIT_DAY_PROPERTIES);
    HeadlessFx.run(() -> scene.lookup(".journal-note-menu").requestFocus());
    type(KeyCode.TAB);
    assertTrue(isFocused(value("Mood")));
  }

  @Test
  void aValueIsChangedWithTheKeyboardOnly() {
    open(FOUR, NAMES);
    run(CommandId.EDIT_DAY_PROPERTIES);
    type(KeyCode.TAB, KeyCode.TAB, KeyCode.ENTER);
    write("71.5");
    String expected = engine(TODAY, "Weight", Optional.of("71.5"));
    type(KeyCode.ENTER);
    awaitFile(note, expected);
    assertTrue(isFocused(value("Weight")));
    type(KeyCode.SPACE);
    assertTrue(fx(() -> editor() != null));
    write("9");
    type(KeyCode.ESCAPE);
    assertTrue(isFocused(value("Weight")));
    assertEquals(expected, files.read(note));
    // Enter on a value that is as it was only closes the editor.
    type(KeyCode.ENTER, KeyCode.ENTER);
    assertNull(editor());
    // Tab commits as in the inspector, and goes on.
    run(CommandId.EDIT_DAY_PROPERTIES);
    type(KeyCode.TAB, KeyCode.ENTER);
    write("6:00");
    type(KeyCode.TAB);
    assertNull(editor());
    assertTrue(isFocused(value("Weight")));
    HeadlessFx.waitUntil("written", () -> files.read(note).contains("6:00"));
    awaitSaid("Mood good | Sleep 6:00 | Weight 71.5 | Weather —");
    assertTrue(isFocused(value("Weight")));
  }

  @Test
  void theCommandComesBackFromThePageOfAnEntry() {
    open(FOUR, NAMES);
    HeadlessFx.run(() -> page().openEntry(taskOfTheNote()));
    awaitPage();
    run(CommandId.EDIT_DAY_PROPERTIES);
    HeadlessFx.waitUntil("first value", () -> isFocused(value("Mood")));
    assertFalse(fx(() -> page().isEntryOpen()));
  }

  @Test
  void theCommandIsForThePageOfOneDay() {
    open(FOUR, NAMES);
    assertEquals(Optional.empty(), refusal(CommandId.EDIT_DAY_PROPERTIES));
    run(CommandId.SHOW_JOURNAL_ALL);
    HeadlessFx.waitUntil("all", () -> page().level() == JournalLevel.ALL && page().isReady());
    assertEquals(
        Optional.of(messages.text("palette.reason.no-one-day")),
        refusal(CommandId.EDIT_DAY_PROPERTIES));
    run(CommandId.SHOW_AGENDA);
    assertEquals(
        Optional.of(messages.text("palette.reason.no-journal")),
        refusal(CommandId.EDIT_DAY_PROPERTIES));
  }

  @Test
  void theLineHasItsNamesItsKeysAndItsContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open(FOUR, NAMES);
    audit("properties of a day", audit);
    run(CommandId.EDIT_DAY_PROPERTIES);
    type(KeyCode.TAB, KeyCode.ENTER);
    assertTrue(isFocusInEditor());
    HeadlessFx.run(() -> {
      audit.readNames("a property being changed", scene.getRoot());
      audit.readSizes("a property being changed", scene.getRoot());
    });
    audit.measure("a property being changed", scene, scene::getRoot);
    AccessibilityBaseline.check("journal-properties", audit);
  }

  private void audit(String name, AccessibilityAudit audit) {
    HeadlessFx.run(() -> {
      audit.readNames(name, scene.getRoot());
      audit.readSizes(name, scene.getRoot());
    });
    audit.measure(name, scene, scene::getRoot);
    audit.walk(name, scene, scene::getRoot);
  }

  // --- The width ---------------------------------------------------------------------

  private static final String LONG_NAMES =
      "properties = [\"Mood\", \"Sleep\", \"Weight\", \"Weather\", \"Reading\", \"Walk\","
          + " \"Place\", \"Page\"]\n";

  private static String many(Language language) {
    boolean french = language == Language.FRENCH;
    return FOUR.replace("key = \"Mood\"", "key = \"Mood\"" + label(french, "Humeur"))
            .replace("key = \"Sleep\"", "key = \"Sleep\"" + label(french, "Sommeil"))
            .replace("key = \"Weight\"", "key = \"Weight\"" + label(french, "Poids"))
            .replace("key = \"Weather\"", "key = \"Weather\"" + label(french, "Temps"))
        + property("Reading", "integer", french ? "label = \"Pages lues\"\n" : "")
        + property("Walk", "duration", french ? "label = \"Marche\"\n" : "")
        + property("Place", "text", french ? "label = \"Lieu\"\n" : "")
        + property("Page", "url", french ? "label = \"Adresse\"\n" : "");
  }

  private static String label(boolean french, String label) {
    return french ? "\nlabel = \"" + label + "\"" : "";
  }

  private static String values(Language language) {
    return NOTE.replace(
        ":END:\n",
        (language == Language.FRENCH
                ? ":Weather: Gelée blanche au lever du jour, puis un long soleil d’hiver jusqu’au"
                    + " soir et du vent du nord\n:Place: La maison au bord du lac\n"
                : ":Weather: Hoar frost at dawn, then a long winter sun until the evening and a"
                    + " wind from the north\n:Place: The house by the lake\n")
            + ":Weight: 71.5\n:Reading: 42\n:Walk: 1:10\n"
            + ":Page: https://example.org/weather/2026/december/2/the-house-by-the-lake"
            + "/hourly-forecast-of-the-north-shore\n:END:\n");
  }

  @ParameterizedTest
  @EnumSource(
      value = Language.class,
      names = {"ENGLISH", "FRENCH"})
  void theLineWrapsWithoutCuttingAValue(Language language) {
    messages = Messages.load(language);
    files.write("days/2026-12-02.org", values(language));
    open(many(language), LONG_NAMES, 760);
    HeadlessFx.run(() -> {
      var bounds = line().localToScene(line().getLayoutBounds());
      double lines = 0;
      for (Node item : line().getChildrenUnmodifiable()) {
        var place = item.localToScene(item.getLayoutBounds());
        assertTrue(place.getMaxX() <= bounds.getMaxX() + 0.5, () -> spoken(item) + " is too wide");
        assertTrue(place.getMaxY() <= bounds.getMaxY() + 0.5, "a line is under the head");
        lines = Math.max(lines, item.getLayoutY());
        for (String style : List.of(".journal-property-name", ".journal-property-value")) {
          Labeled words = (Labeled) item.lookup(style);
          Text drawn = (Text) words.lookup(".text");
          assertEquals(
              words.getText().replaceAll("\\s", ""), drawn.getText().replaceAll("\\s", ""));
          assertTrue(drawn.getLayoutBounds().getHeight() <= words.getHeight() + 1);
          assertTrue(drawn.getLayoutBounds().getWidth() <= words.getWidth() + 1);
        }
      }
      assertTrue(lines > 0, "it wraps");
      var text = page().pane().localToScene(page().pane().getLayoutBounds());
      assertTrue(bounds.getMaxY() <= text.getMinY() + 0.5, "the text is under the line");
    });
  }

  // --- To be looked at ---------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH", "760, FRENCH"})
  void images(int width, Language language) {
    messages = Messages.load(language);
    String name = "-" + width + "-" + language.name().toLowerCase(Locale.ROOT);
    boolean french = language == Language.FRENCH;
    files.write(
        "days/2026-12-02.org",
        NOTE.replace(
            ":END:\n",
            ":Weight: 71.5\n:Weather: "
                + (french ? "Gel, puis soleil" : "Frost, then sun")
                + "\n:END:\n"));
    open(many(language), NAMES + TEMPLATE, width);
    Snapshots.save("journal-properties-values" + name, scene);
    String sleep = french ? "Sommeil" : "Sleep";
    edit(sleep);
    Snapshots.save("journal-properties-edited" + name, scene);
    HeadlessFx.run(() -> ((TextField) editor().lookup(".text-field")).setText("soon"));
    type(KeyCode.ENTER);
    Snapshots.save("journal-properties-wrong" + name, scene);
    type(KeyCode.ESCAPE);
    assertInstanceOf(Button.class, value(sleep));
    edit(french ? "Humeur" : "Mood");
    Snapshots.save("journal-properties-choice" + name, scene);
    HeadlessFx.run(() -> ((MenuButton) editor().lookup(".choice-button")).hide());
    HeadlessFx.waitUntil("closed", () -> editor() == null);
    go(1);
    Snapshots.save("journal-properties-empty" + name, scene);
    HeadlessFx.run(window.stage()::hide);
    files.write("days/2026-12-02.org", values(language));
    open(many(language), LONG_NAMES, width);
    Snapshots.save("journal-properties-long" + name, scene);
  }
}
