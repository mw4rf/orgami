package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import javafx.animation.PauseTransition;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.stage.Window;
import javafx.util.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.FileChangeSheet;
import orgami.app.controls.FolderSheet;
import orgami.app.controls.NoteSheet;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.KeptPlaces;
import orgami.app.model.KeptPlaces.Opening;
import orgami.app.model.KeptPlaces.Place;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarItem;
import orgami.app.model.SidebarItem.Key;
import orgami.app.model.SidebarItem.Section;
import orgami.app.model.SidebarModel.Row;
import orgami.app.note.Passage;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.store.FileLook;

/**
 * Files, entries and pinned lines are dragged onto the lines of the sidebar. What a drop writes is
 * compared with what the command writes on the same files.
 */
@ExtendWith(HeadlessFx.class)
class SidebarDragTest extends FileWindow {
  private static final String FEW =
      "* Walk :a:\n:PROPERTIES:\n:ID: x\n:END:\nText.\n** Child\n* Stay\n** Read\nFar.\n* Swim\n";

  // --- Support ---------------------------------------------------------------

  /** Opens the window on entries, beside the files that all these tests have. */
  private void openWith(String entries, String settings) {
    window = new NoteWindow(files, entries, settings);
  }

  private static Key file(Path path) {
    return new SidebarItem.OrgFile(path, true);
  }

  private static Key noteFolder(Path path) {
    return new SidebarItem.NoteFolder(path);
  }

  private static Key pinned(Path path) {
    return new SidebarItem.Pinned(new Place(path, Opening.OUTLINE));
  }

  private void pin(String... names) {
    KeptPlaces places = KeptPlaces.NONE;
    for (String name : names) {
      places = places.pin(new Place(path(name), Opening.OUTLINE));
    }
    KeptPlaces wanted = places;
    HeadlessFx.run(() -> window.window.placesProperty().set(wanted));
    HeadlessFx.awaitLayout(window.scene);
  }

  private List<Path> pins() {
    return NoteWindow.fx(
        () -> window.window.placesProperty().get().pinned().stream().map(Place::file).toList());
  }

  /**
   * Finds a line and brings it in sight. The files may be read again at any time, and the list then
   * gives its cells to other lines: as the other suppliers here, it is asked in the task that sends
   * the event.
   */
  private Supplier<Node> line(Key key) {
    HeadlessFx.waitUntil("line", () -> has(key));
    return () -> {
      layout();
      return shownLine(key).or(() -> scrollTo(key)).orElseThrow();
    };
  }

  /**
   * At some heights of the list, which depend on the font of the system, {@code scrollTo} stops one
   * line before the last one, however often it is asked. By pixels the list goes to its end.
   */
  private Optional<Node> scrollTo(Key key) {
    ListView<?> list = sidebar();
    list.scrollTo(window.workbench.sidebar().rows().stream().map(Row::key).toList().indexOf(key));
    layout();
    return shownLine(key)
        .or(() -> {
          ((VirtualFlow<?>) list.lookup(".virtual-flow")).scrollPixels(list.getHeight() / 2);
          layout();
          return shownLine(key);
        });
  }

  private void layout() {
    window.scene.getRoot().applyCss();
    window.scene.getRoot().layout();
  }

  private ListView<?> sidebar() {
    return (ListView<?>) window.scene.lookup(".sidebar-list");
  }

  private Optional<Node> shownLine(Key key) {
    ListView<?> list = sidebar();
    return list.lookupAll(".sidebar-row").stream()
        .filter(node ->
            node.isVisible()
                && node instanceof ListCell<?> cell
                && cell.getItem() instanceof Row row
                && row.key().equals(key))
        .filter(node -> list.contains(list.sceneToLocal(at(node, 0.5))))
        .findFirst();
  }

  private boolean isInSight(Key key) {
    return NoteWindow.fx(() -> shownLine(key).isPresent());
  }

  private static Point2D at(Node node, double height) {
    Bounds bounds = node.localToScene(node.getLayoutBounds());
    return new Point2D(bounds.getCenterX(), bounds.getMinY() + height * bounds.getHeight());
  }

  private Supplier<Point2D> place(Key key, double height) {
    Supplier<Node> line = line(key);
    return () -> at(line.get(), height);
  }

  private Supplier<Point2D> place(Key key) {
    return place(key, 0.5);
  }

  private static Supplier<Point2D> beside(Supplier<Point2D> place, double right, double down) {
    return () -> place.get().add(right, down);
  }

  /** What the pointer is on: another line of the sidebar perhaps than that which was pressed. */
  private Node under(Node target, Point2D point) {
    return target.contains(target.sceneToLocal(point))
        ? target
        : sidebar().lookupAll(".sidebar-row").stream()
            .filter(node -> node.isVisible() && node.contains(node.sceneToLocal(point)))
            .findFirst()
            .orElse(window.scene.getRoot());
  }

  private void fire(EventType<MouseEvent> type, Node target, Point2D point) {
    Point2D screen = window.scene.getRoot().localToScreen(point);
    Event.fireEvent(
        target,
        new MouseEvent(
            type,
            point.getX(),
            point.getY(),
            screen.getX(),
            screen.getY(),
            MouseButton.PRIMARY,
            1,
            false,
            false,
            false,
            false,
            type == MouseEvent.MOUSE_PRESSED || type == MouseEvent.MOUSE_DRAGGED,
            false,
            false,
            false,
            false,
            type == MouseEvent.MOUSE_PRESSED,
            new PickResult(under(target, point), point.getX(), point.getY())));
    layout();
  }

  /** The events of a drag go to the node that was pressed, whatever it shows now. */
  private void moveTo(Node node, Supplier<Point2D> to) {
    HeadlessFx.run(() -> fire(MouseEvent.MOUSE_DRAGGED, node, to.get()));
    HeadlessFx.awaitLayout(window.scene);
  }

