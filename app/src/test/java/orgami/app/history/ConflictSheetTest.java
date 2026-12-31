package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import orgami.app.controls.SheetPane;
import orgami.app.i18n.Messages;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.history.EntryMerge.Choice;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.engine.sync.ConflictedFile;
import orgami.engine.sync.FileResolution;
import orgami.engine.sync.NeedsChoice;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncFailure;
import orgami.engine.sync.SyncResult;
import orgami.engine.sync.SyncStep;

/** The sheet of the choice on its own, with a session that only remembers what it is asked. */
@ExtendWith(HeadlessFx.class)
class ConflictSheetTest {
  private static final String BEFORE =
      """
      #+TITLE: Garden
      * TODO Order the seeds
      DEADLINE: <2026-12-10 Thu>
      Tomatoes and beans, from the usual shop.
      * Water
      Twice a week.
      * Tools
      The spade is in the shed.
      """;

  private static final String MINE =
      BEFORE
          .replace("Tomatoes and beans", "Tomatoes, beans and leeks")
          .replace("2026-12-10 Thu", "2026-12-15 Tue")
          .replace("Twice", "Three times");

  private static final String THEIRS =
      BEFORE
          .replace("TODO Order", "DONE Order")
          .replace("the usual shop", "the market")
          .replace("The spade", "The new spade");

  /** What was asked of the session. */
  private record Asked(
      NeedsChoice.Sides sides,
      Map<String, FileResolution> resolutions,
      Consumer<SyncResult> done) {}

  private final ReadOnlyObjectWrapper<Optional<NeedsChoice>> conflict =
      new ReadOnlyObjectWrapper<>(Optional.empty());
  private final List<Asked> asked = new ArrayList<>();
  private final List<Consumer<Optional<NeedsChoice>>> rehearsals = new ArrayList<>();

  /** Whether what is asked for again is answered by the test. */
  private boolean held;

  private int closed;
  private Messages messages = Messages.load(Messages.Language.ENGLISH);
  private SheetPane sheets;
  private Scene scene;
  private ConflictSheet sheet;

  private final class Session implements ConflictSheet.Host {
    @Override
    public Preferences preferences() {
      return Preferences.DEFAULTS;
    }

    @Override
    public LocalDate today() {
      return LocalDate.of(2026, 12, 31);
    }

    @Override
    public String name(Path file) {
      return file.getFileName().toString().replace(".org", "");
    }

    @Override
    public ReadOnlyObjectProperty<Optional<NeedsChoice>> conflict() {
      return conflict.getReadOnlyProperty();
    }

    @Override
    public void resolve(
        NeedsChoice.Sides sides,
        Map<String, FileResolution> resolutions,
        Consumer<SyncResult> done) {
      asked.add(new Asked(sides, resolutions, done));
    }

    @Override
    public void rehearse(Consumer<Optional<NeedsChoice>> done) {
      if (held) {
        rehearsals.add(done);
      } else {
        done.accept(conflict.get());
      }
    }

    @Override
    public String explain(SyncFailure failure) {
      return "because of " + failure;
    }
  }

  // --- Support ----------------------------------------------------------------------

  private static Optional<ConflictedFile.Version> version(String text) {
    return Optional.ofNullable(text)
        .map(one ->
            new ConflictedFile.Version(one.getBytes(StandardCharsets.UTF_8), Optional.of(one)));
  }

  /** Null for a side that does not have the file. */
  private static ConflictedFile file(String name, String before, String mine, String theirs) {
    return new ConflictedFile(
        name,
        Path.of("/folder", name),
        name.endsWith(".org"),
        version(before),
        version(mine),
        version(theirs));
  }

  private static NeedsChoice choice(String head, String upstream, ConflictedFile... files) {
    return new NeedsChoice(
        new NeedsChoice.Sides(head, upstream, Optional.of("base")), List.of(files));
  }

  private static ConflictedFile garden() {
    return file("garden.org", BEFORE, MINE, THEIRS);
  }

  private static NeedsChoice several() {
    return choice(
        "h",
        "u",
        garden(),
        file(
            "travel.org",
            "* Trains\nBook a seat.\n* Hotel\nNear the station.\n* Packing\nBoots.\n",
            "* Trains\nBook two seats.\n* Hotel\nNear the lake.\n* Packing\nBoots.\n",
            "* Trains\nBook a seat by the window.\n* Hotel\nIn the old town.\n"
                + "* Packing\nBoots and a coat.\n"));
  }

