package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.NoteWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ChoiceButton;
import orgami.app.controls.FileChangeSheet;
import orgami.app.controls.UpkeepSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.KeptPlaces;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarItem;
import orgami.app.note.LinkSheet;
import orgami.app.note.NewNoteSheet;
import orgami.app.testing.HeadlessFx;
import orgami.app.views.CalendarPage;
import orgami.app.views.TrashSheet;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.RenameTag;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.When;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * The demonstration of plan/M10.md from its first step to its last, on a copy of the sample with
 * notes beside it. After each step every file of the workspace is what the step asked for, and no
 * other byte has changed: what the operations of the engine make of the sample, which the oracle
 * ties to Emacs, and the lines written out here for the rest.
 */
@ExtendWith(HeadlessFx.class)
class NotebookScenarioTest extends FileWindow {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 4);
  private static final LocalDateTime NOW = TODAY.atTime(9, 30);
  private static final UUID FIRST = UUID.fromString("00000000-0000-4000-8000-000000000001");
  private static final UUID SECOND = UUID.fromString("00000000-0000-4000-8000-000000000002");

  /** What the agenda of today and the projects are to show; {@code %s} is a tag of the sample. */
  private static final String GARDEN =
      """
      * Garden
      ** Greenhouse
      *** Buy the glass :%1$s:
      ** Orchard
      *** TODO Prune the trees
      * TODO Water the beans :%1$s:
      SCHEDULED: <2026-12-03 Thu .+2d/4d>
      :PROPERTIES:
      :STYLE:    habit
      :END:
      * Dates
      %%%%(org-anniversary 2016 12 4) The garden is %%d years old
      """;

  /** A kind of notes, in a folder of its own. */
  private static final String KIND =
      """

      [[notes.kind]]
      name = "Place"
      directory = "places"
      file_name = "{slug}.org"
      template = ["#+title: {title}", "* Way there"]
      """;

  /** Every file as it has to be, by its path with slashes. */
  private Map<String, String> expected = new TreeMap<>();

  private final Messages messages = Messages.load(Messages.Language.ENGLISH);

  /** The identifier that the next note gets. */
  private volatile UUID identifier = FIRST;

  // --- Support ---------------------------------------------------------------

  /** Waits until all the files are as they have to be, and the window has read them. */
  private void awaitFiles(String step) {
    HeadlessFx.waitUntil(step, () -> tree().equals(expected));
    HeadlessFx.waitUntil(
        step + ", read",
        () ->
            window.session.stateProperty().get().content().files().keySet().stream()
                .allMatch(file -> expected.containsKey(slashes(file))));
    HeadlessFx.awaitLayout(window.scene);
    assertEquals(List.of(), window.banners(), step);
  }

  private String slashes(Path file) {
    return files.root().relativize(file).toString().replace('\\', '/');
  }

  private static String drawer(UUID identifier) {
    return ":PROPERTIES:\n:ID:       " + identifier + "\n:END:\n";
  }

  private Preferences preferences() {
    return fx(() -> window.session.stateProperty().get()).preferences();
  }

  private String after(Operation operation, String name, int entry) {
    return Sample.after(operation, preferences(), path(name), expected.get(name), entry, NOW);
  }

  private static List<EntryRow> rows(AgendaListView list) {
    return fx(() ->
        list.listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(EntryRow.class::cast)
            .toList());
  }

  private static List<String> titles(AgendaListView list) {
    return rows(list).stream().map(EntryRow::plainTitle).toList();
  }

  private void awaitReady(AgendaListView list) {
    HeadlessFx.waitUntil("list", () -> list.statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(window.scene);
  }

  private void openView(String name) {
    goTo(new SidebarItem.View(name));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "view", () -> ((Labeled) window.scene.lookup(".view-title")).getText().equals(name));
    awaitReady(window.list());
  }

  private void openPage() {
    window.run(CommandId.SHOW_DAY_NOTE);
    HeadlessFx.waitUntil("page", () -> window.workbench.dayPage().node().getScene() != null);
    HeadlessFx.awaitLayout(window.scene);
  }

  /** Waits until the note editor has a file, outside of the page of a day. */
  private void awaitOpen(String name) {
    HeadlessFx.waitUntil(
        "opened",
        () ->
            window.isEditing()
                && window.workbench.dayPage().node().getScene() == null
                && window.workbench.notes().file().equals(Optional.of(path(name))));
    HeadlessFx.awaitLayout(window.scene);
  }

  private void save() {
    window.run(CommandId.SAVE);
    window.awaitSaved();
  }

  // --- The calendar ------------------------------------------------------------

  private void mouse(EventType<MouseEvent> type, Node target, Point2D point) {
    HeadlessFx.run(() -> {
      Point2D screen = window.scene.getRoot().localToScreen(point);
      target.fireEvent(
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
              type != MouseEvent.MOUSE_RELEASED,
              false,
              false,
              true,
              false,
              type == MouseEvent.MOUSE_PRESSED,
              new PickResult(target, point.getX(), point.getY())));
    });
    HeadlessFx.awaitLayout(window.scene);
  }

  /** The place of an hour of the only day shown, a little below its line. */
  private Point2D hour(int hour) {
    return fx(() -> {
      Node grid = window.workbench.calendar().grid();
      List<Node> lines =
          grid.lookupAll(".hour-line").stream()
              .sorted(Comparator.comparing(Node::getLayoutY))
              .toList();
      double height = lines.get(2).getLayoutY() - lines.get(1).getLayoutY();
      Bounds heading =
          grid.lookupAll(".day-heading").stream()
              .filter(Node::isVisible)
              .findFirst()
              .map(node -> node.localToScene(node.getLayoutBounds()))
              .orElseThrow();
      return new Point2D(
          heading.getCenterX(), lines.getFirst().localToScene(0, 0).getY() + (hour + 0.1) * height);
    });
  }

  private void dragToHour(AgendaListView list, EntryInfo entry, int hour) {
    HeadlessFx.run(() -> assertTrue(list.select(row -> Sample.isOf(row, entry))));
    HeadlessFx.awaitLayout(window.scene);
    Node row =
        fx(() ->
            list.lookupAll(".entry-row").stream()
                .filter(node -> node.isVisible() && node.getAccessibleText() != null)
                .filter(node -> node.getAccessibleText().contains(entry.title()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no row")));
    Point2D from =
        fx(() -> {
          Bounds bounds = row.localToScene(row.getLayoutBounds());
          return new Point2D(bounds.getCenterX(), bounds.getCenterY());
        });
    Point2D to = hour(hour);
    mouse(MouseEvent.MOUSE_PRESSED, row, from);
    mouse(MouseEvent.MOUSE_DRAGGED, row, from.midpoint(to));
    mouse(MouseEvent.MOUSE_DRAGGED, row, to);
    mouse(MouseEvent.MOUSE_RELEASED, row, to);
  }

  /** The day of the small month, in December. */
  private Node day(LocalDate day) {
    return window.scene.getRoot().lookupAll(".month-day").stream()
        .filter(node -> node.getAccessibleText().contains(day.getDayOfMonth() + " December"))
        .findFirst()
        .orElseThrow();
  }

  // --- The scenario ------------------------------------------------------------

  @Test
  void theDemonstrationOfTheNotebook() {
    start();
    writeInTheNoteOfToday();
    dropAnEntryAtTwo();
    goToTomorrow();
    makeAndLinkANote();
    findItAndRenameIt();
    renameATagAndUndoIt();
    filterAnOutline();
    seeTheAgenda();
    putItInTheTrashAndBack();
    awaitFiles("at the end");
  }

  private String tag;

  private void start() {
    files.today = TODAY;
    files.clock = Clock.fixed(Instant.parse(TODAY + "T09:30:00Z"), ZoneOffset.UTC);
    Sample.FIRST.copyTo(files);
    // Identifiers in every entry of a file would hide what a step changes; with links by path, the
    // one to the note has to follow it.
    files.preferences(
        files
                .read(files.preferencesFile())
                .replace("ensure = \"file\"", "ensure = \"never\"")
                .replace("link_with_id = true", "link_with_id = false")
            + KIND);
    files.write("journal/2026-12-01.org", "Frost\n");
    window = new NoteWindow(files, files.demo(), messages);
    HeadlessFx.run(() -> window.workbench.notebook().setIdentifiers(() -> identifier));
    // A tag of the sample, so that more than one file has it.
    tag =
        Sample.entries(window.session)
            .filter(entry -> Sample.path(entry).equals(files.demo()))
            .flatMap(entry -> entry.ownTags().stream())
            .findFirst()
            .orElseThrow();
    files.refresh(window.session, files.write("agenda/garden.org", GARDEN.formatted(tag)));
    expected = tree();
  }

  /** Open today, type a line and a task in the note of the day. */
  private void writeInTheNoteOfToday() {
    openPage();
    assertTrue(window.says(messages.text("note-editor.missing.title")));
    awaitReady(window.workbench.dayPage().agenda().list());
    assertTrue(
        rows(window.workbench.dayPage().agenda().list()).stream()
            .anyMatch(row -> Sample.has(row.entry(), "SCHEDULED", TODAY)));
    awaitFiles("looking makes nothing");

    window.typeKeys("Rain all day");
    HeadlessFx.waitUntil("made", () -> window.text().startsWith(drawer(FIRST)));
    HeadlessFx.type(KeyCode.ENTER);
    window.typeKeys("* TODO Order the seeds");
    save();
    expected.put(
        "journal/2026-12-04.org",
        drawer(FIRST) + "#+title: 2026-12-04\nRain all day\n* TODO Order the seeds\n");
    awaitFiles("the note of today");
  }

  /** Drag an entry of Upcoming onto 14:00. */
  private void dropAnEntryAtTwo() {
    window.run(CommandId.SHOW_DAY);
    CalendarPage calendar = window.workbench.calendar();
    HeadlessFx.waitUntil(
        "calendar", () -> calendar.statusProperty().get() == CalendarPage.Status.READY);
    window.run(CommandId.TOGGLE_ENTRIES_COLUMN);
    HeadlessFx.run(() ->
        NoteWindow.all(window.scene.getRoot())
            .filter(ChoiceButton.class::isInstance)
            .map(ChoiceButton.class::cast)
            .filter(
                button -> messages.text("calendar.column.view").equals(button.getAccessibleText()))
            .findFirst()
            .orElseThrow()
            .getItems()
            .stream()
            .filter(item -> "Upcoming".equals(item.getText()))
            .findFirst()
            .orElseThrow()
            .fire());
    AgendaListView column = window.workbench.column().page().list();
    awaitReady(column);
    EntryInfo entry =
        rows(column).stream()
            .map(EntryRow::entry)
            .filter(one ->
                Sample.path(one).equals(files.demo())
                    && Sample.isOpen(one)
                    && Sample.has(one, "SCHEDULED", TODAY))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no entry of Upcoming"));

    dragToHour(column, entry, 14);
    When two =
        new When(
            OrgDate.of(TODAY),
            Optional.of(new ClockTime(14, 0)),
            Optional.of(new ClockTime(15, 0)));
    Operation schedule =
        new SetDate(
            PlanningKeyword.SCHEDULED,
            two,
            Optional.empty(),
            Optional.empty(),
            new NoteInput.Unasked());
    String demo = after(schedule, "agenda/demo.org", Sample.index(entry));
    assertTrue(demo.contains("SCHEDULED: <2026-12-04 Fri 14:00-15:00"));
    expected.put("agenda/demo.org", demo);
    awaitFiles("dropped at two");
    HeadlessFx.waitUntil(
        "chip",
        () ->
            calendar.grid().lookupAll(".entry-chip").stream()
                .anyMatch(chip ->
                    NoteWindow.isInSight(chip)
                        && chip.getAccessibleText() != null
                        && chip.getAccessibleText().contains("14:00")));
  }

  /** Go to tomorrow from the small month. */
  private void goToTomorrow() {
    openPage();
    HeadlessFx.waitUntil("today", () -> window.text().contains("Rain all day"));
    HeadlessFx.awaitLayout(window.scene);
    assertTrue(fx(() -> day(TODAY).lookup(".day-corner").isVisible()));
    HeadlessFx.click(window.scene, () -> day(TODAY.plusDays(1)));
    HeadlessFx.waitUntil(
        "tomorrow",
        () -> window.text().isEmpty() && window.says(messages.text("note-editor.missing.title")));
    awaitFiles("tomorrow has no note");
  }

  /** Make a note of a kind in a subfolder, link it from the note of the day. */
  private void makeAndLinkANote() {
    identifier = SECOND;
    window.run(CommandId.NEW_NOTE);
    NewNoteSheet sheet = sheet(NewNoteSheet.class);
    HeadlessFx.run(() -> {
      sheet.title().setText("Old mill");
      sheet.kind().getSelectionModel().select(1);
    });
    window.press("notes.new.create");
    window.press("notes.folder.yes");
    expected.put("notes/places", "");
    expected.put("notes/places/old-mill.org", drawer(SECOND) + "#+title: Old mill\n* Way there\n");
    awaitFiles("a note of a kind");
    awaitOpen("notes/places/old-mill.org");

    openPage();
    window.run(CommandId.GO_TODAY);
    HeadlessFx.waitUntil("today", () -> window.text().contains("Rain all day"));
    HeadlessFx.run(() -> {
      window.editor().moveTo(window.text().indexOf("Rain"));
      window.editor().requestFocus();
    });
    window.run(CommandId.LINK_TO_NOTE);
    LinkSheet links = sheet(LinkSheet.class);
    HeadlessFx.run(() -> links.field().setText("old mi"));
    HeadlessFx.waitUntil("found", () -> !links.isSearching());
    window.press("link.sheet.insert");
    HeadlessFx.waitUntil("link", () -> window.text().contains("[Old mill]]"));
    save();
    link("Rain", "[[file:../notes/places/old-mill.org][Old mill]]Rain");
    awaitFiles("the link");
  }

  private void link(String before, String after) {
    expected.compute("journal/2026-12-04.org", (_, text) -> text.replace(before, after));
  }

  /** Find it again by name; rename its file and see the link follow; pin it. */
  private void findItAndRenameIt() {
    HeadlessFx.typeShortcut(KeyCode.P);
    HeadlessFx.awaitLayout(window.scene);
    HeadlessFx.run(() -> ((TextField) window.scene.lookup(".palette-field")).setText("old mill"));
    HeadlessFx.waitUntil("names", () -> !window.window.palette().isSearching());
    HeadlessFx.awaitLayout(window.scene);
    HeadlessFx.type(KeyCode.ENTER);
    awaitOpen("notes/places/old-mill.org");
    awaitFiles("found by its name");

    goTo(new SidebarItem.NoteFolder(path("notes/places")));
    HeadlessFx.type(KeyCode.RIGHT);
    goTo(note(path("notes/places/old-mill.org")));
    HeadlessFx.type(KeyCode.F2);
    type(field(), "watermill");
    FileChangeSheet change = sheet(FileChangeSheet.class);
    assertTrue(window.says("One link will change in one file."));
    HeadlessFx.run(() -> change.change().setSelected(false));
    HeadlessFx.type(KeyCode.ENTER);
    expected.put("notes/places/watermill.org", expected.remove("notes/places/old-mill.org"));
    link("old-mill.org", "watermill.org");
    awaitFiles("the link follows");

    goTo(note(path("notes/places/watermill.org")));
    window.run(CommandId.PIN);
    HeadlessFx.waitUntil(
        "pinned",
        () ->
            window.window.placesProperty().get().pinned().stream()
                .map(KeptPlaces.Place::file)
                .toList()
                .equals(List.of(path("notes/places/watermill.org"))));
    assertTrue(
        fx(() -> window.workbench.sidebar().rows()).stream()
            .anyMatch(row -> row.key() instanceof SidebarItem.Pinned));
    awaitFiles("a pin is not in the files");
  }

  /** Rename a tag in every file and undo it. */
  private void renameATagAndUndoIt() {
    final Map<String, String> before = new TreeMap<>(expected);
    // Not while a note is open: its text might have the tag.
    openView("Today");
    window.run(CommandId.RENAME_TAG);
    UpkeepSheet sheet = sheet(UpkeepSheet.class);
    HeadlessFx.run(() -> {
      sheet.word().setValue(tag);
      sheet.name().setText("renamed");
    });
    HeadlessFx.awaitLayout(window.scene);
    window.press("upkeep.rename-tag.yes");
    for (String name : List.of("agenda/demo.org", "agenda/garden.org")) {
      expected.put(name, after(new RenameTag(tag, "renamed"), name, 0));
      assertFalse(expected.get(name).equals(before.get(name)));
    }
    awaitFiles("the tag has another name");
    window.run(CommandId.UNDO);
    expected = before;
    awaitFiles("one step back");
  }

  /** Filter the outline of a file by a keyword. */
  private void filterAnOutline() {
    List<EntryInfo> wanted =
        Sample.entries(window.session)
            .filter(entry ->
                Sample.path(entry).equals(files.demo())
                    && entry.keyword().equals(Optional.of("TODO")))
            .toList();
    assertFalse(wanted.isEmpty(), "entries with the keyword");
    HeadlessFx.run(() -> window.workbench.openFile(files.demo()));
    AgendaListView outline = window.workbench.outline().outline().list();
    awaitReady(outline);
    window.run(CommandId.FILTER_BY_KEYWORD);
    HeadlessFx.run(
        () -> ((TextField) window.scene.lookup(".outline-filter .text-field")).appendText("TODO"));
    HeadlessFx.waitUntil(
        "filtered",
        () ->
            outline.statusProperty().get() == AgendaListView.Status.READY
                && found(outline).equals(wanted.stream().map(EntryInfo::line).toList()));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil(
        "whole",
        () -> rows(outline).stream().noneMatch(row -> row.branch().orElseThrow().context()));
    awaitFiles("a filter changes nothing");
  }

  /** The lines of the entries that are found, without those above them. */
  private static List<Integer> found(AgendaListView outline) {
    List<Integer> lines = new ArrayList<>();
    for (EntryRow row : rows(outline)) {
      if (!row.branch().orElseThrow().context()) {
        lines.add(row.entry().line());
      }
    }
    return lines;
  }

  /** See a habit, a stuck project and an anniversary in the agenda. */
  private void seeTheAgenda() {
    openView("Today");
    EntryRow beans =
        rows(window.list()).stream()
            .filter(row -> row.plainTitle().equals("Water the beans"))
            .findFirst()
            .orElseThrow();
    assertTrue(beans.habit().isPresent());
    assertTrue(titles(window.list()).contains("The garden is 10 years old"));
    openView("Stuck Projects");
    assertTrue(titles(window.list()).contains("Greenhouse"));
    assertFalse(titles(window.list()).contains("Orchard"));
    awaitFiles("the agenda changes nothing");
  }

  /** Put a note in the trash and restore it. */
  private void putItInTheTrashAndBack() {
    String name = "notes/places/watermill.org";
    final String text = expected.remove(name);
    goTo(note(path(name)));
    HeadlessFx.typeShortcut(KeyCode.BACK_SPACE);
    HeadlessFx.waitUntil("asked", () -> window.says("One link will lead nowhere in one file."));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("gone", () -> !has(note(path(name))));
    awaitFiles("in the trash");

    window.run(CommandId.SHOW_TRASH);
    TrashSheet sheet = sheet(TrashSheet.class);
    HeadlessFx.waitUntil("listed", () -> sheet.list().getItems().size() == 1);
    HeadlessFx.awaitLayout(window.scene);
    window.press("trash.restore");
    HeadlessFx.waitUntil("empty", () -> sheet.list().getItems().isEmpty());
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> find(TrashSheet.class).isEmpty());
    expected.put(name, text);
    awaitFiles("restored");
    HeadlessFx.waitUntil("shown", () -> has(note(path(name))));
  }
}