  private Node holdNow(Supplier<Node> what, Supplier<Point2D> to) {
    Node node = what.get();
    Point2D from = at(node, 0.5);
    fire(MouseEvent.MOUSE_PRESSED, node, from);
    fire(MouseEvent.MOUSE_DRAGGED, node, from.add(0, 5));
    fire(MouseEvent.MOUSE_DRAGGED, node, to.get());
    return node;
  }

  /** As the pointer does it, the click at the end included. */
  private void releaseNow(Node node, Supplier<Point2D> to) {
    Point2D point = to.get();
    fire(MouseEvent.MOUSE_RELEASED, node, point);
    fire(MouseEvent.MOUSE_CLICKED, node, point);
  }

  /** Holds something over a place, in one task, and returns the node that was pressed. */
  private Node hold(Supplier<Node> what, Supplier<Point2D> to) {
    Node node = NoteWindow.fx(() -> holdNow(what, to));
    HeadlessFx.awaitLayout(window.scene);
    return node;
  }

  private void release(Node node, Supplier<Point2D> to) {
    HeadlessFx.run(() -> releaseNow(node, to));
    HeadlessFx.awaitLayout(window.scene);
  }

  private void drag(Supplier<Node> what, Key to) {
    Supplier<Point2D> place = place(to);
    HeadlessFx.run(() -> releaseNow(holdNow(what, place), place));
    HeadlessFx.awaitLayout(window.scene);
  }

  private void drag(Key from, Key to) {
    drag(line(from), to);
  }

  private Supplier<Node> row(AgendaListView list, String title) {
    HeadlessFx.waitUntil(
        "row " + title, () -> NoteWindow.fx(() -> shownRow(list, title).isPresent()));
    return () -> {
      layout();
      return shownRow(list, title).orElseThrow();
    };
  }

  private static Optional<Node> shownRow(AgendaListView list, String title) {
    return list.lookupAll(".entry-row").stream()
        .filter(node -> node.isVisible() && node.getAccessibleText().contains(title))
        .findFirst();
  }

  private void dragRow(AgendaListView list, String title, Key to) {
    drag(row(list, title), to);
  }

  /** Selects rows, again as long as the list has not followed the files. */
  private void select(AgendaListView list, String... titles) {
    List<String> wanted = List.of(titles);
    HeadlessFx.run(list::requestFocus);
    HeadlessFx.waitUntil(
        "selected",
        () ->
            NoteWindow.fx(() -> {
              list.select(
                  list.listProperty().get().items().stream()
                      .filter(EntryRow.class::isInstance)
                      .map(EntryRow.class::cast)
                      .filter(row -> wanted.contains(row.plainTitle()))
                      .map(EntryRow::entry)
                      .toList());
              return window.workbench.selectedEntriesProperty().get().stream()
                  .map(entry -> entry.title())
                  .toList()
                  .equals(wanted);
            }));
    HeadlessFx.awaitLayout(window.scene);
  }

  /** The line that would take what is dragged, and how: into, before or after. */
  private List<String> marks() {
    return NoteWindow.fx(() ->
        window.scene.getRoot().lookupAll(".sidebar-row").stream()
            .filter(Node::isVisible)
            .flatMap(node ->
                node.getPseudoClassStates().stream()
                    .map(state -> state.getPseudoClassName())
                    .filter(name -> name.startsWith("drop-"))
                    .map(name -> name + " " + ((Row) ((ListCell<?>) node).getItem()).label()))
            .toList());
  }

  private boolean saysNo() {
    return NoteWindow.fx(() -> window.scene.getCursor() != null);
  }

  private Map<String, String> awaitChange(Map<String, String> before, String name) {
    awaitFile(name);
    settle();
    Map<String, String> after = tree();
    assertFalse(after.equals(before));
    return after;
  }

  /** Waits until the change that is under way is over, and can be undone. */
  private void settle() {
    HeadlessFx.waitUntil("undo", () -> window.isEnabled(CommandId.UNDO));
    HeadlessFx.awaitLayout(window.scene);
  }

  private void undoAll(Map<String, String> before) {
    window.run(CommandId.UNDO);
    awaitTree(before);
    HeadlessFx.waitUntil("one step", () -> !window.isEnabled(CommandId.UNDO));
    HeadlessFx.awaitLayout(window.scene);
  }

  private void awaitRefusal(String text) {
    HeadlessFx.waitUntil(
        "refusal: " + text,
        () -> window.banners().stream().anyMatch(banner -> banner.text().contains(text)));
  }

  /** Runs Move to Folder… on a line. */
  private void moveByCommand(Key from, String folder) {
    goTo(from);
    window.run(CommandId.MOVE_FILE);
    FolderSheet sheet = sheet(FolderSheet.class);
    HeadlessFx.run(() -> sheet.field().setText(folder));
    HeadlessFx.type(KeyCode.ENTER);
  }

  /** Runs Refile to File… on what is selected. */
  private void refileByCommand(String file) {
    window.run(CommandId.REFILE_TO_FILE);
    FolderSheet sheet = sheet(FolderSheet.class);
    HeadlessFx.run(() -> sheet.field().setText(file));
    HeadlessFx.type(KeyCode.ENTER);
  }

  // --- Files and folders -----------------------------------------------------

