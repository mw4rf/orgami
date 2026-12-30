package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.command.CommandId;
import orgami.app.command.PaletteItem;
import orgami.app.controls.FileChangeSheet;
import orgami.app.controls.FolderSheet;
import orgami.app.model.Banner;
import orgami.app.model.KeptPlaces;
import orgami.app.model.SidebarItem;
import orgami.app.note.Passage;
import orgami.app.session.SessionProblem;
import orgami.app.testing.HeadlessFx;
import orgami.store.MirrorDrive;

/**
 * Where a file could be lost: a note that is open while its folder moves, and what stops midway.
 */
@ExtendWith(HeadlessFx.class)
class FilesUnderWayTest extends FileWindow {
  /** The files of a session that works on a drive in memory. */
  private MirrorDrive drive;

  private void openOnDrive() throws IOException {
    files.write("a.org", "* One\n[[file:notes/ash.org]]\n");
    drive = new MirrorDrive(files.root(), files.data());
    files.opening = drive::open;
  }

  private Map<String, String> onDrive() {
    return drive.tree(files.root());
  }

  private void edit(Path file) {
    HeadlessFx.run(() ->
        window.workbench.edit(
            Passage.wholeFile(
                window.session.stateProperty().get().content().outline(file).orElseThrow())));
    HeadlessFx.waitUntil("editor", window::isEditing);
    HeadlessFx.awaitLayout(window.scene);
  }

  private void pin(Path file) {
    HeadlessFx.run(() -> {
      KeptPlaces places = window.window.placesProperty().get();
      window
          .window
          .placesProperty()
          .set(places.pin(new KeptPlaces.Place(file, KeptPlaces.Opening.OUTLINE)));
    });
  }

  private List<Path> pinned() {
    return NoteWindow.fx(() ->
        window.window.placesProperty().get().pinned().stream()
            .map(KeptPlaces.Place::file)
            .toList());
  }

  private List<Path> recent() {
    return NoteWindow.fx(() ->
        window.window.placesProperty().get().recent().stream()
            .map(KeptPlaces.Place::file)
            .toList());
  }

  private Optional<Path> inEditor() {
    return NoteWindow.fx(() -> window.workbench.notes().file());
  }

  private Optional<WindowState.Shown> shown() {
    return NoteWindow.fx(() -> window.window.shownProperty().get());
  }

  private void awaitInEditor(Path file) {
    HeadlessFx.waitUntil("note", () -> inEditor().equals(Optional.of(file)));
    assertTrue(window.isEditing());
    assertFalse(NoteWindow.fx(() -> window.workbench.notes().isGone()));
  }

  private void awaitCurrent(SidebarItem.Key key) {
    HeadlessFx.waitUntil("selected", () -> current().equals(Optional.of(key)));
  }

  /** Types into the open note, saves, and looks at all the names there are. */
  private void assertSavedOnlyIn(String name, String before, String after) {
    Map<String, String> wanted = new TreeMap<>(tree());
    String text = wanted.get(name);
    assertTrue(text.contains(before), name);
    wanted.put(name, text.replace(before, after));
    window.replace(before, after);
    window.run(CommandId.SAVE);
    window.awaitSaved();
    awaitTree(wanted);
    assertEquals(List.of(), window.banners());
  }

  // --- A note that is open while its folder gets another path ----------------

  @Test
  void anOpenNoteFollowsItsFolderThatIsRenamed() {
    open("");
    Path old = path("work/plan.org");
    Path now = path("projects/plan.org");
    pin(old);
    HeadlessFx.run(() -> window.workbench.openFile(old));
    HeadlessFx.waitUntil(
        "outline", () -> shown().equals(Optional.of(new WindowState.ShownFile(old))));
    HeadlessFx.waitUntil("recent", () -> recent().contains(old));
    edit(old);
    goTo(folder(path("work")));
    HeadlessFx.type(KeyCode.F2);
    type(field(), "projects");
    awaitFile("projects/plan.org");

    awaitInEditor(now);
    awaitCurrent(folder(path("projects")));
    assertEquals(Optional.of(new WindowState.ShownFile(now)), shown());
    assertEquals(List.of(now), pinned());
    assertTrue(recent().contains(now));
    assertFalse(recent().contains(old));
    assertSavedOnlyIn("projects/plan.org", "* Plan", "* Scheme");
    assertFalse(Files.exists(path("work")));
  }

