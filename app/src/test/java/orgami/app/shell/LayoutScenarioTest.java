package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.calendar.Period;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
import orgami.engine.preferences.InterfacePreferences.Layout;

/** The demonstration of plan/M11.md from its first step to its last, in one window. */
@ExtendWith(HeadlessFx.class)
class LayoutScenarioTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  private static final String HOUSE =
      """
      * Breakfast with the neighbours
      <2026-12-02 Wed 08:00-09:00>
      * TODO Call the carpenter about the shed
      SCHEDULED: <2026-12-02 Wed 09:30-10:00>
      * TODO Water the plants in the hall
      SCHEDULED: <2026-12-02 Wed>
      * TODO Paint the shutters of the garden house
      * TODO Return the ladder
      """;

  private static final String PREFERENCES =
      """
      # The window
      [ui]
      theme = "light"

      [notes]
      file_id = false

      [[capture.template]]
      name = "Task"
      key = "t"
      target = { file = "house.org" }
      keyword = "TODO"

      [workspace]
      roots = [%s]
      """;

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Path house;
  private EntryWindow at;

  /** The preferences before the first step. */
  private String chosen;

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    files.layout = Optional.empty();
    files.clock = Clock.fixed(Instant.parse("2026-12-02T09:10:00Z"), ZoneOffset.UTC);
    house = files.write("house.org", HOUSE);
    chosen = PREFERENCES.formatted(TestWorkspace.quoted(files.root())) + EntryWindow.ALL;
    files.preferences(chosen.replace("[ui]\n", "[ui]\nlayout = \"panes\"\n"));
    at = EntryWindow.opened(files, messages);
  }

  private void awaitHouse(String before, String expected) {
    HeadlessFx.waitUntil("change", () -> !files.read(house).equals(before));
    assertEquals(expected, files.read(house));
    // The window has it too.
    HeadlessFx.waitUntil(
        "state",
        () ->
            at.session.stateProperty().get().content().outline(house).stream()
                .anyMatch(one -> one.file().document().text().equals(expected)));
    HeadlessFx.awaitLayout(at.scene);
  }

  /** The layout is the only thing that the preferences have beside those of the user. */
  private void awaitLayoutWritten(Layout layout) {
    TestWorkspace.await(at.session, state -> state.preferences().ui().layout() == layout);
    HeadlessFx.awaitLayout(at.scene);
    String text = files.read(files.preferencesFile());
    String line = "layout = \"" + layout.word() + "\"\n";
    assertTrue(text.contains(line), text);
    assertEquals(chosen, text.replace(line, ""));
  }

  private void awaitList(AgendaListView list, String title) {
    HeadlessFx.waitUntil(
        title,
        () ->
            list.getScene() != null
                && list.statusProperty().get() == AgendaListView.Status.READY
                && titles(list).contains(title));
    HeadlessFx.awaitLayout(at.scene);
  }

  private static List<String> titles(AgendaListView list) {
    return list.listProperty().get().items().stream()
        .filter(EntryRow.class::isInstance)
        .map(row -> ((EntryRow) row).plainTitle())
        .collect(Collectors.toList());
  }

  private boolean isInSight(String type) {
    return fx(() ->
        Optional.ofNullable(at.scene.lookup(type)).filter(EntryWindow::isInSight).isPresent());
  }

  private void viewFromTheDrawer(String view) {
    at.run(CommandId.TOGGLE_SIDEBAR);
    assertTrue(isInSight(".sidebar-pane"));
    SidebarLines.click(at.scene, view);
    HeadlessFx.awaitLayout(at.scene);
    assertFalse(isInSight(".sidebar-pane"), "it gives way to the view");
  }

  private Optional<Stage> preferences() {
    return fx(() ->
        Window.getWindows().stream()
            .filter(Stage.class::isInstance)
            .map(Stage.class::cast)
            .filter(stage ->
                stage.isShowing() && messages.text("preferences.title").equals(stage.getTitle()))
            .findFirst());
  }

  private void chooseInThePreferences(String choice) {
    at.run(CommandId.PREFERENCES);
    HeadlessFx.waitUntil("preferences", () -> preferences().isPresent());
    Scene scene = fx(() -> preferences().orElseThrow().getScene());
    HeadlessFx.awaitLayout(scene);
    ListView<?> panes = fx(() -> (ListView<?>) scene.lookup(".preference-navigation"));
    String name = messages.text("preferences.field.ui.layout");
    for (int i = 0; i < panes.getItems().size() && layoutField(scene, name).isEmpty(); i++) {
      int index = i;
      HeadlessFx.run(() -> panes.getSelectionModel().select(index));
      HeadlessFx.awaitLayout(scene);
    }
    HeadlessFx.run(() -> choose(layoutField(scene, name).orElseThrow(), choice));
  }

  private static <T> void choose(ComboBox<T> field, String choice) {
    field.setValue(
        field.getItems().stream()
            .filter(item -> choice.equals(field.getConverter().toString(item)))
            .findFirst()
            .orElseThrow());
  }

  private static Optional<ComboBox<?>> layoutField(Scene scene, String name) {
    return fx(() ->
        EntryWindow.all(scene.getRoot())
            .filter(ComboBox.class::isInstance)
            .<ComboBox<?>>map(node -> (ComboBox<?>) node)
            .filter(box -> name.equals(box.getAccessibleText()))
            .findFirst());
  }

  private void awaitCalendar() {
    HeadlessFx.waitUntil(
        "calendar",
        () ->
            at.workbench.calendar().node().getScene() != null
                && at.workbench.calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(at.scene);
  }

  /** The place of an hour in the one day that is shown. */
  private Point2D hour(double hour) {
    return fx(() -> {
      Node grid = at.workbench.calendar().grid();
      List<Node> lines =
          grid.lookupAll(".hour-line").stream()
              .sorted(Comparator.comparing(Node::getLayoutY))
              .toList();
      double height = lines.get(2).getLayoutY() - lines.get(1).getLayoutY();
      Bounds bounds = grid.localToScene(grid.getLayoutBounds());
      return new Point2D(
          bounds.getCenterX(), lines.getFirst().localToScene(0, 0).getY() + hour * height);
    });
  }

  private void drag(Node row, Point2D to) {
    Point2D from =
        fx(() -> {
          Bounds bounds = row.localToScene(row.getLayoutBounds());
          return new Point2D(bounds.getCenterX(), bounds.getCenterY());
        });
    mouse(MouseEvent.MOUSE_PRESSED, row, from);
    mouse(MouseEvent.MOUSE_DRAGGED, row, from.midpoint(to));
    mouse(MouseEvent.MOUSE_DRAGGED, row, to);
    mouse(MouseEvent.MOUSE_RELEASED, row, to);
  }

  private void mouse(EventType<MouseEvent> type, Node target, Point2D point) {
    HeadlessFx.run(() -> {
      Point2D screen = at.scene.getRoot().localToScreen(point);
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
              type != MouseEvent.MOUSE_RELEASED,
              false,
              false,
              true,
              false,
              type == MouseEvent.MOUSE_PRESSED,
              new PickResult(target, point.getX(), point.getY())));
    });
    HeadlessFx.awaitLayout(at.scene);
  }

  // --- The scenario ----------------------------------------------------------

  @Test
  void theDemonstrationOfTheLayouts() {
    open();
    WindowState start = fx(at.window::state);
    assertTrue(isInSight(".sidebar-pane") && isInSight(".inspector-pane"));

    // Focus, in the window of the preferences: one column.
    chooseInThePreferences("Focus");
    awaitLayoutWritten(Layout.FOCUS);
    HeadlessFx.run(() -> preferences().orElseThrow().hide());
    assertFalse(isInSight(".sidebar-pane") || isInSight(".inspector-pane"));

    // A view from the drawer, and a state.
    viewFromTheDrawer("Today");
    awaitList(at.list(), "Water the plants in the hall");
    at.select("Water the plants in the hall");
    at.run(CommandId.MARK_DONE);
    String done =
        HOUSE.replace(
            "* TODO Water the plants in the hall\n", "* DONE Water the plants in the hall\n");
    awaitHouse(HOUSE, done);

    // A date in the inspector, which Escape closes.
    awaitList(at.list(), "Call the carpenter about the shed");
    at.select("Call the carpenter about the shed");
    at.run(CommandId.TOGGLE_INSPECTOR);
    assertTrue(isInSight(".inspector-pane"));
    at.press(
        at.find(
            Button.class,
            messages.text("inspector.deadline") + ", " + messages.text("inspector.none")));
    HeadlessFx.waitUntil(
        "popover", () -> at.look(TextField.class, "Date and time, typed").isPresent());
    at.write("Date and time, typed", "2026-12-04");
    HeadlessFx.awaitLayout(at.scene);
    at.press(at.button("Set Date"));
    String dated =
        done.replace(
            "SCHEDULED: <2026-12-02 Wed 09:30-10:00>\n",
            "DEADLINE: <2026-12-04 Fri> SCHEDULED: <2026-12-02 Wed 09:30-10:00>\n");
    awaitHouse(done, dated);
    assertTrue(isInSight(".inspector-pane"), "it stays until it is closed");
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(at.scene);
    assertFalse(isInSight(".inspector-pane"));
    assertTrue(fx(() -> at.list().isFocusWithin()), "the keyboard is in the list again");

    // Planner, by its command: today by day, beside what has no date.
    at.run(CommandId.LAYOUT_PLANNER);
    awaitLayoutWritten(Layout.PLANNER);
    awaitCalendar();
    assertEquals(Period.Kind.DAY, fx(() -> at.workbench.calendar().kind()));
    assertEquals(TODAY, fx(() -> at.workbench.calendar().date()));
    AgendaListView column = at.workbench.column().page().list();
    String planned = "Paint the shutters of the garden house";
    awaitList(column, planned);
    Node row =
        fx(() ->
            column.lookupAll(".entry-row").stream()
                .filter(node -> node.isVisible() && node.getAccessibleText().contains(planned))
                .findFirst()
                .orElseThrow());
    drag(row, hour(14.1));
    String moved =
        dated.replace(
            "* TODO " + planned + "\n",
            "* TODO " + planned + "\nSCHEDULED: <2026-12-02 Wed 14:00-15:00>\n");
    awaitHouse(dated, moved);
    HeadlessFx.waitUntil("it is planned", () -> !titles(column).contains(planned));

    // Strip: the list of today, at the right of the screen.
    at.run(CommandId.LAYOUT_STRIP);
    awaitLayoutWritten(Layout.STRIP);
    Stage stage = at.window.stage();
    HeadlessFx.waitUntil(
        "the strip", () -> stage.getWidth() == 360 && stage.getX() + stage.getWidth() == 1000);
    viewFromTheDrawer("Today");
    awaitList(at.list(), planned);
    assertEquals(360, fx(() -> at.scene.getWidth()));

    // A new entry, found by the search.
    at.run(CommandId.CAPTURE);
    HeadlessFx.waitUntil("sheet", () -> at.workbench.captures().sheet() != null);
    HeadlessFx.awaitLayout(at.scene);
    // The key of the template.
    HeadlessFx.type(KeyCode.T);
    HeadlessFx.run(() -> {
      at.workbench.captures().sheet().title().requestFocus();
      at.workbench.captures().sheet().title().setText("Oil the hinges");
    });
    HeadlessFx.waitUntil("lines", () -> !at.workbench.captures().sheet().lines().lines().isEmpty());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("closed", () -> !at.window.sheets().openProperty().get());
    String captured = "* TODO Oil the hinges\n" + moved;
    awaitHouse(moved, captured);
    HeadlessFx.run(() -> at.window.searchField().setText("hinges"));
    awaitList(at.workbench.search().list(), "Oil the hinges");
    assertEquals(List.of("Oil the hinges"), fx(() -> titles(at.workbench.search().list())));

    // Three panes: the window of the start.
    at.run(CommandId.LAYOUT_PANES);
    awaitLayoutWritten(Layout.PANES);
    HeadlessFx.waitUntil(
        "the wide window",
        () -> at.scene.getWidth() == start.width() && at.scene.getHeight() == start.height());
    HeadlessFx.awaitLayout(at.scene);
    WindowState end = fx(at.window::state);
    assertEquals(start.position(), end.position());
    assertEquals(start.width(), end.width());
    assertEquals(start.height(), end.height());
    assertEquals(start.panes(), end.panes());
    assertEquals(start.columns(), end.columns());
    assertTrue(isInSight(".sidebar-pane") && isInSight(".inspector-pane"));
    assertEquals(captured, files.read(house), "nothing else was written");
  }
}