  @Test
  void aNoteThatIsDroppedOnAFolderMovesAsTheCommandMovesIt() {
    files.write("notes/trees/oak.org", "#+title: Oak\n");
    open("");
    Map<String, String> before = tree();
    Key ash = note(path("notes/ash.org"));
    Key trees = noteFolder(path("notes/trees"));

    Optional<Key> cursor = current();
    drag(ash, trees);
    sheet(FileChangeSheet.class);
    assertEquals(before, tree(), "nothing before the answer");
    assertEquals(cursor, current(), "a drag selects nothing");
    HeadlessFx.type(KeyCode.ENTER);
    Map<String, String> dropped = awaitChange(before, "notes/trees/ash.org");
    assertEquals("* One\n[[file:notes/trees/ash.org]]\n", dropped.get("a.org"));
    undoAll(before);

    moveByCommand(ash, "trees");
    sheet(FileChangeSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    assertEquals(dropped, awaitChange(before, "notes/trees/ash.org"));
    assertEquals(List.of(), window.banners());
  }

  /** From the files, where the links of the file lead to the same place: nothing is asked. */
  @Test
  void theTitleOfTheNotesIsTheirFolder() {
    open("");
    Map<String, String> before = tree();
    Key plan = file(path("work/plan.org"));
    goTo(folder(path("work")));
    HeadlessFx.type(KeyCode.RIGHT);
    drag(plan, Section.NOTES);
    // Its link to a note is a shorter one from there.
    HeadlessFx.waitUntil(
        "moved or asked",
        () -> find(FileChangeSheet.class).isPresent() || FileLook.isThere(path("notes/plan.org")));
    boolean asked = find(FileChangeSheet.class).isPresent();
    if (asked) {
      HeadlessFx.awaitLayout(window.scene);
      HeadlessFx.type(KeyCode.ENTER);
    }
    Map<String, String> dropped = awaitChange(before, "notes/plan.org");
    undoAll(before);

    moveByCommand(plan, "notes");
    if (asked) {
      sheet(FileChangeSheet.class);
      HeadlessFx.type(KeyCode.ENTER);
    }
    assertEquals(dropped, awaitChange(before, "notes/plan.org"));
  }

  @Test
  void aFolderIsDroppedOnAFolder() {
    files.write("free/loose.org", "* Loose\n");
    open("");
    Map<String, String> before = tree();
    drag(folder(path("free")), folder(path("work")));
    Map<String, String> dropped = awaitChange(before, "work/free/loose.org");
    undoAll(before);
    moveByCommand(folder(path("free")), "work");
    assertEquals(dropped, awaitChange(before, "work/free/loose.org"));
  }

  @Test
  void aPinnedFileGoesToAFolderAndStaysPinned() {
    files.write("loose.org", "* Loose\n");
    open("");
    pin("a.org", "loose.org");
    drag(pinned(path("loose.org")), folder(path("work")));
    awaitFile("work/loose.org");
    HeadlessFx.waitUntil(
        "pinned", () -> pins().equals(List.of(path("a.org"), path("work/loose.org"))));
  }

  @Test
  void whatAFolderCannotTakeIsRefusedWithItsReason() {
    files.write("loose.org", "* Loose\n");
    files.write("work/loose.org", "* Another\n");
    files.write("work/deep/one.org", "* Deep\n");
    open("");
    Map<String, String> before = tree();
    Key work = folder(path("work"));
    Key loose = file(path("loose.org"));

    // A name that is taken.
    Node node = hold(line(loose), place(work));
    assertEquals(List.of(), marks());
    assertTrue(saysNo());
    release(node, place(work));
    assertFalse(saysNo());
    awaitRefusal(window.messages.text("write.reason.file-exists"));

    // An archive, which stays.
    drag(new SidebarItem.OrgFile(path("old.org_archive"), false), work);
    awaitRefusal(window.messages.text("read-only.archive"));

    // A line that is no folder.
    drag(loose, file(path("a.org")));
    awaitRefusal(window.messages.text("sidebar.drop.folders-only"));

    // A folder in itself.
    goTo(work);
    HeadlessFx.type(KeyCode.RIGHT);
    drag(work, folder(path("work/deep")));
    awaitRefusal(window.messages.text("write.reason.inside-itself"));

    // Where it is already, there is nothing to say.
    int told = window.banners().size();
    Key inside = file(path("work/loose.org"));
    node = hold(line(inside), place(work));
    assertEquals(List.of(), marks());
    release(node, place(work));
    assertEquals(told, window.banners().size());

    HeadlessFx.awaitLayout(window.scene);
    assertEquals(before, tree());
    assertFalse(window.isEnabled(CommandId.UNDO));
  }

  /** What only the store knows is told once it is asked: another letter case is the same name. */
  @Test
  void aRefusalOfTheStoreIsTold() {
    files.write("LOOSE.org", "* Loose\n");
    files.write("work/loose.org", "* Another\n");
    boolean same = Files.exists(path("work/LOOSE.org"));
    open("");
    Map<String, String> before = tree();
    drag(file(path("LOOSE.org")), folder(path("work")));
    if (same) {
      awaitRefusal(window.messages.text("write.reason.file-exists"));
      assertEquals(before, tree());
    } else {
      HeadlessFx.waitUntil("answer", () -> !window.banners().isEmpty() || !tree().equals(before));
    }
  }

  @Test
  void unsavedTextKeepsTheFilesWhereTheyAre() {
    open("");
    HeadlessFx.run(() ->
        window.workbench.edit(
            Passage.wholeFile(
                window
                    .session
                    .stateProperty()
                    .get()
                    .content()
                    .outline(path("a.org"))
                    .orElseThrow())));
    HeadlessFx.waitUntil("editor", window::isEditing);
    window.replace("One", "Two");
    drag(note(path("notes/ash.org")), folder(path("work")));
    awaitRefusal(window.messages.text("files.reason.unsaved"));
    assertTrue(Files.exists(path("notes/ash.org")));
    window.run(CommandId.SAVE);
    HeadlessFx.waitUntil("saved", () -> files.read(path("a.org")).contains("Two"));
  }

  // --- Entries ---------------------------------------------------------------

  /** Their children go with them, one file or two: the bytes are those of the command. */
  @Test
  void entriesGoToTheFirstLevelOfAFileInOneStep() {
    openWith(FEW, "");
    Map<String, String> before = tree();
    Path plan = path("work/plan.org");
    goTo(folder(path("work")));
    HeadlessFx.type(KeyCode.RIGHT);

    select(window.list(), "Walk", "Read");
    dragRow(window.list(), "Read", file(plan));
    HeadlessFx.waitUntil("written", () -> files.read(window.file).equals("* Stay\n* Swim\n"));
    settle();
    Map<String, String> dropped = tree();
    assertTrue(
        dropped
            .get("work/plan.org")
            .matches(
                "(?s)\\* Plan\n.*\n\\* Walk +:a:\n:PROPERTIES:\n:ID: x\n:END:\nText.\n"
                    + "\\*\\* Child\n\\* Read\nFar.\n"),
        dropped.get("work/plan.org"));
    undoAll(before);

    select(window.list(), "Walk", "Read");
    refileByCommand("work plan");
    HeadlessFx.waitUntil("written", () -> tree().equals(dropped));
    settle();
    undoAll(before);
    assertEquals(List.of(), window.banners());
  }

  /** In the file where they are, those of the first level already stay. */
  @Test
  void anEntryGoesToTheFirstLevelOfItsOwnFile() {
    openWith(FEW, "");
    Map<String, String> before = tree();
    Key own = file(window.file);
    Supplier<Point2D> place = place(own);
    Node node = hold(row(window.list(), "Swim"), place);
    assertEquals(List.of(), marks());
    release(node, place);

    select(window.list(), "Stay", "Read", "Swim");
    // The second goes with the first, which stays as the third does.
    node = hold(row(window.list(), "Read"), place);
    assertEquals(List.of(), marks());
    release(node, place);
    assertEquals(before, tree());
    select(window.list(), "Read", "Swim");
    dragRow(window.list(), "Read", own);
    String after = FEW.replace("** Read\nFar.\n", "") + "* Read\nFar.\n";
    window.awaitFile(after);
    settle();
    undoAll(before);

    select(window.list(), "Read", "Swim");
    refileByCommand("a.org");
    window.awaitFile(after);
    assertEquals(List.of(), window.banners());
  }

  /** The bytes of Emacs, for the command and so for the drop. */
  @Test
  void theCommandWritesWhatEmacsWrites() throws Exception {
    Path target =
        files.write(
            "target.org", EntryWindow.oracle("refile-file-top-level-last", "files/target.org"));
    openWith(EntryWindow.oracle("refile-file-top-level-last", "input.org"), "");
    select(window.list(), "Walk");
    refileByCommand("target");
    window.awaitFile(EntryWindow.oracle("refile-file-top-level-last", "expected.org"));
    assertEquals(
        EntryWindow.oracle("refile-file-top-level-last", "expected/target.org"),
        files.read(target));
  }

  @Test
  void theCommandWritesWhatEmacsWritesInOneFile() throws Exception {
    openWith(EntryWindow.oracle("refile-top-level-last", "input.org"), "");
    select(window.list(), "Walk");
    refileByCommand("a.org");
    window.awaitFile(EntryWindow.oracle("refile-top-level-last", "expected.org"));
  }

  /** The files that have the entries at their first level already are not offered, nor archives. */
  @Test
  void theCommandOffersTheFilesThatCanTakeTheEntries() {
    openWith(FEW, "");
    select(window.list(), "Swim");
    window.run(CommandId.REFILE_TO_FILE);
    FolderSheet sheet = sheet(FolderSheet.class);
    assertEquals(
        List.of(
            Path.of("notes", "ash.org").toString(),
            Path.of("notes", "tall-trees.org").toString(),
            Path.of("work", "plan.org").toString()),
        NoteWindow.fx(sheet::shown));
    Snapshots.save("refile-to-file", window.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> find(FolderSheet.class).isEmpty());
    window.assertFile(FEW);
    // The command can be used again.
    assertTrue(window.isEnabled(CommandId.REFILE_TO_FILE));
  }

  /** The note that the file wants is asked for before anything is written. */
  @Test
  void theQuestionOfTheCommandIsAsked() {
    files.write("log.org", "#+STARTUP: lognoterefile\n* Log\n");
    openWith(FEW, "");
    Map<String, String> before = tree();
    dragRow(window.list(), "Swim", file(path("log.org")));
    sheet(NoteSheet.class);
    assertEquals(before, tree());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> find(NoteSheet.class).isEmpty());
    assertEquals(before, tree());

    dragRow(window.list(), "Swim", file(path("log.org")));
    sheet(NoteSheet.class);
    HeadlessFx.typeShortcut(KeyCode.ENTER);
    HeadlessFx.waitUntil("written", () -> files.read(path("log.org")).contains("* Swim\n"));
    assertTrue(files.read(path("log.org")).contains("- Refiled on ["));
  }