  /** The move changes the text of the open note too, since its links are relative. */
  @Test
  void anOpenNoteFollowsItsFolderThatIsMovedToAnother() {
    open("");
    Path now = path("notes/work/plan.org");
    edit(path("work/plan.org"));
    goTo(folder(path("work")));
    window.run(CommandId.MOVE_FILE);
    FolderSheet folders = sheet(FolderSheet.class);
    HeadlessFx.run(() -> folders.field().setText("notes"));
    HeadlessFx.type(KeyCode.ENTER);
    sheet(FileChangeSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("notes/work/plan.org");

    awaitInEditor(now);
    awaitCurrent(folder(path("notes/work")));
    String moved = "* Plan\n[[file:../tall-trees.org::*Leaves][leaves]]\n";
    HeadlessFx.waitUntil("text", () -> window.text().equals(moved));
    assertSavedOnlyIn("notes/work/plan.org", "* Plan", "* Scheme");
    assertFalse(Files.exists(path("work")));
  }

  @Test
  void theNoteOfTheDayFollowsItsFolder() {
    String name = files.today + ".org";
    files.write("journal/" + name, "Rain in the morning\n");
    open("");
    window.run(CommandId.SHOW_DAY_NOTE);
    Path old = path("journal").resolve(name);
    HeadlessFx.waitUntil("note", () -> inEditor().equals(Optional.of(old)));
    Optional<WindowState.Shown> day = shown();
    assertTrue(day.orElseThrow() instanceof WindowState.ShownNote);
    goTo(folder(path("journal")));
    window.run(CommandId.RENAME_FILE);
    type(field(), "diary");
    sheet(FileChangeSheet.class);
    assertTrue(window.says("notes.daily.directory"), "the next day is still made there");
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("diary/" + name);

    Path now = path("diary").resolve(name);
    HeadlessFx.waitUntil("note", () -> inEditor().equals(Optional.of(now)));
    assertEquals(day, shown());
    assertSavedOnlyIn("diary/" + name, "Rain", "Snow");
    assertFalse(Files.exists(path("journal")));
  }

  @Test
  void undoBringsBackTheSelectionTheOpenNoteAndThePins() {
    open("");
    Path old = path("notes/ash.org");
    Path now = path("notes/elm.org");
    pin(old);
    edit(old);
    Map<String, String> before = tree();
    goTo(note(old));
    HeadlessFx.type(KeyCode.F2);
    type(field(), "elm");
    sheet(FileChangeSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("notes/elm.org");
    awaitInEditor(now);
    awaitCurrent(note(now));
    assertEquals(List.of(now), pinned());

    // The keyboard is in the sidebar: in the editor, Undo is that of its text.
    window.run(CommandId.UNDO);
    awaitFile("notes/ash.org");
    awaitTree(before);
    awaitInEditor(old);
    awaitCurrent(note(old));
    assertEquals(List.of(old), pinned());
    assertSavedOnlyIn("notes/ash.org", "See", "Look at");
    assertFalse(Files.exists(now));
  }

  @Test
  void anOpenNoteFollowsItsFolderToAnotherVolume() throws IOException {
    openOnDrive();
    drive.putVolume(path("empty"));
    open("");
    Map<String, String> before = onDrive();
    edit(path("work").resolve("plan.org"));
    goTo(folder(path("work")));
    window.run(CommandId.MOVE_FILE);
    FolderSheet folders = sheet(FolderSheet.class);
    HeadlessFx.run(() -> folders.field().setText("empty"));
    HeadlessFx.type(KeyCode.ENTER);
    sheet(FileChangeSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    awaitFile("empty/work/plan.org");
    awaitInEditor(path("empty").resolve("work").resolve("plan.org"));
    awaitCurrent(folder(path("empty").resolve("work")));
    assertFalse(onDrive().containsKey("work"));

    window.run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> onDrive().equals(before));
    awaitInEditor(path("work").resolve("plan.org"));
  }

  // --- A note that is open while its folder goes to the trash ------------------

  private Gate reading;
  private Gate working;

  /** What is kept back would keep the session from closing. */
  @AfterEach
  void letGo() {
    if (reading != null) {
      reading.open();
      working.open();
    }
  }

  private void trash(Path folder) {
    goTo(folder(folder));
    window.run(CommandId.TRASH_FILE);
    HeadlessFx.waitUntil(
        "asked", () -> window.says(window.messages.text("files.trash.folder.text")));
  }

  @Test
  void theOpenNoteOfAFolderIsClosedWithItWhateverIsUnderWay() {
    files.loader = reading = new Gate(files.loader);
    files.work = working = new Gate(files.work);
    open("");
    Path plan = path("work").resolve("plan.org");
    Map<String, String> before = tree();
    pin(plan);
    edit(plan);
    trash(path("work"));
    // The files are read again and the sidebar is counted while the folder goes.
    reading.close();
    working.close();
    files.write("a.org", before.get("a.org") + "More\n");
    window.session.refresh();
    HeadlessFx.waitUntil("reading", reading::hasWaiting);
    HeadlessFx.type(KeyCode.ENTER);
    reading.letThrough();
    HeadlessFx.waitUntil("gone", () -> !Files.exists(path("work")));
    reading.open();
    HeadlessFx.waitUntil("closed", () -> !window.isEditing());
    working.open();
    HeadlessFx.waitUntil("trashed", () -> !has(folder(path("work"))));
    assertEquals(List.of(), window.banners());
    files.write("a.org", before.get("a.org"));
    window.session.refresh();

    window.run(CommandId.UNDO);
    awaitTree(before);
    awaitFile("work/plan.org");
    HeadlessFx.waitUntil("back", () -> has(folder(path("work"))));
    assertEquals(List.of(plan), pinned());
    edit(plan);
    assertSavedOnlyIn("work/plan.org", "* Plan", "* Scheme");
  }

  @Test
  void aFolderGoesToATrashOnAnotherVolumeAndBack() throws IOException {
    openOnDrive();
    drive.putVolume(files.data());
    open("");
    Map<String, String> before = onDrive();
    edit(path("work").resolve("plan.org"));
    trash(path("work"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("gone", () -> !onDrive().containsKey("work"));
    HeadlessFx.waitUntil("closed", () -> !window.isEditing());
    HeadlessFx.waitUntil("trashed", () -> !has(folder(path("work"))));
    window.run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> onDrive().equals(before));
    awaitFile("work/plan.org");
    assertEquals(List.of(), window.banners());
  }

  @Test
  void aTextThatIsNotSavedKeepsItsFolder() {
    open("");
    Path plan = path("work").resolve("plan.org");
    edit(plan);
    window.replace("* Plan", "* Scheme");
    goTo(folder(path("work")));
    assertEquals(window.messages.text("files.reason.unsaved"), reason(CommandId.TRASH_FILE));
    HeadlessFx.typeShortcut(KeyCode.BACK_SPACE);
    window.awaitSaid("files.reason.unsaved");
    assertTrue(Files.exists(plan));
    window.run(CommandId.SAVE);
    window.awaitSaved();
  }

  // --- What stops midway -----------------------------------------------------

  @Test
  void aCommandThatIsHalfDoneIsToldAndUndone() throws IOException {
    openOnDrive();
    open("");
    Path ash = path("notes/ash.org");
    Map<String, String> before = onDrive();
    edit(ash);
    goTo(note(ash));
    HeadlessFx.type(KeyCode.F2);
    type(field(), "elm");
    sheet(FileChangeSheet.class);
    drive.refuseNames();
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("told", () -> !window.banners().isEmpty());

    Banner banner = window.banners().getFirst();
    assertEquals(Banner.Tone.UNCONFIRMED, banner.tone());
    assertEquals(window.messages.text("files.half.title", "notes/ash.org"), banner.title());
    assertTrue(banner.text().contains(window.messages.text("files.half.text")), banner.text());
    Map<String, String> half = new TreeMap<>(before);
    half.put("a.org", "* One\n[[file:notes/elm.org]]\n");
    assertEquals(half, onDrive());
    awaitInEditor(ash);
    awaitCurrent(note(ash));

    drive.heal();
    window.run(CommandId.UNDO);
    HeadlessFx.waitUntil("undone", () -> onDrive().equals(before));
    awaitInEditor(ash);
    awaitCurrent(note(ash));
  }

  /** Neither the first one nor its copy can be removed: nobody knows which one is meant. */
  @Test
  void aFileThatIsInTwoPlacesIsToldNowAndAtTheNextStart() throws IOException {
    openOnDrive();
    drive.putVolume(path("empty"));
    open("");
    Path old = path("notes/ash.org");
    Path copy = path("empty/ash.org");
    edit(old);
    goTo(note(old));
    window.run(CommandId.MOVE_FILE);
    FolderSheet folders = sheet(FolderSheet.class);
    HeadlessFx.run(() -> folders.field().setText("empty"));
    HeadlessFx.type(KeyCode.ENTER);
    sheet(FileChangeSheet.class);
    drive.refuseRemoving(old, copy);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("told", () -> !window.banners().isEmpty());

    assertEquals(Banner.Tone.UNCONFIRMED, window.banners().getFirst().tone());
    Map<String, String> both = onDrive();
    assertTrue(both.containsKey("notes/ash.org") && both.containsKey("empty/ash.org"));
    // The note stays on a file that exists, and so does the selection.
    Path open = inEditor().orElseThrow();
    assertTrue(List.of(old, copy).contains(open));
    assertFalse(NoteWindow.fx(() -> window.workbench.notes().isGone()));
    assertEquals(Optional.of(note(open)), current());
    assertTrue(window.isEnabled(CommandId.UNDO));

    window.close();
    drive.heal();
    window = new NoteWindow(files, path("a.org"), window.messages);
    HeadlessFx.waitUntil(
        "told again",
        () ->
            NoteWindow.fx(() ->
                window.session.stateProperty().get().problems().stream()
                    .anyMatch(one -> one.kind() == SessionProblem.Kind.FILE_IN_BOTH_PLACES)));
    window.awaitSaid("session.problem.file-in-both-places.title");
    assertEquals(both, onDrive());
  }

  // --- What is refused -------------------------------------------------------

  @Test
  void anotherOrgamiThatHasTheDataStopsEachCommand() throws IOException {
    long process = ProcessHandle.current().pid();
    files.write(
        files.data().resolve("instance-0000000001.lock"),
        (process + " -\n").getBytes(StandardCharsets.UTF_8));
    open("");
    awaitProblem(SessionProblem.Kind.OTHER_INSTANCE);
    assertNothingStarts(
        window.messages.text("session.problem.other-instance.text", Long.toString(process)));
  }

  @Test
  void writesThatAreBlockedStopEachCommand() throws IOException {
    openOnDrive();
    drive.refuseCreating(files.data());
    open("");
    awaitProblem(SessionProblem.Kind.WRITES_BLOCKED);
    String detail =
        NoteWindow.fx(() ->
            window.session.stateProperty().get().problems().stream()
                .filter(one -> one.kind() == SessionProblem.Kind.WRITES_BLOCKED)
                .findFirst()
                .orElseThrow()
                .detail());
    assertNothingStarts(window.messages.text("session.problem.writes-blocked.text", detail));
  }

  private void awaitProblem(SessionProblem.Kind kind) {
    HeadlessFx.waitUntil(
        "problem",
        () ->
            NoteWindow.fx(() ->
                window.session.stateProperty().get().problems().stream()
                    .anyMatch(one -> one.kind() == kind)));
  }

  private void assertNothingStarts(String reason) {
    Map<String, String> before = tree();
    goTo(note(path("notes/ash.org")));
    List<PaletteItem> palette = NoteWindow.fx(() -> window.window.paletteItems());
    List<MenuItem> menu = menu();
    for (CommandId id :
        Stream.concat(FileActions.MAKING.stream(), FileActions.CHANGING.stream()).toList()) {
      assertEquals(reason, reason(id));
      String title = window.messages.text(id.messageKey());
      PaletteItem item =
          palette.stream().filter(one -> one.title().equals(title)).findFirst().orElseThrow();
      assertFalse(item.available(), title);
      assertEquals(Optional.of(reason), item.reason());
      assertTrue(
          menu.stream()
              .filter(one -> title.equals(one.getText()))
              .findFirst()
              .orElseThrow()
              .isDisable(),
          title);
    }
    HeadlessFx.type(KeyCode.F2);
    assertFalse(isRenaming());
    HeadlessFx.waitUntil("said", () -> window.says(reason));
    HeadlessFx.typeShortcut(KeyCode.BACK_SPACE);
    HeadlessFx.awaitLayout(window.scene);
    assertFalse(window.says(window.messages.text("files.trash.text")));
    assertEquals(before, tree());
  }

  /** Opens the menu of the line with the cursor, and closes it again. */
  private List<MenuItem> menu() {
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
      List<MenuItem> items = List.copyOf(menu.getItems());
      menu.hide();
      return items;
    });
  }
}