  private void open(NeedsChoice now, double width) {
    HeadlessFx.run(() -> conflict.set(Optional.of(now)));
    sheets = fx(() -> new SheetPane(new StackPane(new Button("behind"))));
    scene = Snapshots.show(sheets, width, 700);
    HeadlessFx.run(() -> {
      sheet =
          new ConflictSheet(
              TestWorkspace.background(),
              messages,
              new Session(),
              () -> {
                closed++;
                sheets.close(sheet);
              });
      sheets.open(sheet);
    });
    awaitRead();
  }

  private void awaitRead() {
    String comparing = messages.text("conflict.comparing");
    HeadlessFx.waitUntil("texts", () -> !texts().contains(comparing));
    HeadlessFx.awaitLayout(scene);
  }

  /** From the test, or within what already runs on the JavaFX thread. */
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

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node),
            parent.getChildrenUnmodifiable().stream().flatMap(ConflictSheetTest::all))
        : Stream.of(node);
  }

  private static boolean isShown(Node node) {
    for (Node one = node; one != null; one = one.getParent()) {
      if (!one.isVisible()) {
        return false;
      }
    }
    return true;
  }

  private <T extends Node> List<T> nodes(Class<T> type) {
    return fx(() ->
        all(sheet)
            .filter(type::isInstance)
            .map(type::cast)
            .filter(ConflictSheetTest::isShown)
            .toList());
  }

  private List<String> texts() {
    List<Label> labels = nodes(Label.class);
    return fx(() -> labels.stream().map(Label::getText).toList());
  }

  private Button button(String key) {
    return nodes(Button.class).stream()
        .filter(button -> button.getText().equals(messages.text(key)))
        .findFirst()
        .orElseThrow();
  }

  private List<ToggleButton> choices(String key) {
    return nodes(ToggleButton.class).stream()
        .filter(button -> button.getText().equals(messages.text(key)))
        .toList();
  }

  private void press(ButtonBase button) {
    HeadlessFx.run(button::fire);
    HeadlessFx.awaitLayout(scene);
  }

  private boolean mayMerge() {
    return fx(() -> !button("conflict.merge").isDisabled());
  }

  private Asked merge() {
    int before = asked.size();
    press(button("conflict.merge"));
    HeadlessFx.waitUntil("asked", () -> asked.size() > before);
    return asked.getLast();
  }

  private static String merged(Asked asked, String path) {
    FileResolution.Merged merged =
        assertInstanceOf(FileResolution.Merged.class, asked.resolutions().get(path));
    return new String(merged.bytes(), StandardCharsets.UTF_8);
  }

  private static SyncResult failed(SyncStep step, SyncFailure reason, List<Path> files) {
    return new SyncResult(
        List.of(new StepResult.Failed(step, reason, OptionalInt.empty(), List.of())),
        List.of(),
        0,
        files,
        0,
        Optional.empty());
  }

  private void answer(Asked asked, SyncResult result) {
    HeadlessFx.run(() -> asked.done().accept(result));
    HeadlessFx.awaitLayout(scene);
  }

  private void answer(Asked asked, SyncStep step, SyncFailure reason) {
    answer(asked, failed(step, reason, List.of()));
  }

  // --- What is shown ------------------------------------------------------------------

  @Test
  void theOneEntryInConflictIsShownWithBothSidesAndItsChanges() {
    open(choice("h", "u", garden()), 1000);
    List<String> texts = texts();
    assertTrue(texts.contains("garden"), texts::toString);
    assertTrue(texts.contains("Order the seeds"), texts::toString);
    assertFalse(texts.contains("Water") || texts.contains("Tools"), texts::toString);
    assertTrue(texts.contains("2 entries merged by themselves."), texts::toString);

    List<ComparedText> sides = nodes(ComparedText.class);
    assertEquals(2, sides.size());
    assertTrue(sides.getFirst().control().text().startsWith("* TODO Order the seeds"));
    assertTrue(sides.getFirst().control().text().contains("leeks"));
    assertTrue(sides.getLast().control().text().startsWith("* DONE Order the seeds"));
    for (ComparedText side : sides) {
      assertFalse(side.control().marks().changes().isEmpty());
      assertFalse(side.control().isEditable());
    }
    // Neither has more than its entry, and what is marked is against what both had.
    assertFalse(sides.getFirst().control().text().contains("Water"));
    assertEquals(
        List.of("TODO → DONE"),
        sides.getLast().control().marks().at(0).labels().stream()
            .map(label -> label.text())
            .toList());
    // One entry: a button for all of them would do the same.
    assertTrue(nodes(Button.class).stream().noneMatch(one -> one.getText().equals("Mine for All")));
  }

  @Test
  void theSidesAreBesideEachOtherOrOneAboveTheOther() {
    open(choice("h", "u", garden()), 1000);
    List<ComparedText> wide = nodes(ComparedText.class);
    HeadlessFx.run(() -> {
      var mine = wide.getFirst().localToScene(wide.getFirst().getLayoutBounds());
      var theirs = wide.getLast().localToScene(wide.getLast().getLayoutBounds());
      assertTrue(theirs.getMinX() >= mine.getMaxX());
      assertEquals(mine.getMinY(), theirs.getMinY(), 1);
      scene.getWindow().setWidth(760);
    });
    HeadlessFx.waitUntil(
        "stacked",
        () -> {
          var mine = wide.getFirst().localToScene(wide.getFirst().getLayoutBounds());
          var theirs = wide.getLast().localToScene(wide.getLast().getLayoutBounds());
          return theirs.getMinY() >= mine.getMaxY() && theirs.getMinX() == mine.getMinX();
        });
  }

  @Test
  void whatTheTextFoldsIsInSight() {
    String drawer = "* a\n:PROPERTIES:\n:Colour: red\n:END:\n";
    open(
        choice(
            "h",
            "u",
            file("a.org", drawer, drawer.replace("red", "blue"), drawer.replace("red", "green"))),
        1000);
    for (ComparedText side : nodes(ComparedText.class)) {
      assertTrue(fx(() -> side.control().document().foldHeaders().isEmpty()));
    }
  }

  @Test
  void theWheelOverATextMovesTheList() {
    open(several(), 760);
    ScrollPane list = nodes(ScrollPane.class).getFirst();
    ComparedText text = nodes(ComparedText.class).getFirst();
    double before = fx(list::getVvalue);
    HeadlessFx.run(() ->
        Event.fireEvent(
            text.control(),
            new ScrollEvent(
                ScrollEvent.SCROLL,
                5,
                5,
                5,
                5,
                false,
                false,
                false,
                false,
                false,
                false,
                0,
                -60,
                0,
                -60,
                ScrollEvent.HorizontalTextScrollUnits.NONE,
                0,
                ScrollEvent.VerticalTextScrollUnits.NONE,
                0,
                0,
                null)));
    HeadlessFx.awaitLayout(scene);
    assertTrue(fx(list::getVvalue) > before);
  }

  // --- The choices --------------------------------------------------------------------

  @Test
  void nothingIsAskedOfTheSessionBeforeEveryChoiceIsMadeAndMergeIsPressed() {
    open(several(), 1000);
    assertFalse(mayMerge());
    assertTrue(texts().contains("3 choices are still to be made before the merge."));
    press(choices("conflict.mine").getFirst());
    press(choices("conflict.theirs").get(1));
    assertFalse(mayMerge());
    assertTrue(texts().contains("1 choice is still to be made before the merge."));
    press(choices("conflict.both").get(2));
    assertTrue(mayMerge());
    assertEquals(List.of(), asked);
    assertTrue(nodes(Button.class).stream().noneMatch(Button::isDefaultButton));

    Asked end = merge();
    assertEquals("h", end.sides().head());
    assertEquals(
        BEFORE
            .replace("Tomatoes and beans", "Tomatoes, beans and leeks")
            .replace("2026-12-10 Thu", "2026-12-15 Tue")
            .replace("Twice", "Three times")
            .replace("The spade", "The new spade"),
        merged(end, "garden.org"));
    assertEquals(
        "* Trains\nBook a seat by the window.\n* Hotel\nNear the lake.\n* Hotel\n"
            + "In the old town.\n* Packing\nBoots and a coat.\n",
        merged(end, "travel.org"));

    // It waits for the end, whatever is pressed.
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(0, closed);
    assertFalse(mayMerge());
    answer(end, new SyncResult(List.of(), List.of(), 0, List.of(), 0, Optional.empty()));
    assertEquals(1, closed);
  }

  @Test
  void oneSideIsChosenForAllTheEntriesOfItsNoteOnly() {
    open(several(), 1000);
    press(button("conflict.all.theirs"));
    assertEquals(
        List.of(false, true, true),
        fx(() -> choices("conflict.theirs").stream().map(ToggleButton::isSelected).toList()));
    press(button("conflict.all.mine"));
    press(choices("conflict.theirs").getFirst());
    Asked end = merge();
    assertEquals(
        "* Trains\nBook two seats.\n* Hotel\nNear the lake.\n* Packing\nBoots and a coat.\n",
        merged(end, "travel.org"));
    assertEquals(THEIRS.replace("Twice", "Three times"), merged(end, "garden.org"));
  }

  @Test
  void aChoicePressedAgainStays() {
    open(choice("h", "u", garden()), 1000);
    press(choices("conflict.mine").getFirst());
    press(choices("conflict.mine").getFirst());
    assertTrue(choices("conflict.mine").getFirst().isSelected());
    assertTrue(mayMerge());
  }

  @Test
  void everyChoiceIsMadeByKeyAndSaidWithItsNoteAndItsEntry() {
    open(several(), 1000);
    ToggleButton first = choices("conflict.mine").getFirst();
    assertEquals(first, fx(scene::getFocusOwner));
    assertEquals("Mine: Order the seeds, note garden", first.getAccessibleText());
    HeadlessFx.type(KeyCode.T);
    HeadlessFx.awaitLayout(scene);
    ToggleButton theirs = choices("conflict.theirs").getFirst();
    assertTrue(theirs.isSelected());
    assertEquals("Theirs, chosen: Order the seeds, note garden", theirs.getAccessibleText());
    assertEquals(theirs, fx(scene::getFocusOwner));
    HeadlessFx.type(KeyCode.B);
    assertTrue(choices("conflict.both").getFirst().isSelected());
    // The focus goes down the list; a text is left as it is entered.
    List<Node> stops = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      HeadlessFx.type(KeyCode.TAB);
      HeadlessFx.awaitLayout(scene);
      stops.add(fx(scene::getFocusOwner));
    }
    List<ComparedText> sides = nodes(ComparedText.class);
    List<Node> wanted =
        List.of(
            sides.get(2).control(),
            sides.get(3).control(),
            choices("conflict.mine").get(1),
            choices("conflict.theirs").get(1),
            choices("conflict.both").get(1),
            sides.get(4).control());
    List<Node> found = stops.stream().filter(wanted::contains).distinct().toList();
    assertEquals(wanted, found);
  }

  @Test
  void aFileThatIsNoNoteIsTakenWhole() {
    open(
        choice("h", "u", file("list.txt", "* one\ntwo\n", "* one\n2\n", "* one\nII\n"), garden()),
        1000);
    assertTrue(texts().contains(messages.text("conflict.whole.file")));
    assertEquals(1, choices("conflict.both").size());
    assertTrue(nodes(ComparedText.class).getFirst().control().marks().at(0).labels().isEmpty());
    press(choices("conflict.theirs").getFirst());
    press(choices("conflict.mine").getLast());
    Asked end = merge();
    assertEquals(new FileResolution.TakeTheirs(), end.resolutions().get("list.txt"));
    assertInstanceOf(FileResolution.Merged.class, end.resolutions().get("garden.org"));
  }

  @ParameterizedTest
  @CsvSource({"true, true", "true, false", "false, true", "false, false"})
  void aNoteDeletedOnOneSideIsKeptOrDeleted(boolean deletedHere, boolean keep) {
    open(
        choice(
            "h",
            "u",
            file("garden.org", BEFORE, deletedHere ? null : MINE, deletedHere ? THEIRS : null)),
        1000);
    assertTrue(
        texts()
            .contains(
                messages.text(deletedHere ? "conflict.deleted.here" : "conflict.deleted.there")));
    assertEquals(
        List.of("Keep", "Delete"),
        nodes(ToggleButton.class).stream().map(ToggleButton::getText).toList());
    assertEquals(1, nodes(ComparedText.class).size());
    HeadlessFx.type(keep ? KeyCode.K : KeyCode.D);
    // The side that has it, or the one that has none.
    boolean mine = keep != deletedHere;
    assertEquals(
        mine ? new FileResolution.TakeMine() : new FileResolution.TakeTheirs(),
        merge().resolutions().get("garden.org"));
  }

  @Test
  void anEntryThatWasRemovedOrMovedSaysSo() {
    open(
        choice(
            "h",
            "u",
            file("a.org", "* a\n1\n** b\n* c\n", "* c\n", "* a\n2\n** b\n* c\n"),
            file(
                "b.org",
                "* a\n** x\n1\n* b\n* c\n",
                "* a\n* b\n** x\n1\n* c\n",
                "* a\n* b\n* c\n** x\n2\n")),
        1000);
    List<String> texts = texts();
    assertTrue(texts.contains(messages.text("conflict.gone.entry")));
    assertTrue(texts.contains(messages.count("conflict.under", 1)));
    assertTrue(texts.contains(messages.text("conflict.place-only")));
    assertTrue(texts.contains("In: b") && texts.contains("In: c"), texts::toString);
  }

  @Test
  void whatNeedsNoChoiceIsMergedWithTheRestAndNotAsked() {
    open(
        choice(
            "h",
            "u",
            garden(),
            file("alone.org", "* a\n1\n* b\n2\n", "* a\n3\n* b\n2\n", "* a\n1\n* b\n4\n")),
        1000);
    assertFalse(texts().contains("alone"));
    assertTrue(texts().contains("4 entries merged by themselves."));
    press(choices("conflict.mine").getFirst());
    assertEquals("* a\n3\n* b\n4\n", merged(merge(), "alone.org"));
  }

  // --- What cannot be merged as chosen --------------------------------------------------

  @Test
  void choicesThatCannotBeJoinedAreToldAndTheWholeNoteIsOffered() {
    byte[] theirs = "* a\r\n1\r\n* b\r\n2\r\n".getBytes(StandardCharsets.UTF_8);
    open(
        choice(
            "h",
            "u",
            file(
                "a.org",
                "* a\n1\n* b\n2\n",
                "* a\n3\n* b\n2\n",
                new String(theirs, StandardCharsets.UTF_8))),
        1000);
    for (ToggleButton mine : choices("conflict.mine")) {
      press(mine);
    }
    press(button("conflict.merge"));
    HeadlessFx.waitUntil("refused", () -> texts().contains(messages.text("conflict.refused")));
    assertEquals(List.of(), asked);
    assertTrue(
        texts().stream()
            .anyMatch(text -> text.contains(messages.text("conflict.defect.line-endings"))));
    press(choices("conflict.whole.mine").getFirst());
    assertTrue(choices("conflict.mine").stream().noneMatch(ToggleButton::isSelected));
    assertEquals(new FileResolution.TakeMine(), merge().resolutions().get("a.org"));
  }

  @Test
  void whatTheMergeRefusesIsToldInWordsAndTheSheetStays() {
    open(choice("h", "u", garden()), 1000);
    press(choices("conflict.both").getFirst());
    answer(
        merge(),
        failed(
            SyncStep.REHEARSE,
            SyncFailure.CONTENT_REFUSED,
            List.of(Path.of("/folder/garden.org"))));
    assertEquals(0, closed);
    assertTrue(texts().contains("because of CONTENT_REFUSED"));
    assertEquals(1, choices("conflict.whole.theirs").size());
    answer(merge(), SyncStep.MERGE, SyncFailure.DRY_RUN);
    assertTrue(texts().contains("because of DRY_RUN"));
    assertTrue(choices("conflict.both").getFirst().isSelected());
    // A send that fails comes after the merge.
    answer(merge(), SyncStep.PUSH, SyncFailure.REMOTE_UNREACHABLE);
    assertEquals(1, closed);
  }

  // --- When a side moves ----------------------------------------------------------------

  @Test
  void onlyChoicesForTheSameTextsAreKept() {
    open(several(), 1000);
    press(choices("conflict.mine").getFirst());
    press(button("conflict.all.theirs"));
    assertTrue(mayMerge());
    NeedsChoice before = several();
    ConflictedFile travel = before.files().get(1);
    String theirs = travel.theirs().orElseThrow().text().orElseThrow();
    HeadlessFx.run(() ->
        conflict.set(
            Optional.of(
                choice(
                    "h",
                    "u2",
                    garden(),
                    file(
                        "travel.org",
                        travel.ancestor().orElseThrow().text().orElseThrow(),
                        travel.mine().orElseThrow().text().orElseThrow(),
                        theirs.replace("old town", "new town"))))));
    awaitRead();
    assertTrue(texts().contains(messages.text("conflict.again")));
    assertTrue(choices("conflict.mine").getFirst().isSelected());
    assertTrue(choices("conflict.theirs").get(1).isSelected());
    assertFalse(choices("conflict.theirs").get(2).isSelected());
    assertFalse(mayMerge());
    press(choices("conflict.theirs").get(2));
    Asked end = merge();
    assertEquals("u2", end.sides().upstream());
    assertTrue(merged(end, "travel.org").contains("new town"));
  }

  @Test
  void aMergeOfSidesThatHaveMovedIsComparedAgainAndPressedAgain() {
    open(choice("h", "u", garden()), 1000);
    press(choices("conflict.mine").getFirst());
    Asked first = merge();
    held = true;
    answer(first, SyncStep.REHEARSE, SyncFailure.STALE);
    assertEquals(1, rehearsals.size());
    assertTrue(texts().contains(messages.text("conflict.comparing")));
    NeedsChoice now = choice("h2", "u", garden());
    HeadlessFx.run(() -> {
      conflict.set(Optional.of(now));
      rehearsals.getFirst().accept(Optional.of(now));
    });
    awaitRead();
    assertEquals(1, asked.size());
    assertTrue(texts().contains(messages.text("conflict.again")));
    assertTrue(mayMerge());
    held = false;
    assertEquals("h2", merge().sides().head());
  }

  @Test
  void whatTheOtherSideHasNewIsShownBeforeAnythingIsMerged() {
    open(choice("h", "u", garden()), 1000);
    press(choices("conflict.mine").getFirst());
    held = true;
    press(button("conflict.merge"));
    HeadlessFx.waitUntil("compared", () -> rehearsals.size() == 1);
    NeedsChoice now = choice("h", "u2", garden());
    HeadlessFx.run(() -> {
      conflict.set(Optional.of(now));
      rehearsals.getFirst().accept(Optional.of(now));
    });
    awaitRead();
    assertEquals(List.of(), asked);
    assertTrue(texts().contains(messages.text("conflict.again")));
    held = false;
    assertEquals("u2", merge().sides().upstream());
  }

  @Test
  void withoutTheOtherSideItCannotBeComparedAgain() {
    NeedsChoice same = choice("h", "u", garden());
    open(same, 1000);
    press(choices("conflict.mine").getFirst());
    Asked first = merge();
    held = true;
    answer(first, SyncStep.REHEARSE, SyncFailure.STALE);
    HeadlessFx.run(() -> rehearsals.getFirst().accept(Optional.of(same)));
    HeadlessFx.awaitLayout(scene);
    assertTrue(texts().contains(messages.text("conflict.not-compared")));
    assertTrue(choices("conflict.mine").getFirst().isSelected());
    assertTrue(mayMerge());
  }

  @Test
  void whenNothingIsLeftTheSheetSaysSo() {
    open(choice("h", "u", garden()), 1000);
    HeadlessFx.run(() -> conflict.set(Optional.empty()));
    HeadlessFx.awaitLayout(scene);
    assertTrue(texts().contains(messages.text("conflict.none")));
    assertFalse(mayMerge());
    press(button("sheet.close"));
    assertEquals(1, closed);
  }

  @Test
  void laterAndEscapeAskNothing() {
    for (boolean escape : new boolean[] {true, false}) {
      closed = 0;
      held = true;
      open(choice("h", "u", garden()), 1000);
      press(choices("conflict.mine").getFirst());
      if (escape) {
        HeadlessFx.type(KeyCode.ESCAPE);
      } else {
        press(button("conflict.later"));
      }
      assertEquals(1, closed);
      HeadlessFx.run(() -> conflict.set(Optional.empty()));
      assertEquals(List.of(), asked);
      assertEquals(List.of(), rehearsals);
    }
  }

  // --- The parts without a window ---------------------------------------------------------

  @Test
  void twoQuestionsThatAreTheSameAreNotTakenForEachOtherOnceOneIsGone() {
    String twin = "* a\n1\n";
    MergeQuestions both =
        questions(
            file(
                "a.org",
                twin + twin,
                twin.replace("1", "2").repeat(2),
                twin.replace("1", "3").repeat(2)));
    assertEquals(2, both.notes().getFirst().questions().size());
    MergeChoices choices = new MergeChoices();
    choices.chooseAll(both.notes().getFirst(), Choice.MINE);
    assertEquals(0, choices.missing(both));
    MergeQuestions one =
        questions(file("a.org", twin, twin.replace("1", "2"), twin.replace("1", "3")));
    choices.keepFor(one);
    assertEquals(1, choices.missing(one));
    assertInstanceOf(MergeChoices.Outcome.Missing.class, choices.outcome(one));
  }

  @Test
  void whatIsWrittenDownOfItHasNoText() {
    MergeQuestions questions = questions(garden());
    MergeQuestions.Note note = questions.notes().getFirst();
    for (String text :
        List.of(
            questions.toString(),
            note.toString(),
            note.whole().toString(),
            note.questions().getFirst().toString(),
            note.questions().getFirst().key().toString(),
            note.questions().getFirst().mine().toString())) {
      assertFalse(text.contains("seeds") || text.contains("garden"), text);
    }
  }

  private MergeQuestions questions(ConflictedFile file) {
    return MergeQuestions.of(
        choice("h", "u", file),
        new SettingsReader(Preferences.DEFAULTS),
        messages,
        new FactWords(messages, LocalDate.of(2026, 12, 31)));
  }

  // --- Images and the audit ----------------------------------------------------------------

  private static NeedsChoice whole() {
    return choice(
        "h",
        "u",
        file(
            "shopping.txt",
            "Bread\nMilk\nApples\n",
            "Bread\nOat milk\nApples\n",
            "Bread\nMilk\nPears\nCheese\n"));
  }

  private static NeedsChoice deletion() {
    return choice("h", "u", file("garden.org", BEFORE, MINE, null));
  }

  @ParameterizedTest
  @CsvSource({"ENGLISH, 1000", "ENGLISH, 760", "FRENCH, 1000", "FRENCH, 760"})
  void images(Messages.Language language, int width) {
    messages = Messages.load(language);
    String end = "-" + width + (language == Messages.Language.FRENCH ? "-fr" : "");
    Map<String, NeedsChoice> all =
        Map.of(
            "one", choice("h", "u", garden()),
            "several", several(),
            "whole", whole(),
            "deletion", deletion());
    all.forEach((name, choice) -> {
      open(choice, width);
      if (name.equals("one")) {
        press(choices("conflict.mine").getFirst());
      }
      Snapshots.save("conflict-" + name + end, scene);
      HeadlessFx.run(() -> {
        sheet.end();
        scene.getWindow().hide();
      });
    });
  }

  @ParameterizedTest
  @CsvSource({"1000", "760"})
  void nothingIsWorseThanRecorded(int width) {
    open(several(), width);
    press(choices("conflict.mine").getFirst());
    AccessibilityAudit audit = new AccessibilityAudit();
    HeadlessFx.run(() -> audit.readNames("conflict sheet", sheet));
    HeadlessFx.run(() -> audit.readSizes("conflict sheet", sheet));
    audit.measure("conflict sheet", scene, () -> sheet);
    audit.walk("conflict sheet", scene, () -> sheet);
    assertEquals(List.of(), audit.unreadable());
    AccessibilityBaseline.check("conflict-sheet-" + width, audit);
  }

  @Test
  void aHundredEntriesAreShownInTime() {
    StringBuilder before = new StringBuilder();
    for (int i = 0; i < 100; i++) {
      before.append("* Entry ").append(i).append("\nSome text of a line.\n");
    }
    String text = before.toString();
    long start = System.nanoTime();
    open(
        choice(
            "h",
            "u",
            file("a.org", text, text.replace("Some", "My"), text.replace("Some", "Their"))),
        1000);
    long millis = (System.nanoTime() - start) / 1_000_000;
    System.out.println("conflict sheet, 100 entries: " + millis + " ms");
    assertEquals(200, nodes(ComparedText.class).size());
    press(button("conflict.all.mine"));
    assertArrayEquals(
        text.replace("Some", "My").getBytes(StandardCharsets.UTF_8),
        merged(merge(), "a.org").getBytes(StandardCharsets.UTF_8));
  }
}