  @Test
  void theRowsOfAnOutlineAndOfTheColumnAreDraggedToo() {
    openWith(FEW, "");
    HeadlessFx.run(() -> window.workbench.openFile(window.file));
    AgendaListView outline = NoteWindow.fx(() -> window.workbench.outline().outline().list());
    dragRow(outline, "Swim", note(path("notes/ash.org")));
    window.awaitFile(FEW.replace("* Swim\n", ""));
    assertTrue(files.read(path("notes/ash.org")).endsWith("* Swim\n"));
    settle();
    window.run(CommandId.UNDO);
    window.awaitFile(FEW);
    HeadlessFx.waitUntil("one step", () -> !window.isEnabled(CommandId.UNDO));

    files.write("tasks.org", "* TODO Row\n");
    files.refresh(window.session, path("tasks.org"));
    awaitFile("tasks.org");
    window.run(CommandId.SHOW_WEEK);
    window.run(CommandId.TOGGLE_ENTRIES_COLUMN);
    AgendaListView column = NoteWindow.fx(() -> window.workbench.column().page().list());
    dragRow(column, "Row", note(path("notes/ash.org")));
    HeadlessFx.waitUntil("written", () -> files.read(path("tasks.org")).isEmpty());
    assertTrue(files.read(path("notes/ash.org")).endsWith("* TODO Row\n"));
  }

