package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.CalendarPage;
import orgami.engine.preferences.InterfacePreferences.Layout;

/**
 * The same four pages in each of the four layouts, to be looked at side by side (plan/M11.md,
 * M11-T04): one workspace, one day, one window that goes from layout to layout by the commands.
 */
@ExtendWith(HeadlessFx.class)
class LayoutImagesTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Invented, some of the titles long. */
  static final String HOUSE =
      """
      #+title: House and garden
      * Breakfast with the neighbours
      <2026-12-02 Wed 08:00-09:00>
      * TODO [#A] Order the seeds for the vegetable beds before the end of the season :garden:
      SCHEDULED: <2026-12-02 Wed>
      * TODO Call the carpenter about the shed :house:
      SCHEDULED: <2026-12-02 Wed 09:30-10:00>
      * Meeting of the garden club in the reading room of the library :club:
      <2026-12-02 Wed 10:30-12:00>
      * TODO Repair the fence behind the apple trees :garden:
      DEADLINE: <2026-12-04 Fri>
      * TODO Water the plants in the hall :house:
      SCHEDULED: <2026-11-30 Mon>
      * Presentation of the plans for the pond
      <2026-12-02 Wed 15:00-16:30>
      * TODO Write the minutes of the meeting :club:
      SCHEDULED: <2026-12-02 Wed 17:00-18:00>
      * Choir rehearsal
      <2026-12-03 Thu 18:00-19:30>
      * TODO Clean the greenhouse :garden:
      SCHEDULED: <2026-12-01 Tue 14:00-16:00>
      * Visit of the botanical garden
      <2026-12-05 Sat 10:00-13:00>
      * TODO [#B] Sort the photographs of the summer
      * TODO Paint the shutters of the garden house in the colour of the front door :house:
      * TODO Choose a present for the birthday of the neighbour
      * TODO Read the manual of the boiler :house:
      * WAIT Answer about the wood
      * TODO Return the ladder
      """;

  private static final String NOTE =
      """
      #+title: 2026-12-02
      The ground was frozen this morning, and the birds were at the feeder before the sun was up.

      * Garden club
      - The pond gets a shallow side for the frogs.
      - [ ] Ask who lends a small digger
      - [X] Thank the library for the room

      * Evening
      Soup, and an early night.
      """;

  private static final String PREFERENCES =
      """
      [ui]
      layout = "panes"
      [notes.daily]
      directory = "days"
      [[todo.sequence]]
      active = ["TODO", "WAIT"]
      done = ["DONE"]
      [workspace]
      roots = [%s]
      """;

  @TempDir private Path directory;
  private TestWorkspace files;
  private EntryWindow at;

  @AfterEach
  void close() {
    files.close();
  }

  private void open() {
    files = new TestWorkspace(directory);
    files.today = TODAY;
    files.layout = Optional.empty();
    files.clock = Clock.fixed(Instant.parse("2026-12-02T09:40:00Z"), ZoneOffset.UTC);
    files.write("house.org", HOUSE);
    files.write("days/2026-12-02.org", NOTE);
    files.preferences(PREFERENCES.formatted(TestWorkspace.quoted(files.root())) + EntryWindow.ALL);
    at = EntryWindow.opened(files, Messages.load(Language.ENGLISH));
  }

  private void size(double width, double height) {
    HeadlessFx.run(() -> {
      at.window.stage().setWidth(width);
      at.window.stage().setHeight(height);
    });
    HeadlessFx.waitUntil(
        "size", () -> at.scene.getWidth() == width && at.scene.getHeight() == height);
    HeadlessFx.awaitLayout(at.scene);
  }

  private void layout(CommandId id, Layout layout) {
    // The present one refuses nothing and changes nothing.
    at.run(id);
    TestWorkspace.await(at.session, state -> state.preferences().ui().layout() == layout);
    HeadlessFx.awaitLayout(at.scene);
  }

  private void awaitList(AgendaListView list) {
    HeadlessFx.waitUntil(
        "list",
        () ->
            list.getScene() != null
                && list.statusProperty().get() == AgendaListView.Status.READY
                && list.listProperty().get().size() > 0);
    HeadlessFx.awaitLayout(at.scene);
  }

  private void calendar(CommandId id) {
    at.run(id);
    HeadlessFx.waitUntil(
        "calendar",
        () ->
            at.workbench.calendar().node().getScene() != null
                && at.workbench.calendar().statusProperty().get() == CalendarPage.Status.READY);
    AgendaListView column = at.workbench.column().page().list();
    if (EntryWindow.isInSight(at.workbench.column().node())) {
      awaitList(column);
    }
    HeadlessFx.waitUntil(
        "the note of the day", () -> !at.workbench.calendarNote().open().isDisabled());
    HeadlessFx.awaitLayout(at.scene);
  }

  @Test
  void theSamePagesInEachLayout() {
    open();
    for (Layout layout : List.of(Layout.PANES, Layout.FOCUS, Layout.PLANNER, Layout.STRIP)) {
      boolean strip = layout == Layout.STRIP;
      layout(CommandId.valueOf("LAYOUT_" + layout.name()), layout);
      size(strip ? 360 : 1000, strip ? 900 : 700);
      String name = "layouts-" + layout.word() + "-";

      at.run(CommandId.SHOW_LAST_LIST);
      if (fx(() -> !at.scene.lookup(".sidebar-pane").isVisible())) {
        at.run(CommandId.TOGGLE_SIDEBAR);
      }
      SidebarLines.click(at.scene, "Today");
      awaitList(at.list());
      Snapshots.save(name + "today", at.scene);
      // Docked it is there already; a drawer was closed by the choice of the view.
      boolean drawer = layout != Layout.PANES;
      if (drawer) {
        at.run(CommandId.TOGGLE_SIDEBAR);
      }
      Snapshots.save(name + "sidebar", at.scene);
      if (drawer) {
        at.run(CommandId.TOGGLE_SIDEBAR);
      }
      calendar(CommandId.SHOW_DAY);
      Snapshots.save(name + "day", at.scene);
      if (!strip) {
        calendar(CommandId.SHOW_WEEK);
        Snapshots.save(name + "week", at.scene);
      }
      at.run(CommandId.SHOW_DAY_NOTE);
      HeadlessFx.waitUntil("note", () -> EntryWindow.isInSight(at.workbench.notes().node()));
      awaitList(at.workbench.dayPage().agenda().list());
      Snapshots.save(name + "note", at.scene);
      assertEquals(layout, at.session.stateProperty().get().preferences().ui().layout());
    }
  }
}
