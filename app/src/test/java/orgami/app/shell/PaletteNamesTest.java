package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.PaletteItem;
import orgami.app.command.PaletteItem.Kind;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.KeptPlaces;
import orgami.app.model.WorkspaceNames;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;

/** The files and the entries in the command palette, by the keyboard alone (plan/UI.md §4). */
@ExtendWith(HeadlessFx.class)
class PaletteNamesTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private Messages messages = Messages.load(Language.ENGLISH);
  private EntryWindow at;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    if (at != null) {
      HeadlessFx.run(at.window.stage()::close);
    }
    files.close();
  }

  private void open(String text) {
    open(text, "");
  }

  private void open(String text, String settings) {
    at = EntryWindow.of(files, messages, text, settings);
  }

  @SuppressWarnings("unchecked")
  private ListView<PaletteItem> list() {
    return (ListView<PaletteItem>) at.scene.lookup(".palette-list");
  }

  private boolean isOpen() {
    return EntryWindow.fx(() -> at.scene.lookup(".palette") != null);
  }

  private List<PaletteItem> lines() {
    return EntryWindow.fx(() -> List.copyOf(list().getItems()));
  }

  private List<String> names(Kind kind) {
    return lines().stream().filter(item -> item.kind() == kind).map(PaletteItem::title).toList();
  }

  private String selected() {
    return EntryWindow.fx(() -> list().getSelectionModel().getSelectedItem().title());
  }

  /** What a screen reader hears of the line chosen. */
  private String spoken() {
    return EntryWindow.fx(
        () -> ((TextField) at.scene.lookup(".palette-field")).getAccessibleHelp());
  }

  /** Opens the palette if it is not, and types in place of what is there. */
  private void look(String text) {
    if (!isOpen()) {
      HeadlessFx.typeShortcut(KeyCode.K);
      HeadlessFx.awaitLayout(at.scene);
    }
    HeadlessFx.run(() -> ((TextField) at.scene.lookup(".palette-field")).setText(text));
    awaitNames();
  }

  private void awaitNames() {
    HeadlessFx.waitUntil("names", () -> !at.window.palette().isSearching());
    HeadlessFx.awaitLayout(at.scene);
  }

  private void enter() {
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.awaitLayout(at.scene);
  }

  private void awaitEntry(String title) {
    HeadlessFx.waitUntil(
        "entry",
        () ->
            at.workbench.selectedEntriesProperty().get().stream()
                .map(entry -> entry.title())
                .toList()
                .equals(List.of(title)));
  }

  private Path shownFile() {
    return EntryWindow.fx(() ->
        at.window.shownProperty().get().orElseThrow() instanceof WindowState.ShownFile(Path path)
            ? path
            : null);
  }

  // --- What is found -------------------------------------------------------------

  @ParameterizedTest
  @EnumSource
  void eachKindIsFoundInItsOrderAndNamed(Language language) {
    messages = Messages.load(language);
    files.write("notes/undo-log.org", "#+title: Undone things\n* Alpha\n");
    open(
        "* Garden\n** Undo the [[https://example.org][knot]]\n",
        "[ui]\nfont_scale = 1.3\n[[view]]\nname = \"Undo list\"\n[[view.block]]\nquery = \"done\"\n");
    String undo = messages.text(CommandId.UNDO.messageKey());
    look("undo");
    if (language == Language.ENGLISH) {
      assertEquals(undo, selected());
    } else {
      // Actions that only have the letters in order are listed, and do not take the Enter key.
      assertEquals(messages.text("palette.view", "Undo list"), selected());
    }
    assertEquals(List.of(messages.text("palette.view", "Undo list")), names(Kind.VIEW));
    assertEquals(List.of("Undone things"), names(Kind.FILE));
    assertEquals(List.of("Undo the knot"), names(Kind.ENTRY));
    assertEquals(
        lines().stream().map(PaletteItem::kind).sorted().toList(),
        lines().stream().map(PaletteItem::kind).toList());
    Snapshots.save("palette-names-" + language.name().toLowerCase(Locale.ROOT), at.scene);

    // By the name of the file, which its title hides.
    look("undo log");
    assertEquals(List.of("Undone things"), names(Kind.FILE));
    assertEquals(
        "Undone things, "
            + messages.text("palette.kind.file")
            + ", "
            + TestWorkspace.shown("notes/undo-log.org"),
        spoken());
    look("the knot");
    assertEquals(
        "Undo the knot, " + messages.text("palette.kind.entry") + ", a.org › Garden", spoken());
    look("zzzz");
    assertEquals(List.of(), lines());
    assertTrue(at.says(messages.text("palette.none")));
  }

  @Test
  void entriesAreFoundFromTwoLettersWithoutAccentsOrCaseAndTheBestFirst() {
    open("* Wet été\n* L’Été indien\n* Reste tel\n* ete\n* Eine tolle Idee\n* Hiver\n");
    look("e");
    assertEquals(List.of(), names(Kind.ENTRY));
    look("ETE");
    assertEquals(
        List.of("ete", "Wet été", "L’Été indien", "Eine tolle Idee", "Reste tel").stream()
            .sorted()
            .toList(),
        names(Kind.ENTRY).stream().sorted().toList());
    assertEquals(List.of("ete", "Wet été", "L’Été indien"), names(Kind.ENTRY).subList(0, 3));
    look("…");
    assertEquals(List.of(), names(Kind.ENTRY));
    assertEquals(List.of(), names(Kind.FILE));
  }

  @Test
  void thereAreTwentyOfAKindAndTheNumberOfTheOthers() {
    for (int i = 0; i < 21; i++) {
      files.write("room-" + i + ".org", "text\n");
    }
    open(numbered(25, "* Room %d\n"));
    look("room");
    assertEquals(21, names(Kind.FILE).size());
    assertEquals("and 1 more file", names(Kind.FILE).getLast());
    assertEquals(21, names(Kind.ENTRY).size());
    assertEquals("and 5 more entries", names(Kind.ENTRY).getLast());
    assertEquals("Room 1", names(Kind.ENTRY).getFirst());

    // That line can be reached and heard, and leads nowhere.
    for (int i = 0; i < 6; i++) {
      HeadlessFx.type(KeyCode.PAGE_DOWN);
    }
    assertEquals("and 5 more entries", selected());
    assertEquals("and 5 more entries", spoken());
    enter();
    assertTrue(isOpen());
    look("room 24");
    assertEquals("Room 24", names(Kind.ENTRY).getFirst());
  }

  @Test
  void whatIsArchivedIsLeftOutAsFromTheSearch() {
    Path archive = files.write("plum.org_archive", "* Plum archived in a file\n");
    files.write("plum-old.org", "#+FILETAGS: :ARCHIVE:\n* Plum in an archived file\n");
    files.write("aside/plum-note.org", "* Plum aside\n");
    open(
        "* Plum\n* Plum stored :ARCHIVE:\n** Plum below\n* COMMENT Plum commented\n",
        "[[workspace.area]]\nname = \"Aside\"\npaths = [\"aside/**\"]\nagenda = false\n");
    // The workspace knows the archive file: it is left out, not missing.
    assertTrue(at.session.stateProperty().get().content().isArchive(archive));
    look("plum");
    assertEquals(List.of("Plum"), names(Kind.ENTRY));
    // A file that is in no list can be gone to all the same.
    assertEquals(List.of("plum-note.org"), names(Kind.FILE));
    HeadlessFx.type(KeyCode.ESCAPE);

    HeadlessFx.run(() -> at.window.searchField().setText("plum"));
    HeadlessFx.waitUntil(
        "found", () -> at.workbench.search().list().listProperty().get().rows() == 1);
  }

  // --- Where it leads ------------------------------------------------------------

  @Test
  void aFileOpensItsOutlineAndAnEntryIsSelectedInIt() {
    files.write("oak.org", "#+title: The oak\n* Root\n** Acorn\n");
    open("* Task\n");
    look("the oak");
    enter();
    assertFalse(isOpen());
    assertEquals(files.root().resolve("oak.org"), shownFile());

    look("task");
    // The actions come first: the user goes down to the entry.
    while (!selected().equals("Task")) {
      HeadlessFx.type(KeyCode.DOWN);
    }
    enter();
    awaitEntry("Task");
    assertEquals(at.file, shownFile());
    assertTrue(EntryWindow.fx(() -> at.workbench.outline().outline().list().isFocused()));

    look("acorn");
    enter();
    awaitEntry("Acorn");
  }

  /** Nothing else runs in the place of what is not found yet. */
  @Test
  void enterBeforeTheNamesAreThereWaitsForThem() {
    open("* Task\n* Zebra\n* Zinnia\n");
    look("zeb");
    HeadlessFx.run(() -> {
      ((TextField) at.scene.lookup(".palette-field")).setText("zinn");
      // The line in sight is still the one of the text before.
      assertEquals("Zebra", list().getSelectionModel().getSelectedItem().title());
      Event.fireEvent(
          at.scene.getFocusOwner(),
          new KeyEvent(KeyEvent.KEY_PRESSED, "\r", "", KeyCode.ENTER, false, false, false, false));
      assertTrue(at.window.palette().isOpen());
    });
    awaitEntry("Zinnia");
    assertFalse(isOpen());
  }

  @Test
  void anEntryThatHasChangedIsFollowedAndOneThatIsGoneIsSaid() {
    open("* First\n* Second\n:PROPERTIES:\n:ID: s-1\n:END:\n* Third\n* Fourth\ntext\n");
    look("second");
    write("* Second again\n:PROPERTIES:\n:ID: s-1\n:END:\n* First\n* Third\n* Fourth\ntext\n");
    enter();
    awaitEntry("Second again");

    // By its place, as its text is another one.
    look("fourth");
    write("* New\n* First\n* Third\n* Fourth\nother text\n");
    enter();
    awaitEntry("Fourth");

    look("third");
    write("* First\n");
    enter();
    HeadlessFx.waitUntil("said", () -> at.says("This entry is no longer in its file"));
  }

  @Test
  void aFileThatIsGoneIsSaid() throws Exception {
    Path oak = files.write("oak.org", "* Root\n");
    open("* Task\n");
    look("oak");
    Files.delete(oak);
    files.refresh(at.session, oak);
    enter();
    HeadlessFx.waitUntil("said", () -> at.says("This file is no longer in the open folder"));
  }

  private void write(String text) {
    files.write("a.org", text);
    files.refresh(at.session, at.file);
  }

  // --- Files and entries alone ----------------------------------------------------

  /** Opens the palette of the names if it is not, and types in place of what is there. */
  private void goTo(String text) {
    if (!isOpen()) {
      HeadlessFx.typeShortcut(KeyCode.P);
      HeadlessFx.awaitLayout(at.scene);
    }
    HeadlessFx.run(() -> ((TextField) at.scene.lookup(".palette-field")).setText(text));
    awaitNames();
  }

  private List<String> titles() {
    return lines().stream().map(PaletteItem::title).toList();
  }

  @ParameterizedTest
  @EnumSource
  void thePlacesOpenedLastComeFirstWhileNothingIsTyped(Language language) throws Exception {
    messages = Messages.load(language);
    files.write("oak.org", "#+title: The oak\n* Acorn\n* Leaf\n");
    files.write("elm.org", "* Elm seed\n");
    Path lost = files.write("lost.org", "* Gone\n");
    open("* Task\n* Undo it\n");
    goTo("");
    // The file shown at the start, if any, is the only place.
    assertEquals(List.of(), names(Kind.ENTRY));
    Snapshots.save("go-to-nothing-" + language.name().toLowerCase(Locale.ROOT), at.scene);
    for (String name : List.of("elm.org", "lost.org", "acorn", "undo it", "leaf", "acorn")) {
      goTo(name);
      enter();
      if (name.endsWith(".org")) {
        Path file = files.root().resolve(name);
        HeadlessFx.waitUntil("open", () -> recent().getFirst().equals(file));
      } else {
        awaitEntry(name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1));
      }
      HeadlessFx.awaitLayout(at.scene);
    }
    Files.delete(lost);
    files.refresh(at.session, lost);

    goTo("");
    assertEquals(List.of("The oak", "a.org", "elm.org"), names(Kind.FILE).subList(0, 3));
    assertEquals(List.of("Acorn", "Leaf", "Undo it"), names(Kind.ENTRY));
    assertEquals(6, lines().size());
    assertEquals("The oak", selected());
    Snapshots.save("go-to-" + language.name().toLowerCase(Locale.ROOT), at.scene);

    // What was typed goes, and they are there again.
    goTo("undo");
    assertEquals(List.of("Undo it"), titles());
    goTo("");
    assertEquals(6, lines().size());
    HeadlessFx.type(KeyCode.ESCAPE);

    // The command palette has them after the rest, and still chooses its first command.
    look("");
    List<PaletteItem> all = lines();
    assertEquals(
        List.of("The oak", "a.org", "elm.org", "Acorn", "Leaf", "Undo it"),
        all.subList(all.size() - 6, all.size()).stream().map(PaletteItem::title).toList());
    assertEquals(
        all.stream().filter(PaletteItem::available).findFirst().orElseThrow().title(), selected());
  }

  private List<Path> recent() {
    return at.window.placesProperty().get().recent().stream().map(place -> place.file()).toList();
  }

  @Test
  void aFileOpensInTheEditorAndAnEntryInItsOutline() {
    files.write("oak.org", "#+title: The oak\n* Root\n** Acorn\n");
    open("* Task\n");
    goTo("the oak");
    assertEquals(List.of("The oak"), titles());
    enter();
    assertFalse(isOpen());
    HeadlessFx.waitUntil("editor", () -> at.scene.lookup(".note-page") != null);

    goTo("acorn");
    enter();
    awaitEntry("Acorn");
    assertEquals(files.root().resolve("oak.org"), shownFile());
  }

  @Test
  void onlyFilesAndEntriesAreFoundAndNothingArchived() {
    Path archive = files.write("undo.org_archive", "* Undo archived\n");
    files.write("undo-old.org", "#+FILETAGS: :ARCHIVE:\n* Undo old\n");
    open(
        "* Undo this\n* Undo stored :ARCHIVE:\n",
        "[[view]]\nname = \"Undo list\"\n[[view.block]]\nquery = \"done\"\n");
    assertTrue(at.session.stateProperty().get().content().isArchive(archive));
    goTo("undo");
    assertEquals(List.of("Undo this"), titles());

    // Not among the places opened last either.
    HeadlessFx.run(() ->
        at.window
            .placesProperty()
            .set(
                KeptPlaces.NONE
                    .opened(new KeptPlaces.Place(at.file, KeptPlaces.Opening.OUTLINE))
                    .opened(new KeptPlaces.Place(archive, KeptPlaces.Opening.OUTLINE))));
    goTo("");
    assertEquals(List.of("a.org"), titles());
  }

  @Test
  void theSameKeysCloseItAndThoseOfTheOtherPaletteOpenThatOne() {
    open("* Task\n");
    goTo("task");
    HeadlessFx.typeShortcut(KeyCode.P);
    assertFalse(isOpen());
    goTo("task");
    assertEquals(1, lines().size());
  }

  /** As many entries as the plan asks for: the time of the plain palette is told below. */
  @Test
  void tenThousandEntriesAreSearchedWithoutAPause() {
    for (int i = 1; i < 10; i++) {
      files.write("f" + i + ".org", numbered(1_000, "* TODO Entry %d of the été plan\n"));
    }
    open(numbered(1_000, "* Entry %d of some file\n"));
    WorkspaceNames names = at.workbench.paletteNames().names();
    long before = System.nanoTime();
    goTo("en");
    double first = (System.nanoTime() - before) / 1e6;
    assertEquals(new WorkspaceNames.Work(10_000, 10_000), names.work());
    String text = "entry 77 ete";
    double[] millis = new double[text.length() - 2];
    for (int i = 0; i < millis.length; i++) {
      long start = System.nanoTime();
      goTo(text.substring(0, i + 3));
      millis[i] = (System.nanoTime() - start) / 1e6;
    }
    assertEquals(new WorkspaceNames.Work(10_000, 10_000L * (1 + millis.length)), names.work());
    Arrays.sort(millis);
    System.out.printf(
        Locale.ROOT,
        "Go to: 10,000 entries, from a key to the lines: first %.1f ms, then median %.1f ms,"
            + " longest %.1f ms%n",
        first,
        millis[millis.length / 2],
        millis[millis.length - 1]);
    // Both palettes have the same names: none is made again.
    HeadlessFx.type(KeyCode.ESCAPE);
    look("entry");
    assertEquals(10_000, names.work().made());
  }

  // --- How much work it is -------------------------------------------------------

  private static String numbered(int count, String line) {
    return IntStream.rangeClosed(1, count)
        .mapToObj(i -> String.format(Locale.ROOT, line, i))
        .collect(Collectors.joining());
  }

  /** 50,000 entries, as many as the lists are tried with. The time is told, the work is checked. */
  @Test
  void aKeyComparesEachTitleOnceAndMakesNoneAgain() {
    for (int i = 1; i < 50; i++) {
      files.write("f" + i + ".org", numbered(1_000, "* TODO Entry %d of the été plan\n"));
    }
    open(numbered(1_000, "* Entry %d of some file\n"));
    WorkspaceNames names = at.workbench.paletteNames().names();
    look("e");
    assertEquals(new WorkspaceNames.Work(0, 0), names.work());
    long before = System.nanoTime();
    look("en");
    double first = (System.nanoTime() - before) / 1e6;
    assertEquals(new WorkspaceNames.Work(50_000, 50_000), names.work());
    String text = "entry 77 ete";
    double[] millis = new double[text.length() - 2];
    for (int i = 0; i < millis.length; i++) {
      String typed = text.substring(0, i + 3);
      long start = System.nanoTime();
      HeadlessFx.run(() -> ((TextField) at.scene.lookup(".palette-field")).setText(typed));
      awaitNames();
      millis[i] = (System.nanoTime() - start) / 1e6;
    }
    assertEquals(new WorkspaceNames.Work(50_000, 50_000L * (1 + millis.length)), names.work());
    Arrays.sort(millis);
    var content = at.session.stateProperty().get().content();
    before = System.nanoTime();
    names.find(text, content);
    double search = (System.nanoTime() - before) / 1e6;
    System.out.printf(
        Locale.ROOT,
        "Palette: 50,000 entries, from a key to the lines: first %.1f ms, then median %.1f ms,"
            + " longest %.1f ms; of which the search %.1f ms%n",
        first,
        millis[millis.length / 2],
        millis[millis.length - 1],
        search);
    HeadlessFx.type(KeyCode.ESCAPE);

    // Only the names of the file that has changed are made again.
    write("* Entry\n* Other\n");
    look("entry");
    assertEquals(50_002, names.work().made());
  }

  // --- What the preferences say ---------------------------------------------------

  private static final String UNDO =
      "\n[[view]]\nname = \"Undo list\"\n[[view.block]]\nquery = \"done\"\n";

  private List<Kind> kinds() {
    return lines().stream().map(PaletteItem::kind).distinct().toList();
  }

  private void openWith(String settings) {
    files.write("undo-log.org", "* Alpha\n");
    open("* Undo the knot\n", settings + UNDO);
  }

  @Test
  void theKindsAreInTheOrderOfThePreferencesAndTheOthersAreNotFound() {
    openWith("command_palette.show = [\"entries\", \"views\"]");
    look("undo");
    assertEquals(List.of(Kind.ENTRY, Kind.VIEW), kinds());
    assertEquals("Undo the knot", selected());
    Snapshots.save("palette-entries-first", at.scene);
    look("undo log");
    assertEquals(List.of(), names(Kind.FILE));
    HeadlessFx.type(KeyCode.ESCAPE);
    // The command for the names finds the files all the same.
    goTo("undo log");
    assertEquals(1, names(Kind.FILE).size());
  }

  @Test
  void anActionAfterTheFilesIsStillChosenWithItsLine() {
    openWith("command_palette.show = [\"files\", \"actions\"]");
    look("undo");
    assertEquals(List.of(Kind.FILE, Kind.ACTION), kinds());
    assertEquals(names(Kind.FILE).getFirst(), selected());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "command_palette.show = [\"entries\", \"files\", \"actions\", \"views\"]"})
  void theViewWhoseKeyIsTypedIsFirstInEveryOrder(String settings) {
    files.write("undo-log.org", "* Alpha\n");
    open("* u\n", settings + UNDO.replace("[[view.block]]", "key = \"u\"\n[[view.block]]"));
    look("u");
    String view = messages.text("palette.view", "Undo list");
    assertEquals(view, lines().getFirst().title());
    assertEquals(1, names(Kind.VIEW).stream().filter(view::equals).count());
    assertEquals(view, selected());
  }

  @ParameterizedTest
  @ValueSource(ints = {4, 10, 15})
  void theLinesInSightAreAsManyAsThePreferencesSay(int rows) {
    openWith(rows == 10 ? "" : "command_palette.rows = " + rows);
    look("");
    HeadlessFx.awaitLayout(at.scene);
    double line =
        EntryWindow.fx(() ->
            list().lookupAll(".list-cell").stream()
                .filter(Node::isVisible)
                .mapToDouble(node -> node.getLayoutBounds().getHeight())
                .max()
                .orElseThrow());
    double height = EntryWindow.fx(() -> list().getHeight());
    assertEquals(rows, Math.round(Math.floor(height / line)), height + " of " + line);
  }

  @Test
  void anotherOrderCountsFromTheNextTime() {
    openWith("");
    look("undo");
    assertEquals(List.of(Kind.ACTION, Kind.VIEW, Kind.FILE, Kind.ENTRY), kinds());
    HeadlessFx.type(KeyCode.ESCAPE);
    files.preferences("command_palette.show = [\"views\"]\n" + files.read(files.preferencesFile()));
    at.session.refresh();
    TestWorkspace.await(
        at.session, state -> state.preferences().commandPalette().show().size() == 1);
    look("undo");
    assertEquals(List.of(Kind.VIEW), kinds());
  }
}