  /** A date that the calendar does not take is no reason to stay in a file. */
  @Test
  void anEntryThatStaysOffTheCalendarGoesToAFile() {
    files.write("tasks.org", "* TODO Row\nSCHEDULED: <2024-02-28 Wed>--<2024-03-02 Sat>\n");
    open("");
    window.run(CommandId.SHOW_WEEK);
    window.run(CommandId.TOGGLE_ENTRIES_COLUMN);
    HeadlessFx.awaitLayout(window.scene);
    HeadlessFx.run(() ->
        NoteWindow.all(window.scene.getRoot())
            .filter(node -> "Entries beside the calendar".equals(node.getAccessibleText()))
            .map(ChoiceButton.class::cast)
            .findFirst()
            .orElseThrow()
            .getItems()
            .stream()
            .filter(item -> item.getText().equals("All"))
            .findFirst()
            .orElseThrow()
            .fire());
    AgendaListView column = NoteWindow.fx(() -> window.workbench.column().page().list());
    dragRow(column, "Row", note(path("notes/ash.org")));
    HeadlessFx.waitUntil("written", () -> files.read(path("tasks.org")).isEmpty());
    assertTrue(files.read(path("notes/ash.org")).endsWith("<2024-03-02 Sat>\n"));
  }

  @Test
  void whatAFileCannotTakeIsRefusedWithItsReason() {
    Path frozen = files.write("frozen.org", "* Frozen\n");
    assertTrue(frozen.toFile().setWritable(false));
    try {
      openWith(FEW, "");
      Map<String, String> before = tree();
      Key icy = new SidebarItem.OrgFile(frozen, false);
      Node node = hold(row(window.list(), "Swim"), place(icy));
      assertEquals(List.of(), marks());
      assertTrue(saysNo());
      release(node, place(icy));
      awaitRefusal(window.messages.text("read-only.protected"));

      dragRow(window.list(), "Swim", folder(path("work")));
      awaitRefusal(window.messages.text("sidebar.drop.files-only"));

      // One that cannot leave its file does not move at all, and says so before.
      Supplier<Node> stays = row(window.list(), "Frozen");
      String reason =
          window.messages.text("row.not-refiled", window.messages.text("read-only.protected"));
      assertTrue(NoteWindow.fx(() -> stays.get().getAccessibleText()).endsWith(reason));
      node = hold(stays, place(file(window.file)));
      assertEquals(List.of(), marks());
      awaitRefusal(reason);
      release(node, place(file(window.file)));

      // Among others, it keeps them all.
      select(window.list(), "Swim", "Frozen");
      node = hold(row(window.list(), "Swim"), place(note(path("notes/ash.org"))));
      assertEquals(List.of(), marks());
      release(node, place(note(path("notes/ash.org"))));
      assertEquals(before, tree());
      assertFalse(window.isEnabled(CommandId.UNDO));
    } finally {
      assertTrue(frozen.toFile().setWritable(true));
    }
  }

  // --- The pinned files --------------------------------------------------------

  @Test
  void aPinnedLineGoesWhereTheMarkIs() {
    open("");
    pin("a.org", "work/plan.org", "notes/ash.org");
    Key first = pinned(path("a.org"));
    Key second = pinned(path("work/plan.org"));
    Key third = pinned(path("notes/ash.org"));
    Map<String, String> before = tree();

    // Past the last one, as two times Move Pinned Down.
    Supplier<Point2D> end = place(third, 0.8);
    Node node = hold(line(first), end);
    assertEquals(List.of("drop-after ash.org"), marks());
    Snapshots.save("sidebar-drag-pinned", window.scene);
    release(node, end);
    List<Path> dropped = List.of(path("work/plan.org"), path("notes/ash.org"), path("a.org"));
    assertEquals(dropped, pins());
    assertEquals(List.of(), marks());

    pin("a.org", "work/plan.org", "notes/ash.org");
    HeadlessFx.run(() -> window.workbench.openFile(path("a.org")));
    window.run(CommandId.MOVE_PIN_DOWN);
    window.run(CommandId.MOVE_PIN_DOWN);
    assertEquals(dropped, pins());

    // Before the first one.
    pin("a.org", "work/plan.org", "notes/ash.org");
    Supplier<Point2D> top = place(first, 0.2);
    node = hold(line(third), top);
    assertEquals(List.of("drop-before a.org"), marks());
    release(node, top);
    assertEquals(List.of(path("notes/ash.org"), path("a.org"), path("work/plan.org")), pins());

    // Beside its own place, nothing changes and nothing is marked.
    pin("a.org", "work/plan.org", "notes/ash.org");
    for (Supplier<Point2D> near :
        List.of(place(first, 0.8), place(third, 0.2), place(second, 0.8))) {
      node = hold(line(second), near);
      assertEquals(List.of(), marks());
      release(node, near);
    }
    assertEquals(List.of(path("a.org"), path("work/plan.org"), path("notes/ash.org")), pins());

    // Another file is not pinned by a drop there.
    drag(note(path("notes/tall-trees.org")), first);
    awaitRefusal(window.messages.text("sidebar.drop.folders-only"));
    assertEquals(3, pins().size());
    assertEquals(before, tree());
  }

  // --- Nothing happens -----------------------------------------------------------

