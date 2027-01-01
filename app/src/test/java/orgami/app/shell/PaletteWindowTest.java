package orgami.app.shell;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import javafx.application.ColorScheme;
import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.TraversalDirection;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.app.calendar.Period;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Theme;
import orgami.app.views.CalendarPage;
import orgami.app.views.preferences.CalendarSources;
import orgami.app.views.preferences.PreferencesWindow;
import orgami.engine.phrase.Phrase;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.InterfacePreferences.Layout;

/** The window in each palette, in the journal layout and in the three panes (plan/UI.md §3). */
@ExtendWith(HeadlessFx.class)
class PaletteWindowTest {
  /** Invented. */
  private static final String NOTE =
      """
      #+title: 2026-12-02
      Frost on the panes this morning, see [[file:../notes/pond.org][the pond]].

      * Garden club
      - [ ] Ask who lends a small digger
      - [X] Thank the library for the room
      """;

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  private static Stream<String> palettes() {
    return Theme.palettes().stream();
  }

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = LocalDate.of(2026, 12, 2);
    files.clock = Clock.fixed(Instant.parse("2026-12-02T09:40:00Z"), ZoneOffset.UTC);
    files.write("house.org", LayoutImagesTest.HOUSE);
    files.write("days/2026-12-02.org", NOTE);
    files.write("notes/pond.org", "#+title: The pond\n* TODO Choose the plants :garden:\n");
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(Layout layout, String palette) {
    files.preferences(
        "[ui]\nlayout = \""
            + layout.word()
            + "\"\npalette = \""
            + palette
            + "\"\n[notes]\nfile_id = false\n[notes.daily]\ndirectory = \"days\"\n"
            + "[[todo.sequence]]\nactive = [\"TODO\", \"WAIT\"]\ndone = [\"DONE\"]\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
  }

  private void open() {
    open(700);
  }

  private void open(double height) {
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
          new Workbench(window, session, TestWorkspace.background(), messages, (_, _, _, _) -> {});
    });
    HeadlessFx.show(window.stage(), 1000, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitJournal() {
    HeadlessFx.waitUntil(
        "journal",
        () -> EntryWindow.isInSight(workbench.journalView()) && workbench.journalView().isReady());
    HeadlessFx.awaitLayout(scene);
  }

  private void awaitNote() {
    awaitJournal();
    HeadlessFx.waitUntil(
        "note",
        () ->
            scene.lookup(".status-file") instanceof Labeled label
                && label.getText().equals("2026-12-02.org"));
    awaitJournal();
  }

  private void awaitList(AgendaListView list) {
    HeadlessFx.waitUntil(
        "list",
        () ->
            list.getScene() != null && list.statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private void calendar(CommandId id, Period.Kind kind) {
    run(id);
    HeadlessFx.waitUntil(
        "calendar",
        () ->
            workbench.calendar().node().getScene() != null
                && workbench.calendar().kind() == kind
                && workbench.calendar().statusProperty().get() == CalendarPage.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private Paint background() {
    return fx(() -> {
      scene.getPreferences().setColorScheme(ColorScheme.LIGHT);
      scene.getRoot().applyCss();
      return ((Region) scene.getRoot()).getBackground().getFills().getFirst().getFill();
    });
  }

  // --- The palettes of orgami --------------------------------------------------

  @ParameterizedTest
  @MethodSource("palettes")
  void theWindowIsReadableInEachPalette(String palette) {
    AccessibilityAudit audit = new AccessibilityAudit();
    preferences(Layout.JOURNAL, palette);
    open();
    awaitNote();
    page(audit, "journal-" + palette);
    calendar(CommandId.SHOW_AGENDA, Period.Kind.WEEK);
    page(audit, "journal-week-" + palette);
    calendar(CommandId.SHOW_MONTH, Period.Kind.MONTH);
    page(audit, "journal-month-" + palette);
    HeadlessFx.run(() -> workbench.openFile(files.root().resolve("notes/pond.org")));
    awaitList(workbench.outline().outline().list());
    page(audit, "journal-wiki-" + palette);

    preferences(Layout.PANES, palette);
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> state.preferences().ui().layout() == Layout.PANES);
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> workbench.openFile(files.root().resolve("house.org")));
    AgendaListView list = workbench.outline().outline().list();
    awaitList(list);
    HeadlessFx.run(() -> {
      list.requestFocus();
      list.select(row -> row instanceof EntryRow);
    });
    HeadlessFx.waitUntil("inspector", () -> workbench.inspector().model().isPresent());
    page(audit, "panes-" + palette);
    // The ring on the accent: the keyboard is on today in the small month.
    HeadlessFx.run(() -> {
      Node days = scene.lookup(".month-days");
      days.requestFocus();
      days.requestFocusTraversal(TraversalDirection.NEXT);
      scene.getFocusOwner().requestFocusTraversal(TraversalDirection.PREVIOUS);
      assertTrue(days.isFocusVisible());
    });
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("palette-focus-" + palette, fx(() -> scene.lookup(".month-days").getParent()));
    calendar(CommandId.SHOW_MONTH, Period.Kind.MONTH);
    page(audit, "panes-month-" + palette);
    assertEquals(List.of(), audit.unreadable());
  }

  private void page(AccessibilityAudit audit, String name) {
    HeadlessFx.awaitLayout(scene);
    audit.measure(name, scene, scene::getRoot);
    Snapshots.save("palette-" + name, scene);
  }

  // --- The journal of a day ------------------------------------------------------

  private static final String DIARY =
      """
      :PROPERTIES:
      :Mood: good
      :END:
      #+title: 2027-02-03
      Frost on the panes this morning, see [[file:../pond.org][the pond]] and [2027-02-01 Mon].

      * TODO Oil the gate
      * Garden
      - [ ] Ask for the seeds
      - [X] Thank the library for the room
      """;

  private static final String POND =
      """
      #+title: The pond
      The ice was measured, as [[file:days/2027-02-03.org][the note of that morning]] says.
      * Depth
      Seen on [2027-02-03 Wed].
      * Banks
      As 2027-02-03 shows.
      """;

  /**
   * Every part of the page of a day, its hours, its note as it is written, and the days in a row.
   */
  @ParameterizedTest
  @MethodSource("palettes")
  void theJournalIsReadableInEachPalette(String palette) {
    AccessibilityAudit audit = new AccessibilityAudit();
    files.today = JournalDays.TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    JournalDays.write(files);
    files.write("days/2027-02-03.org", DIARY);
    files.write("days/2026-02-03.org", "#+title: 2026-02-03\nRain, and the first snowdrops.\n");
    files.write("pond.org", POND);
    // Of the two values of Sleep, one is not a duration.
    files.write(
        "days/2027-02-02.org",
        ":PROPERTIES:\n:Mood: fair\n:Sleep: 7:30\n:END:\n#+title: 2027-02-02\nStill *cold*.\n");
    files.write(
        "days/2027-02-01.org",
        ":PROPERTIES:\n:Sleep: long\n:END:\n#+title: 2027-02-01\n"
            + "* TODO Ask who lends a small digger\n");
    files.write(
        "periods/2027-W05.org",
        "#+title: 2027-W05\nThe week of the frost, see [[file:../pond.org][the pond]].\n"
            + "- [ ] Plans for the yard\n- [X] Letter to the mason\n");
    files.write("periods/2027-02.org", "#+title: 2027-02\nA month by the fire.\n");
    files.write("periods/2027.org", "#+title: 2027\nThe year of the house.\n* Trips\nTwo.\n");
    files.preferences(
        JournalDays.preferences(
                files,
                "[ui]\npalette = \""
                    + palette
                    + "\"\n[[property]]\nkey = \"Mood\"\n[[property]]\nkey = \"Sleep\"\n"
                    + "type = \"duration\"\n"
                    + "[notes.weekly]\nmode = \"file\"\ndirectory = \"periods\"\n"
                    + "[notes.monthly]\nmode = \"file\"\ndirectory = \"periods\"\n"
                    + "[notes.yearly]\nmode = \"file\"\ndirectory = \"periods\"\n")
            .replace(
                "directory = \"days\"\n",
                "directory = \"days\"\nproperties = [\"Mood\", \"Sleep\"]\n"));
    open(1000);
    awaitDay();
    Set<String> unseen =
        new TreeSet<>(
            Set.of(
                ".open-line-text",
                ".journal-dates",
                ".journal-property-value",
                ".journal-add",
                ".under-note-named",
                ".under-note-kind",
                ".under-note-text",
                ".journal-row-running",
                ".journal-row-habit"));
    Set<String> parts =
        new TreeSet<>(
            Set.of(
                "Schedule",
                "To do",
                "Late",
                "Deadlines ahead",
                "Under way",
                "Earlier notes",
                "Habits",
                "Done",
                "Bench"));
    // Its text, its boxes and its actions.
    HeadlessFx.click(scene, () -> lineOf("Visit of the building site"));
    HeadlessFx.waitUntil("open", () -> isThere(".open-line-text"));
    awaitDay();
    page(audit, "journal-day-" + palette);
    look(unseen, parts);
    // The rest of the column and of what is under the note; what is done is folded today.
    HeadlessFx.run(() -> workbench.journalView().focusLines());
    HeadlessFx.type(KeyCode.END);
    awaitDay();
    HeadlessFx.click(scene, () -> partOf("Done"));
    awaitDay();
    for (double place : List.of(0.5, 1.0)) {
      scroll(place);
      page(audit, "journal-" + (place == 1 ? "end-" : "middle-") + palette);
      look(unseen, parts);
    }
    assertEquals(Set.of(), unseen);
    assertEquals(Set.of(), parts);
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    HeadlessFx.waitUntil("hours", () -> isThere(".hour-line"));
    awaitDay();
    scroll(0);
    page(audit, "journal-hours-" + palette);
    assertTrue(isShown(".hour-line"));
    run(CommandId.TOGGLE_JOURNAL_HOURS);
    run(CommandId.SHOW_SMALL_MONTH);
    HeadlessFx.waitUntil("month", () -> workbench.smallMonth().isPresent());
    page(audit, "journal-popover-" + palette);
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.waitUntil("closed", () -> workbench.smallMonth().isEmpty());
    // The note with its bar, then a day without one.
    HeadlessFx.run(() -> workbench.journalView().pane().focusPage());
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("bar", () -> isThere(".writing-bar"));
    page(audit, "journal-writing-" + palette);
    HeadlessFx.run(() -> workbench.journalView().days().requestFocus());
    HeadlessFx.type(KeyCode.RIGHT);
    HeadlessFx.waitUntil(
        "tomorrow",
        () ->
            workbench
                .journalView()
                .day()
                .filter(day -> day.day().equals(JournalDays.TODAY.plusDays(1)))
                .isPresent());
    awaitDay();
    page(audit, "journal-pale-" + palette);
    HeadlessFx.run(() -> workbench.journalView().days().requestFocus());
    HeadlessFx.type(KeyCode.LEFT);
    awaitDay();
    period(audit, palette, CommandId.SHOW_JOURNAL_WEEK, "week");
    period(audit, palette, CommandId.SHOW_JOURNAL_MONTH, "month");
    period(audit, palette, CommandId.SHOW_JOURNAL_YEAR, "year");
    run(CommandId.SHOW_JOURNAL_ALL);
    HeadlessFx.waitUntil("days", () -> isThere(".stream-day"));
    awaitDay();
    page(audit, "journal-all-" + palette);
    assertEquals(List.of(), audit.unreadable());
  }

  /** The rows of a period, its table, its note and its days; then the next one, without a note. */
  private void period(AccessibilityAudit audit, String palette, CommandId level, String name) {
    run(level);
    HeadlessFx.waitUntil("days of the " + name, () -> isThere(".period-days .stream-day"));
    awaitDay();
    HeadlessFx.run(() -> workbench.journalView().focusLines());
    HeadlessFx.awaitLayout(scene);
    scroll(0);
    page(audit, "journal-" + name + "-" + palette);
    assertFalse(fx(() -> workbench.journalView().pane().isDraft()));
    Set<String> unseen =
        new TreeSet<>(
            Set.of(
                ".period-name",
                ".period-row-name",
                ".period-row-figure",
                ".page-links-title",
                ".stream-day",
                ".period-table-name",
                ".period-table-figure",
                ".period-table-days",
                ".period-table-out"));
    look(unseen, new TreeSet<>());
    scroll(1);
    page(audit, "journal-" + name + "-end-" + palette);
    look(unseen, new TreeSet<>());
    assertEquals(Set.of(), unseen, name);

    run(CommandId.GO_FORWARD);
    HeadlessFx.waitUntil("pale " + name, () -> workbench.journalView().pane().isDraft());
    awaitDay();
    HeadlessFx.run(() -> workbench.journalView().pane().focusPage());
    page(audit, "journal-" + name + "-pale-" + palette);
    run(CommandId.GO_BACK);
    awaitDay();
  }

  private void awaitDay() {
    for (int i = 0; i < 3; i++) {
      HeadlessFx.waitUntil("page", () -> workbench.isComplete());
      awaitJournal();
    }
  }

  private void scroll(double place) {
    HeadlessFx.run(() ->
        EntryWindow.all(workbench.journalView())
            .filter(ScrollPane.class::isInstance)
            .map(ScrollPane.class::cast)
            .forEach(pane -> pane.setVvalue(place)));
  }

  /** Takes out what is in sight. */
  private void look(Set<String> styles, Set<String> parts) {
    styles.removeIf(this::isShown);
    HeadlessFx.run(() ->
        scene.getRoot().lookupAll(".day-part-head").stream()
            .filter(PaletteWindowTest::isOnScreen)
            .map(head -> ((Labeled) head.lookup(".day-column-title")).getText())
            .forEach(parts::remove));
  }

  private boolean isThere(String style) {
    return fx(() -> scene.getRoot().lookupAll(style).stream().anyMatch(EntryWindow::isInSight));
  }

  private boolean isShown(String style) {
    return fx(
        () -> scene.getRoot().lookupAll(style).stream().anyMatch(PaletteWindowTest::isOnScreen));
  }

  /** Whether it is drawn, and all of it: what scrolls has a clip. */
  private static boolean isOnScreen(Node node) {
    if (!EntryWindow.isInSight(node)) {
      return false;
    }
    Bounds all = node.localToScene(node.getLayoutBounds());
    for (Node one = node; one != null; one = one.getParent()) {
      if (one.getClip() != null
          && !one.localToScene(one.getClip().getBoundsInParent()).contains(all)) {
        return false;
      }
    }
    return !all.isEmpty();
  }

  private Node lineOf(String title) {
    return scene.getRoot().lookupAll(".journal-row-title").stream()
        .filter(node -> ((Text) node).getText().startsWith(title))
        .findFirst()
        .orElseThrow();
  }

  private Node partOf(String name) {
    return scene.getRoot().lookupAll(".day-part-head").stream()
        .filter(head -> ((Labeled) head.lookup(".day-column-title")).getText().equals(name))
        .findFirst()
        .orElseThrow();
  }

  // --- That of the user ----------------------------------------------------------

  @Test
  void thePaletteOfTheUserAppliesAtOnceAndAfterEachChange() {
    preferences(Layout.JOURNAL, "");
    open();
    Paint garnet = background();

    palette(TestWorkspace.palette("teal"));
    preferences(Layout.JOURNAL, "moss");
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> state.preferences().ui().palette().equals("moss"));
    assertEquals(Color.TEAL, background());

    palette(TestWorkspace.palette("navy"));
    HeadlessFx.run(session::refresh);
    HeadlessFx.waitUntil("other colours", () -> Color.NAVY.equals(rootColor()));

    palette(TestWorkspace.palette("navy").replace("-og-chip: navy;", ""));
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> state.preferenceProblemCount() == 1);
    assertEquals(garnet, background());
    assertNotEquals(Color.NAVY, garnet);

    palette(TestWorkspace.palette("olive"));
    HeadlessFx.run(session::refresh);
    TestWorkspace.await(session, state -> state.preferenceProblems().isEmpty());
    assertEquals(Color.OLIVE, background());
  }

  @Test
  void theStylesheetOfTheUserAppliesAfterEachChangeOfItsFile() throws IOException {
    Path own = files.data().resolve("own.css");
    stylesheet(own, "teal");
    files.preferences(
        "[ui]\nlayout = \"journal\"\nuser_stylesheet = \"own.css\"\n[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
    open();
    assertEquals(Color.TEAL, background());
    // Another window with the same file.
    PreferencesWindow other =
        fx(() -> {
          PreferencesWindow made =
              new PreferencesWindow(
                  session,
                  messages,
                  window.commands(),
                  (_, _, _, _) -> {},
                  CalendarSources.none(),
                  new SimpleStringProperty(""),
                  () -> Place.NONE,
                  OperatingSystem.current());
          made.show();
          return made;
        });
    try {
      Scene beside = fx(() -> other.stage().getScene());
      assertEquals(Color.TEAL, fx(() -> rootColor(beside)));

      stylesheet(own, "navy");
      HeadlessFx.run(session::refresh);
      HeadlessFx.waitUntil("other rule", () -> Color.NAVY.equals(rootColor()));
      HeadlessFx.waitUntil("beside", () -> Color.NAVY.equals(rootColor(beside)));
      assertEquals(0, fx(() -> session.stateProperty().get().preferenceProblemCount()));

      // As it was, then another one.
      for (Color color : List.of(Color.NAVY, Color.OLIVE)) {
        Files.delete(own);
        HeadlessFx.run(session::refresh);
        TestWorkspace.await(session, state -> state.preferenceProblemCount() == 1);
        assertEquals(
            Phrase.Kind.NO_STYLESHEET,
            fx(() -> session.stateProperty().get().preferenceProblems().getFirst().what().kind()));
        HeadlessFx.waitUntil("no rule", () -> !Color.NAVY.equals(rootColor()));
        HeadlessFx.waitUntil("no rule beside", () -> !Color.NAVY.equals(rootColor(beside)));

        stylesheet(own, color == Color.NAVY ? "navy" : "olive");
        HeadlessFx.run(session::refresh);
        TestWorkspace.await(session, state -> state.preferenceProblems().isEmpty());
        HeadlessFx.waitUntil("back", () -> color.equals(rootColor()));
        HeadlessFx.waitUntil("back beside", () -> color.equals(rootColor(beside)));
      }
    } finally {
      HeadlessFx.run(other.stage()::hide);
    }
  }

  private void stylesheet(Path file, String color) {
    files.write(file, (".root { -fx-background-color: " + color + "; }").getBytes(UTF_8));
  }

  private Paint rootColor() {
    return rootColor(scene);
  }

  private static Paint rootColor(Scene scene) {
    scene.getRoot().applyCss();
    return ((Region) scene.getRoot()).getBackground().getFills().getFirst().getFill();
  }

  private void palette(String css) {
    files.write(files.data().resolve("themes/moss.css"), css.getBytes(UTF_8));
  }
}
