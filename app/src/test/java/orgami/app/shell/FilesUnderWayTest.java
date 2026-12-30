package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.PaletteItem;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.FileChangeSheet;
import orgami.app.controls.FolderSheet;
import orgami.app.model.Banner;
import orgami.app.model.KeptPlaces;
import orgami.app.model.SidebarItem;
import orgami.app.note.Passage;
import orgami.app.session.SessionProblem;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.Change;
import orgami.app.write.SelectedEntry;
import orgami.store.FileCommand;
import orgami.store.FileOperation;
import orgami.store.FilePreview;
import orgami.store.MirrorDrive;
import orgami.store.Refusal;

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
    assertEquals(
        window.messages.text("files.half.title", TestWorkspace.shown("notes/ash.org")),
        banner.title());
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

  /** Leaves a file in two places, as the end of another session. */
  private void leaveInTwoPlaces() throws IOException {
    openWithVolume();
    edit(path("notes/ash.org"));
    moveInTwoPlaces("notes/ash.org");
    window.close();
    drive.heal();
  }

  private void openWithVolume() throws IOException {
    openOnDrive();
    drive.putVolume(path("empty"));
    open("");
  }

  /** Moves a file to the other volume, where neither it nor its copy can be removed. */
  private void moveInTwoPlaces(String name) {
    Path old = path(name);
    Path copy = path("empty").resolve(old.getFileName());
    int before = problems().size();
    goTo(note(old));
    window.run(CommandId.MOVE_FILE);
    FolderSheet folders = sheet(FolderSheet.class);
    HeadlessFx.run(() -> folders.field().setText("empty"));
    HeadlessFx.type(KeyCode.ENTER);
    sheet(FileChangeSheet.class);
    drive.refuseRemoving(old, copy);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("told", () -> problems().size() > before);
    HeadlessFx.waitUntil(
        "said",
        () -> window.banners().stream().anyMatch(one -> one.tone() == Banner.Tone.UNCONFIRMED));
  }

  /** Follows the only banner, the one that has just said what happened. */
  private void showFromTheBanner() {
    List<Banner> banners = window.banners();
    assertEquals(1, banners.size(), banners::toString);
    assertEquals(Banner.Tone.UNCONFIRMED, banners.getFirst().tone());
    HeadlessFx.run(button(window.messages.text("banner.problems.show"))::fire);
    HeadlessFx.awaitLayout(window.scene);
    assertEquals(List.of(), window.banners());
  }

  private Button button(String text) {
    return NoteWindow.fx(() ->
        window.scene.getRoot().lookupAll(".button").stream()
            .map(Button.class::cast)
            .filter(one -> text.equals(one.getText()))
            .findFirst()
            .orElseThrow());
  }

  private List<Button> checkedButtons() {
    return NoteWindow.fx(() ->
        window.scene.getRoot().lookupAll(".problem-checked").stream()
            .map(Button.class::cast)
            .toList());
  }

  /** Opens the window again, and the page of the problems from the banner that tells of them. */
  private void openProblems() throws IOException {
    window = new NoteWindow(files, path("a.org"), window.messages);
    HeadlessFx.waitUntil("told", () -> !window.banners().isEmpty());
    HeadlessFx.run(window.banners().getFirst().actions().getFirst().run());
    HeadlessFx.awaitLayout(window.scene);
  }

  private List<SessionProblem.Kind> problems() {
    return NoteWindow.fx(() ->
        window.session.stateProperty().get().problems().stream()
            .map(SessionProblem::kind)
            .toList());
  }

  private void awaitRefused(FileOperation operation, boolean refused) {
    AtomicReference<FilePreview> answer = new AtomicReference<>();
    HeadlessFx.run(
        () -> window.session.writer().rehearseFiles(FileCommand.of(operation), answer::set));
    HeadlessFx.waitUntil("rehearsed", () -> answer.get() != null);
    if (refused) {
      assertEquals(
          List.of(Refusal.Plain.LEFT_OPEN),
          assertInstanceOf(FilePreview.Refused.class, answer.get()).reasons());
    } else {
      assertInstanceOf(FilePreview.Change.class, answer.get());
    }
  }

  private FileOperation trashNotes() {
    Path folder = path("notes");
    return new FileOperation.TrashFolder(
        folder,
        FileOperation.seen(
            NoteWindow.fx(() -> window.session.stateProperty().get().content().files()), folder),
        false);
  }

  /** The user has looked at it: that is all that orgami needs to know. */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void whatWasLookedAtIsToldNoMore(boolean changed) throws IOException {
    leaveInTwoPlaces();
    if (changed) {
      drive.write(path("notes/ash.org"), "* One\n");
      drive.write(path("empty/ash.org"), "* Other\n");
    }
    SessionProblem.Kind kind =
        changed
            ? SessionProblem.Kind.WRITE_CHANGED_ELSEWHERE
            : SessionProblem.Kind.FILE_IN_BOTH_PLACES;
    openProblems();
    awaitProblem(kind);
    window.awaitSaid("problems.checked.text");
    HeadlessFx.awaitLayout(window.scene);
    Snapshots.save("problem-checked-" + (changed ? "changed" : "twice"), window.scene);
    Map<String, String> before = onDrive();
    awaitRefused(trashNotes(), true);

    window.press("problems.checked");
    HeadlessFx.waitUntil("told no more", () -> problems().isEmpty());
    HeadlessFx.waitUntil(
        "page left",
        () -> !window.says(window.messages.text("session.problem." + kind.key() + ".title")));
    assertEquals(List.of(), window.banners());
    assertEquals(before, onDrive());
    awaitRefused(trashNotes(), false);

    window.close();
    window = new NoteWindow(files, path("a.org"), window.messages);
    awaitRefused(trashNotes(), false);
    assertEquals(List.of(), problems());
    assertEquals(before, onDrive());
  }

  /** What is refused because of it leads to a page that has it, without a restart. */
  @Test
  void aMoveLeftInTwoPlacesIsOnThePageAtOnce() throws IOException {
    openWithVolume();
    moveInTwoPlaces("notes/ash.org");
    drive.heal();
    assertEquals(List.of(SessionProblem.Kind.FILE_IN_BOTH_PLACES), problems());
    Map<String, String> before = onDrive();
    awaitRefused(trashNotes(), true);

    assertEquals(1, window.banners().size());
    goTo(folder(path("notes")));
    window.run(CommandId.TRASH_FILE);
    window.awaitSaid("write.reason.left-open");
    Snapshots.save("problem-of-this-session", window.scene);
    assertEquals(before, onDrive());

    HeadlessFx.run(button(window.messages.text("banner.problems.show"))::fire);
    window.awaitSaid("session.problem.file-in-both-places.title");
    window.press("problems.checked");
    HeadlessFx.waitUntil("told no more", () -> problems().isEmpty());
    HeadlessFx.waitUntil(
        "page left",
        () -> !window.says(window.messages.text("session.problem.file-in-both-places.title")));
    assertEquals(before, onDrive());
    trash(path("notes"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("gone", () -> !onDrive().containsKey("notes"));

    window.close();
    window = new NoteWindow(files, path("a.org"), window.messages);
    awaitRefused(new FileOperation.CreateFolder(path("later")), false);
    assertEquals(List.of(), problems());
    assertEquals(List.of(), window.banners());
  }

  /** Told at the start and met again, it is one case; one of the two places ends it as well. */
  @Test
  void aCaseIsOnThePageOnceAndGoesWhenOnePlaceDoes() throws IOException {
    leaveInTwoPlaces();
    openProblems();
    moveInTwoPlaces("notes/tall-trees.org");
    drive.heal();
    assertEquals(
        List.of(SessionProblem.Kind.FILE_IN_BOTH_PLACES, SessionProblem.Kind.FILE_IN_BOTH_PLACES),
        problems());
    HeadlessFx.waitUntil("both", () -> checkedButtons().size() == 2);

    goTo(note(path("notes/ash.org")));
    window.run(CommandId.TRASH_FILE);
    sheet(ConfirmSheet.class);
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("one left", () -> problems().size() == 1);
    assertTrue(
        NoteWindow.fx(() ->
            window
                .session
                .stateProperty()
                .get()
                .problems()
                .getFirst()
                .detail()
                .contains("tall-trees.org")));
  }

  @Test
  void aFileChangedElsewhereIsOnThePageAtOnce() throws IOException {
    openOnDrive();
    open("");
    Path plan = path("work").resolve("plan.org");
    SelectedEntry entry =
        NoteWindow.fx(() ->
            new SelectedEntry(
                window
                    .session
                    .stateProperty()
                    .get()
                    .content()
                    .outline(plan)
                    .orElseThrow()
                    .entries()
                    .getFirst()));
    drive.overwriteOnceReplaced(plan, "* Foreign\n");
    window.session.writer().submit(Change.title(entry, "Scheme"), _ -> {});
    awaitProblem(SessionProblem.Kind.WRITE_CHANGED_ELSEWHERE);
    HeadlessFx.waitUntil("told", () -> !window.banners().isEmpty());
    showFromTheBanner();
    window.press("problems.checked");
    HeadlessFx.waitUntil("told no more", () -> problems().isEmpty());
    assertEquals("* Foreign\n", onDrive().get("work/plan.org"));

    window.close();
    window = new NoteWindow(files, path("a.org"), window.messages);
    awaitRefused(new FileOperation.CreateFolder(path("later")), false);
    assertEquals(List.of(), problems());
  }

  private void leaveTwoCases() throws IOException {
    openWithVolume();
    moveInTwoPlaces("notes/ash.org");
    drive.heal();
    moveInTwoPlaces("notes/tall-trees.org");
    window.close();
    drive.heal();
    window = new NoteWindow(files, path("a.org"), window.messages);
    HeadlessFx.waitUntil("told", () -> !window.banners().isEmpty());
    window.press("banner.problems.show");
    HeadlessFx.waitUntil("both", () -> checkedButtons().size() == 2);
  }

  @Test
  void theNextCaseHasTheKeyboardOnceOneIsEnded() throws IOException {
    leaveTwoCases();
    HeadlessFx.run(checkedButtons().getFirst()::requestFocus);
    HeadlessFx.type(KeyCode.SPACE);
    HeadlessFx.waitUntil("one left", () -> problems().size() == 1);
    HeadlessFx.waitUntil("one button", () -> checkedButtons().size() == 1);
    HeadlessFx.waitUntil(
        "focus", () -> NoteWindow.fx(() -> checkedButtons().getFirst().isFocused()));
    HeadlessFx.type(KeyCode.SPACE);
    HeadlessFx.waitUntil("none left", () -> problems().isEmpty());
  }

  @Test
  void theBannerDoesNotComeBackWhileOthersRemain() throws IOException {
    leaveTwoCases();
    assertEquals(List.of(), window.banners());
    HeadlessFx.run(checkedButtons().getFirst()::fire);
    HeadlessFx.waitUntil("one left", () -> checkedButtons().size() == 1);
    assertEquals(1, problems().size());
    assertEquals(List.of(), window.banners());
  }

  @Test
  void aWordThatCannotBeKeptIsSaidToBeLost() throws IOException {
    leaveInTwoPlaces();
    openProblems();
    window.awaitSaid("problems.checked.text");
    drive.refuseCreating(files.data());
    window.press("problems.checked");
    window.awaitSaid("problems.checked.failed");
    assertEquals(List.of(SessionProblem.Kind.FILE_IN_BOTH_PLACES), problems());
  }

  @Test
  void aDryRunKeepsNoWordOfTheUser() throws IOException {
    leaveInTwoPlaces();
    open("[safety]\ndry_run = true\n");
    HeadlessFx.waitUntil("told", () -> !window.banners().isEmpty());
    HeadlessFx.run(window.banners().getFirst().actions().getFirst().run());
    window.awaitSaid("problems.checked.dry-run");
    assertTrue(NoteWindow.fx(() -> window.scene.getRoot().lookup(".problem-checked").isDisabled()));
    SessionProblem problem =
        NoteWindow.fx(() -> window.session.stateProperty().get().problems().getFirst());
    AtomicReference<Boolean> ended = new AtomicReference<>();
    window.session.settle(problem, ended::set);
    HeadlessFx.waitUntil("answered", () -> ended.get() != null);
    assertFalse(ended.get());
    assertEquals(List.of(SessionProblem.Kind.FILE_IN_BOTH_PLACES), problems());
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