  @Test
  void escapeAndAReleaseElsewhereChangeNothing() {
    openWith(FEW, "");
    pin("a.org", "work/plan.org");
    Map<String, String> before = tree();
    goTo(Section.VIEWS);
    Key work = folder(path("work"));
    Key ash = note(path("notes/ash.org"));
    record Case(Supplier<Node> what, Key target) {}
    for (Case one :
        List.of(
            new Case(line(ash), work),
            new Case(line(pinned(path("a.org"))), pinned(path("work/plan.org"))),
            new Case(row(window.list(), "Swim"), ash))) {
      Supplier<Point2D> place = place(one.target(), 0.8);
      Node node = hold(one.what(), place);
      assertEquals(1, marks().size());
      HeadlessFx.type(KeyCode.ESCAPE);
      HeadlessFx.awaitLayout(window.scene);
      assertEquals(List.of(), marks());
      // The button is still down.
      moveTo(node, beside(place, 2, 1));
      assertEquals(List.of(), marks());
      release(node, place);

      Bounds page =
          NoteWindow.fx(() -> {
            Node list = window.list();
            return list.localToScene(list.getLayoutBounds());
          });
      Point2D outside = new Point2D(page.getMaxX() - 20, page.getMaxY() - 20);
      node = hold(one.what(), place);
      moveTo(node, () -> outside);
      assertEquals(List.of(), marks());
      assertFalse(saysNo());
      release(node, () -> outside);
    }
    HeadlessFx.awaitLayout(window.scene);
    assertEquals(before, tree());
    assertEquals(List.of(path("a.org"), path("work/plan.org")), pins());
    assertEquals(List.of(), window.banners());
    assertFalse(window.isEnabled(CommandId.UNDO));
  }

  /** Hidden by the user, or a drawer that is closed: the page is there instead. */
  @ParameterizedTest
  @EnumSource(names = {"TOGGLE_SIDEBAR", "LAYOUT_FOCUS"})
  void aSidebarThatIsNotInSightTakesNothing(CommandId hiding) {
    files.layout = Optional.empty();
    openWith(FEW, "[ui]\nlayout = \"panes\"\n");
    HeadlessFx.run(() -> window.workbench.sidebar().setOpeningDelay(Duration.millis(1)));
    Map<String, String> before = tree();
    Key plan = file(path("work/plan.org"));
    Point2D file = atTheEdge(note(path("notes/ash.org")));
    Point2D closed = atTheEdge(folder(path("work")));
    Node node = hold(row(window.list(), "Swim"), () -> file);
    assertEquals(List.of("drop-into Ash and its wood"), marks());
    HeadlessFx.type(KeyCode.ESCAPE);
    release(node, () -> file);

    window.run(hiding);
    HeadlessFx.waitUntil("hidden", () -> !isSidebarShown());
    HeadlessFx.awaitLayout(window.scene);
    for (Point2D point : List.of(file, closed)) {
      node = hold(row(window.list(), "Swim"), () -> point);
      pause();
      assertEquals(List.of(), marks());
      assertFalse(saysNo());
      release(node, () -> point);
    }
    assertFalse(has(plan), "no line opens");
    assertEquals(before, tree());
    assertEquals(List.of(), window.banners());
    assertFalse(window.isEnabled(CommandId.UNDO));
  }

  /** The key of the command while the pointer rests on a closed folder. */
  @Test
  void noLineOpensInASidebarThatIsHiddenMeanwhile() {
    openWith(FEW, "");
    HeadlessFx.run(() -> window.workbench.sidebar().setOpeningDelay(Duration.millis(1)));
    Supplier<Node> swim = row(window.list(), "Swim");
    Point2D work = atTheEdge(folder(path("work")));
    HeadlessFx.run(() -> {
      holdNow(swim, () -> work);
      window.window.commands().get(CommandId.TOGGLE_SIDEBAR).run();
      layout();
    });
    assertFalse(isSidebarShown());
    pause();
    assertFalse(has(file(path("work/plan.org"))));
    HeadlessFx.type(KeyCode.ESCAPE);
  }

  /** What is behind the drawer cannot be dragged to it, its own lines can. */
  @Test
  void theLinesOfADrawerThatIsOpenAreDragged() {
    files.write("notes/trees/oak.org", "#+title: Oak\n");
    files.layout = Optional.empty();
    open("[ui]\nlayout = \"panes\"\n");
    window.run(CommandId.LAYOUT_FOCUS);
    HeadlessFx.waitUntil("closed", () -> !isSidebarShown());
    window.run(CommandId.TOGGLE_SIDEBAR);
    assertTrue(isSidebarShown());
    drag(note(path("notes/ash.org")), noteFolder(path("notes/trees")));
    sheet(FileChangeSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("notes/trees/ash.org");
    assertFalse(Files.exists(path("notes/ash.org")));
    assertEquals(List.of(), window.banners());
  }

  /** On a line, near the edge of the window: a list in a pane without a width still covers that. */
  private Point2D atTheEdge(Key key) {
    return new Point2D(20, fixed(key).getY());
  }

  private boolean isSidebarShown() {
    return NoteWindow.fx(() -> window.scene.lookup(".sidebar-pane").isVisible());
  }

  /** Longer than the shortest rest that opens a line. */
  private static void pause() {
    AtomicBoolean over = new AtomicBoolean();
    HeadlessFx.run(() -> {
      PauseTransition pause = new PauseTransition(Duration.millis(60));
      pause.setOnFinished(_ -> over.set(true));
      pause.play();
    });
    HeadlessFx.waitUntil("pause", over::get);
  }

  /** A press that moves by a pixel or two is a click, which shows the file. */
  @Test
  void aClickStillChoosesALineAndADragDoesNot() {
    open("");
    Key ash = note(path("notes/ash.org"));
    goTo(folder(path("work")));
    Supplier<Point2D> place = place(ash);
    Node node = hold(line(ash), place(folder(path("work"))));
    assertEquals(Optional.of(folder(path("work"))), current());
    HeadlessFx.type(KeyCode.ESCAPE);
    release(node, place);
    assertFalse(window.isEditing());

    Supplier<Node> line = line(ash);
    HeadlessFx.run(() -> {
      Node pressed = line.get();
      fire(MouseEvent.MOUSE_PRESSED, pressed, place.get());
      fire(MouseEvent.MOUSE_DRAGGED, pressed, place.get().add(1, 1));
      releaseNow(pressed, beside(place, 1, 1));
    });
    HeadlessFx.waitUntil("editor", window::isEditing);
    assertEquals(Optional.of(ash), current());
  }

  // --- The sidebar is remade during a drag ------------------------------------------

  /** The point where a line is now, whatever line is there later. */
  private Point2D fixed(Key key) {
    Supplier<Point2D> place = place(key);
    return NoteWindow.fx(place::get);
  }

  /** Another program makes a folder whose line comes above the others. */
  private Key folderAbove() {
    files.write("aaa/new.org", "* New\n");
    files.refresh(window.session, path("aaa/new.org"));
    Key above = folder(path("aaa"));
    HeadlessFx.waitUntil("sidebar", () -> has(above));
    HeadlessFx.awaitLayout(window.scene);
    return above;
  }

  /** The pointer has not moved, and another line is under it: the mark and the drop go there. */
  @Test
  void aDropGoesToTheLineThatIsUnderThePointerAfterAReload() {
    files.write("loose.org", "* Loose\n");
    open("");
    Key work = folder(path("work"));
    Key notes = folder(path("notes"));
    Point2D point = fixed(work);
    Node node = hold(line(file(path("loose.org"))), () -> point);
    assertEquals(List.of("drop-into work"), marks());
    folderAbove();
    assertEquals(point, fixed(notes));
    assertEquals(List.of("drop-into notes"), marks());
    release(node, () -> point);
    awaitFile("notes/loose.org");
    assertFalse(Files.exists(path("work/loose.org")));
    assertFalse(Files.exists(path("loose.org")));
  }

  /** The cell that was pressed shows another line when the drag begins: that of the press goes. */
  @Test
  void theLineThatWasPressedIsTheOneThatIsDragged() {
    files.write("loose.org", "* Loose\n");
    open("");
    Optional<Key> cursor = current();
    Supplier<Node> loose = line(file(path("loose.org")));
    Node node =
        NoteWindow.fx(() -> {
          Node pressed = loose.get();
          fire(MouseEvent.MOUSE_PRESSED, pressed, at(pressed, 0.5));
          return pressed;
        });
    folderAbove();
    Supplier<Point2D> work = place(folder(path("work")));
    HeadlessFx.run(() -> {
      fire(MouseEvent.MOUSE_DRAGGED, node, work.get());
      releaseNow(node, work);
    });
    awaitFile("work/loose.org");
    assertEquals(cursor, current());
    assertFalse(window.isEditing());
  }

  @Test
  void anEntryGoesToTheLineThatIsUnderThePointerAfterAReload() {
    files.write("loose.org", "* Loose\n");
    openWith(FEW, "");
    Map<String, String> before = tree();
    Point2D point = fixed(file(window.file));
    Key work = folder(path("work"));
    Node node = hold(row(window.list(), "Child"), () -> point);
    assertEquals(List.of("drop-into a.org"), marks());
    folderAbove();
    assertEquals(point, fixed(work));
    release(node, () -> point);
    // The rows were read again too: what was held may have been given up, else it is refused.
    window.assertFile(FEW);
    assertEquals(before.get("loose.org"), files.read(path("loose.org")));
    assertEquals(before.get("work/plan.org"), files.read(path("work/plan.org")));
    assertFalse(window.isEnabled(CommandId.UNDO));
  }

  /**
   * A tag is no target and is not dragged; {@link TagFilterTest} has the clicks with a key.
   *
   * @param height of the window; at the lower one the tag, which is last, is out of sight at first
   */
  @ParameterizedTest
  @ValueSource(doubles = {800, 476})
  void aTagStaysWhereItIs(double height) {
    openWith(FEW, "");
    HeadlessFx.run(() -> window.window.stage().setHeight(height));
    HeadlessFx.awaitLayout(window.scene);
    Map<String, String> before = tree();
    Key tag =
        NoteWindow.fx(() ->
            window.workbench.sidebar().rows().stream()
                .map(Row::key)
                .filter(SidebarItem.Tag.class::isInstance)
                .findFirst()
                .orElseThrow());
    Node node = hold(line(tag), place(note(path("notes/ash.org"))));
    assertEquals(List.of(), marks());
    assertFalse(saysNo());
    release(node, place(note(path("notes/ash.org"))));
    assertEquals(6, NoteWindow.fx(() -> window.list().listProperty().get().size()), "no filter");
    dragRow(window.list(), "Swim", tag);
    awaitRefusal(window.messages.text("sidebar.drop.files-only"));
    assertEquals(before, tree());
  }

  // --- What is seen meanwhile ----------------------------------------------------

  @Test
  void aClosedFolderOpensUnderThePointer() {
    files.write("work/deep/one.org", "* Deep\n");
    open("");
    HeadlessFx.run(() -> window.workbench.sidebar().setOpeningDelay(Duration.millis(60)));
    Key work = folder(path("work"));
    Key deep = folder(path("work/deep"));
    assertFalse(has(deep));
    Node node = hold(line(file(path("a.org"))), place(work));
    assertEquals(List.of("drop-into work"), marks());
    HeadlessFx.waitUntil("open", () -> has(deep));
    HeadlessFx.awaitLayout(window.scene);
    assertEquals(List.of("drop-into work"), marks());
    Supplier<Point2D> place = place(deep);
    moveTo(node, place);
    assertEquals(List.of("drop-into deep"), marks());
    release(node, place);
    sheet(FileChangeSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("work/deep/a.org");
  }

  /** The line that is dragged goes out of sight, and is still held. */
  @Test
  void theListScrollsWhenThePointerIsAtItsEdge() {
    for (int i = 0; i < 60; i++) {
      files.write("notes/n" + (100 + i) + ".org", "#+title: N" + (100 + i) + "\n");
    }
    files.write("notes/zoo/z.org", "#+title: Z\n");
    open("");
    Key first = folder(path("work"));
    Key last = note(path("notes/tall-trees.org"));
    Bounds list = NoteWindow.fx(() -> lines().localToScene(lines().getLayoutBounds()));
    Point2D bottom = new Point2D(list.getCenterX(), list.getMaxY() - 4);
    assertFalse(isInSight(last));
    Node node = hold(line(file(path("a.org"))), () -> bottom);
    HeadlessFx.waitUntil("scrolled", () -> isInSight(last));
    Point2D top = new Point2D(list.getCenterX(), list.getMinY() + 4);
    moveTo(node, () -> top);
    HeadlessFx.waitUntil("back", () -> isInSight(first));
    Supplier<Point2D> target = place(first);
    moveTo(node, target);
    assertEquals(List.of("drop-into work"), marks());
    HeadlessFx.type(KeyCode.ESCAPE);
    release(node, target);
    assertTrue(Files.exists(path("a.org")));
  }

  /** Every line that can be dragged says where its commands are, and has them in its menu. */
  @Test
  void theLinesSayHowTheKeyboardMovesThem() {
    open("");
    pin("a.org", "work/plan.org");
    for (Map.Entry<Key, String> one :
        Map.of(
                note(path("notes/ash.org")), "sidebar.help.file",
                folder(path("work")), "sidebar.help.folder",
                pinned(path("a.org")), "sidebar.help.pinned")
            .entrySet()) {
      Supplier<Node> line = line(one.getKey());
      assertEquals(
          window.messages.text(one.getValue()),
          NoteWindow.fx(() -> line.get().getAccessibleHelp()));
      goTo(one.getKey());
      List<String> menu = menu();
      assertTrue(menu.contains(window.messages.text(CommandId.MOVE_FILE.messageKey())));
      assertEquals(
          one.getKey() instanceof SidebarItem.Pinned,
          menu.contains(window.messages.text(CommandId.MOVE_PIN_DOWN.messageKey())));
    }
  }

  /**
   * The lines above the last one are higher than the list.
   *
   * @param height of the window; at some of them the list does not go to its end by itself
   */
  @ParameterizedTest
  @ValueSource(doubles = {476, 477, 600})
  void theLastLineHasItsMenuWhenItIsOutOfSight(double height) {
    openWith(FEW, "");
    HeadlessFx.run(() -> window.window.stage().setHeight(height));
    HeadlessFx.awaitLayout(window.scene);
    Key tag =
        NoteWindow.fx(() -> {
          Key last = window.workbench.sidebar().rows().getLast().key();
          sidebar().getSelectionModel().selectLast();
          return last;
        });
    HeadlessFx.awaitLayout(window.scene);
    assertTrue(tag instanceof SidebarItem.Tag);
    assertFalse(isInSight(tag));
    assertTrue(menu().contains(window.messages.text("sidebar.tag.only")));
    assertTrue(isInSight(tag));
  }

  /** The groups have the order that the user wants: a file may be the last line. */
  @Test
  void theLastLineIsRenamedWhenItIsOutOfSight() {
    openWith(
        FEW,
        "[ui.sidebar]\ngroups = [\"views\", \"categories\", \"tags\", \"files\", \"notes\"]\n");
    Key last = NoteWindow.fx(() -> window.workbench.sidebar().rows().getLast().key());
    assertTrue(last instanceof SidebarItem.Note);
    for (double height = 460; height < 500; height++) {
      double now = height;
      HeadlessFx.run(() -> {
        window.window.stage().setHeight(now);
        sidebar().scrollTo(0);
      });
      HeadlessFx.awaitLayout(window.scene);
      assertFalse(isInSight(last), "at " + now);
      HeadlessFx.run(() -> window.workbench.sidebar().rename(last, "elm", 3, (_, _) -> {}));
      assertTrue(NoteWindow.fx(() -> field().isFocused()), "at " + now);
      assertTrue(isInSight(last), "at " + now);
      HeadlessFx.type(KeyCode.ESCAPE);
      assertFalse(isRenaming());
    }
  }

  /** Opens the menu of the line with the cursor with the keyboard, and returns its texts. */
  private List<String> menu() {
    HeadlessFx.run(() ->
        lines()
            .fireEvent(
                new ContextMenuEvent(
                    ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, true, null)));
    return NoteWindow.fx(() -> {
      ContextMenu menu =
          (ContextMenu)
              Window.getWindows().stream()
                  .filter(one -> one instanceof ContextMenu && one.isShowing())
                  .findFirst()
                  .orElseThrow();
      List<String> texts =
          menu.getItems().stream()
              .filter(item -> !item.isDisable() && item.getText() != null)
              .map(item -> item.getText())
              .toList();
      menu.hide();
      return texts;
    });
  }

  @ParameterizedTest
  @EnumSource
  void snapshots(Language language) {
    window =
        new NoteWindow(
            files,
            "* TODO Order the seeds\n* TODO Paint the fence\n".getBytes(StandardCharsets.UTF_8),
            "",
            language);
    hold(row(window.list(), "Paint the fence"), place(note(path("notes/ash.org"))));
    assertEquals(List.of("drop-into Ash and its wood"), marks());
    Snapshots.save("sidebar-drag-" + language.name().toLowerCase(Locale.ROOT), window.scene);
    HeadlessFx.type(KeyCode.ESCAPE);
  }
}
