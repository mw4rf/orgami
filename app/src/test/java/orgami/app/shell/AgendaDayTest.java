package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.testing.HeadlessFx.call;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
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
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.DayBand;
import orgami.app.journal.JournalDay;
import orgami.app.journal.JournalLevel;
import orgami.app.platform.SystemEvent;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.FakeSystemCalendar;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.JournalDays;
import orgami.app.testing.SettableClock;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;

/** A day as the Agenda lists it: in the month, where it is opened, and in the panel. */
@ExtendWith(HeadlessFx.class)
class AgendaDayTest {
  private static final LocalDate TODAY = JournalDays.TODAY;
  private static final String TWO_PARTS = "[ui.journal]\nparts = [\"schedule\", \"to-do\"]\n";

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private final FakeSystemCalendar calendar = new FakeSystemCalendar();
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = new SettableClock(JournalDays.NOW, ZoneOffset.UTC);
    JournalDays.write(files);
    // The day before has a record, and the day after a line.
    files.write(
        "around.org",
        """
        * DONE Rake the leaves
        CLOSED: [2027-02-02 Tue 10:00] SCHEDULED: <2027-02-02 Tue>
        * TODO Visit of the archives of the town
        SCHEDULED: <2027-02-04 Thu 10:00-11:30>
        """);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(double width, double height, String preferences) {
    files.preferences(preferences + EntryWindow.ALL);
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
              calendar,
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), width, height);
    scene = call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitPage();
  }

  private void open() {
    open(1000, 900, JournalDays.preferences(files, ""));
  }

  private void awaitPage() {
    for (int i = 0; i < 2; i++) {
      HeadlessFx.waitUntil("page", workbench::isComplete);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private void show(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
    awaitPage();
  }

  private void type(KeyCode... keys) {
    for (KeyCode key : keys) {
      HeadlessFx.type(key);
      HeadlessFx.awaitLayout(scene);
    }
  }

  private DayBand band() {
    return workbench.openedBand().orElseThrow();
  }

  private void openDay(LocalDate day) {
    HeadlessFx.run(() -> {
      workbench.calendar().month().goTo(day);
      workbench.calendar().requestFocus();
    });
    type(KeyCode.ENTER);
    awaitBand(day);
  }

  private void awaitBand(LocalDate day) {
    HeadlessFx.waitUntil(
        "open",
        () ->
            workbench.calendar().month().openedDayProperty().get().equals(Optional.of(day))
                && workbench.openedBand().filter(DayBand::isReady).isPresent());
    awaitPage();
  }

  /** The day that the Journal shows. */
  private JournalDay column(LocalDate day) {
    show(CommandId.SHOW_JOURNAL);
    HeadlessFx.run(() -> workbench.journalView().days().requestFocus());
    long steps =
        day.toEpochDay()
            - call(() -> workbench.journalView().day().orElseThrow().day()).toEpochDay();
    for (long i = 0; i < Math.abs(steps); i++) {
      type(steps < 0 ? KeyCode.LEFT : KeyCode.RIGHT);
      awaitPage();
    }
    JournalDay shown = call(() -> workbench.journalView().day().orElseThrow());
    assertEquals(day, shown.day());
    return shown;
  }

  /** What is drawn of the lines: the part, then its time, its title, its mark and its signs. */
  private List<List<String>> drawn(Node of) {
    return call(() -> {
      List<List<String>> all = new ArrayList<>();
      EntryWindow.all(of)
          .filter(node -> node.getStyleClass().contains("day-part"))
          .forEach(part -> {
            all.add(List.of(label(part, ".day-column-title"), label(part, ".day-part-count")));
            part.lookupAll(".journal-row").stream()
                .map(line ->
                    Stream.concat(
                            Stream.of(
                                label(line, ".journal-row-time"),
                                title(line),
                                line.lookup(".day-mark").getStyleClass().getLast()),
                            line.lookupAll(".journal-row-sign").stream()
                                .map(sign -> ((Label) sign).getText() + tones(sign)))
                        .toList())
                .forEach(all::add);
          });
      return all;
    });
  }

  private static List<String> tones(Node sign) {
    return sign.getPseudoClassStates().stream()
        .map(PseudoClass::getPseudoClassName)
        .sorted()
        .toList();
  }

  private static String label(Node of, String style) {
    return of.lookup(style) instanceof Label label ? label.getText() : "";
  }

  private static String title(Node line) {
    return ((Text) line.lookup(".journal-row-title")).getText();
  }

  private Node glance() {
    return EntryWindow.all(scene.getRoot())
        .filter(node -> node.getStyleClass().contains("day-glance") && EntryWindow.isInSight(node))
        .findFirst()
        .orElseThrow();
  }

  private Node line(String title) {
    return glance().lookupAll(".journal-row").stream()
        .filter(node -> title(node).startsWith(title))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no line " + title));
  }

  private Node head(String name) {
    return glance().lookupAll(".day-part-head").stream()
        .filter(node -> label(node, ".day-column-title").equals(name))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no part " + name));
  }

  /** What has the keyboard among the lines: a title, or the name of a part. */
  private String current() {
    return call(() ->
        Stream.concat(
                glance().lookupAll(".journal-row:selected").stream().map(AgendaDayTest::title),
                glance().lookupAll(".day-part-head:current").stream()
                    .map(node -> "# " + label(node, ".day-column-title")))
            .reduce((a, b) -> a + " + " + b)
            .orElse(""));
  }

  private void focusLines() {
    HeadlessFx.run(() -> glance().lookup(".day-glance-lines").requestFocus());
    HeadlessFx.awaitLayout(scene);
  }

  // --- The same day ----------------------------------------------------------

  @ParameterizedTest
  @ValueSource(strings = {"", TWO_PARTS})
  void theBandHasTheLinesOfTheColumn(String parts) {
    String preferences = JournalDays.preferences(files, "");
    // The table of the Journal is there already.
    open(
        1000,
        900,
        parts.isEmpty() ? preferences : preferences.replace("[ui.journal]\n", TWO_PARTS));
    for (LocalDate day : List.of(TODAY, TODAY.minusDays(1), TODAY.plusDays(1))) {
      JournalDay column = column(day);
      List<List<String>> lines = drawn(workbench.journalView());
      assertFalse(lines.isEmpty());
      if (day.equals(TODAY)) {
        assertEquals(parts.isEmpty() ? 9 : 3, column.groups().size(), "every part");
      }
      show(CommandId.SHOW_AGENDA);
      show(CommandId.SHOW_MONTH);
      openDay(day);
      assertEquals(column, call(() -> band().lines().orElseThrow()));
      assertEquals(lines, drawn(call(() -> band().node())));

      show(CommandId.SHOW_DAY);
      assertEquals(day, call(() -> workbench.calendar().date()));
      assertEquals(column, call(() -> workbench.agendaView().lines().orElseThrow()));
      assertEquals(lines, drawn(workbench.agendaView().node()));
    }
  }

  @Test
  void theCountOfTheDayIsOverItsLines() {
    open();
    show(CommandId.SHOW_AGENDA);
    show(CommandId.SHOW_MONTH);
    openDay(TODAY);
    assertEquals(
        "1 of 8 done · 50 min clocked", call(() -> label(glance(), ".day-glance-summary")));
    assertEquals(
        "Candlemas · Birthday of Zelda (34)", call(() -> label(glance(), ".day-glance-names")));
    openDay(TODAY.plusDays(20));
    assertFalse(call(() -> glance().lookup(".day-glance-names").isVisible()));
    assertEquals(messages.text("journal.nothing"), call(() -> label(glance(), ".part-remark")));
  }

  /** A long title takes no room from the time, however it is written. */
  @Test
  void aTimeIsNeverCut() {
    open(760, 900, "dates.clock = \"12h\"\n" + JournalDays.preferences(files, ""));
    show(CommandId.SHOW_AGENDA);
    show(CommandId.SHOW_DAY);
    assertTrue(times().contains("10:30 AM"), "" + times());
    show(CommandId.SHOW_MONTH);
    openDay(TODAY);
    assertTrue(times().contains("10:30 AM"));
  }

  /** The times of the lines, each of which must have the room that it wants. */
  private List<String> times() {
    return call(() ->
        glance().lookupAll(".journal-row-time").stream()
            .map(Label.class::cast)
            .peek(time -> assertTrue(time.getWidth() >= time.prefWidth(-1) - 0.5, time.getText()))
            .map(Label::getText)
            .toList());
  }

  /** Going fast over the days, only the last one is shown. */
  @Test
  void aDayThatIsLeftIsNotShown() {
    open();
    show(CommandId.SHOW_AGENDA);
    show(CommandId.SHOW_MONTH);
    List<Optional<LocalDate>> seen = new ArrayList<>();
    HeadlessFx.run(() -> {
      var month = workbench.calendar().month();
      month.openedDayProperty().addListener((_, _, now) -> seen.add(now));
      for (int i = 0; i < 10; i++) {
        month.goTo(TODAY.plusDays(9 - i));
        Event.fireEvent(
            month,
            new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
      }
    });
    awaitBand(TODAY);
    assertEquals(List.of(Optional.of(TODAY)), call(() -> List.copyOf(seen)));

    show(CommandId.SHOW_DAY);
    HeadlessFx.run(() -> {
      for (int i = 0; i < 10; i++) {
        window.commands().get(CommandId.GO_FORWARD).run();
        workbench
            .agendaView()
            .lines()
            .ifPresent(day -> assertEquals(workbench.calendar().date(), day.day()));
      }
    });
    awaitPage();
    assertEquals(
        TODAY.plusDays(10), call(() -> workbench.agendaView().lines().orElseThrow().day()));
  }

  // --- What the lines do -----------------------------------------------------

  /** A box writes the same bytes on each page. */
  @ParameterizedTest
  @ValueSource(strings = {"column", "band", "keys", "panel"})
  void aBoxIsCheckedInPlace(String where) {
    open();
    if (!where.equals("column")) {
      show(CommandId.SHOW_AGENDA);
      show(where.equals("panel") ? CommandId.SHOW_DAY : CommandId.SHOW_MONTH);
    }
    String before = files.read(files.root().resolve("house.org"));
    String title = "Compare the quotes";
    switch (where) {
      case "column" ->
          HeadlessFx.click(
              scene,
              () ->
                  workbench.journalView().lookupAll(".journal-row").stream()
                      .filter(node -> title(node).startsWith(title))
                      .findFirst()
                      .orElseThrow()
                      .lookup(".day-mark"));
      case "keys" -> {
        openDay(TODAY);
        focusLines();
        for (int i = 0; i < 20 && !current().startsWith(title); i++) {
          type(KeyCode.DOWN);
        }
        type(KeyCode.SPACE);
      }
      default -> {
        if (where.equals("band")) {
          openDay(TODAY);
        }
        focusLines();
        for (int i = 0; i < 20 && !current().startsWith(title); i++) {
          type(KeyCode.DOWN);
        }
        HeadlessFx.click(scene, () -> line(title).lookup(".day-mark"));
      }
    }
    Path house = files.root().resolve("house.org");
    HeadlessFx.waitUntil("written", () -> !files.read(house).equals(before));
    awaitPage();
    assertEquals(
        before.replace(
            "** TODO Compare the quotes of the painters\n",
            "** DONE Compare the quotes of the painters\n"),
        files.read(house));
    if (!where.equals("column")) {
      assertTrue(call(() -> glance().lookup(".day-glance-lines").isFocused()), "it keeps the keys");
      HeadlessFx.waitUntil(
          "count", () -> label(glance(), ".day-glance-summary").startsWith("2 of 8"));
    }
  }

  /** The task of a heading of the note writes the bytes of its box in the column. */
  @ParameterizedTest
  @ValueSource(strings = {"column", "panel", "written"})
  void aHeadingOfTheNoteIsMarkedDone(String where) {
    Path note = files.root().resolve("days/2027-02-03.org");
    String before =
        files.read(note) + "* TODO Mend the gate\nSCHEDULED: <2027-02-03 Wed>\nWith wire.\n";
    files.write("days/2027-02-03.org", before);
    open();
    if (where.equals("column")) {
      HeadlessFx.click(
          scene,
          () ->
              workbench.journalView().lookupAll(".journal-row").stream()
                  .filter(node -> title(node).equals("Mend the gate"))
                  .findFirst()
                  .orElseThrow()
                  .lookup(".day-mark"));
    } else {
      show(CommandId.SHOW_AGENDA);
      show(CommandId.SHOW_DAY);
      if (where.equals("written")) {
        HeadlessFx.run(workbench.agendaView().pane()::focusPage);
        show(CommandId.OPEN_IN_EDITOR);
        HeadlessFx.waitUntil("editor", () -> workbench.agendaView().pane().isEditor());
        HeadlessFx.awaitLayout(scene);
      } else {
        // It is under the edge of the panel.
        HeadlessFx.run(workbench.agendaView().pane().page()::requestFocus);
        type(KeyCode.END);
      }
      Snapshots.save("agenda-day-note-" + where, scene);
      HeadlessFx.click(scene, this::headingMark);
    }
    HeadlessFx.waitUntil("written", () -> !files.read(note).equals(before));
    awaitPage();
    assertEquals(before.replace("* TODO Mend the gate", "* DONE Mend the gate"), files.read(note));
  }

  private Node headingMark() {
    return workbench.agendaView().node().lookupAll(".page-task").stream()
        .filter(EntryWindow::isInSight)
        .findFirst()
        .orElseThrow();
  }

  @ParameterizedTest
  @ValueSource(strings = {"band", "keys", "panel"})
  void aLineGoesToTheJournalOnThatDay(String where) {
    open();
    show(CommandId.SHOW_AGENDA);
    show(CommandId.SHOW_MONTH);
    openDay(TODAY.plusDays(1));
    if (where.equals("panel")) {
      show(CommandId.SHOW_DAY);
    }
    String title = "Visit of the archives";
    if (where.equals("keys")) {
      focusLines();
      type(KeyCode.HOME);
      assertTrue(current().startsWith(title));
      type(KeyCode.ENTER);
    } else {
      HeadlessFx.click(scene, () -> line(title));
    }
    HeadlessFx.waitUntil("journal", () -> workbench.journalView().isEntryOpen());
    awaitPage();
    assertEquals(TODAY.plusDays(1), call(() -> workbench.journalView().day().orElseThrow().day()));
    assertTrue(call(() -> workbench.journalView().entry().orElseThrow().title()).startsWith(title));
  }

  /** An event of the system is a line that the keyboard reaches, and is shown and not edited. */
  @Test
  void anEventIsShownFromItsLine() {
    calendar.with(
        SystemEvent.timed(
            "Zqx train",
            LocalDateTime.parse("2027-02-03T08:10"),
            LocalDateTime.parse("2027-02-03T08:30"),
            "Travel",
            Optional.empty(),
            Optional.empty()));
    open(1000, 900, "calendar.system_events = true\n" + JournalDays.preferences(files, ""));
    show(CommandId.SHOW_AGENDA);
    show(CommandId.SHOW_MONTH);
    openDay(TODAY);
    HeadlessFx.waitUntil("event", () -> glance().lookup(".day-event") != null);
    awaitPage();
    type(KeyCode.TAB);
    assertTrue(
        call(() ->
            glance()
                .lookup(".day-event")
                .getPseudoClassStates()
                .contains(PseudoClass.getPseudoClass("selected"))));
    Snapshots.save("agenda-day-event", scene);
    type(KeyCode.ENTER);
    HeadlessFx.waitUntil("shown", () -> scene.lookup(".event-popover") != null);
  }

  // --- The folds -------------------------------------------------------------

  @Test
  void nothingFoldsInTheBand() {
    open();
    show(CommandId.SHOW_AGENDA);
    show(CommandId.SHOW_MONTH);
    openDay(TODAY);
    assertTrue(call(() -> head("Done").getParent().lookup(".journal-row").getParent().isVisible()));
    assertEquals("Late, 2 lines", call(() -> head("Late").getAccessibleText()));
    assertNull(call(() -> glance().lookup(".disclosure")));
    focusLines();
    type(KeyCode.HOME, KeyCode.LEFT);
    assertEquals("Review of the drawings", current());
  }

  @Test
  void theFoldsOfThePanelAreThoseOfTheJournal() {
    open();
    show(CommandId.SHOW_AGENDA);
    show(CommandId.SHOW_DAY);
    assertTrue(call(() -> head("Late").getAccessibleText()).endsWith(", open"));
    assertTrue(call(() -> head("Done").getAccessibleText()).endsWith(", folded"));
    focusLines();
    type(KeyCode.HOME, KeyCode.LEFT);
    assertEquals("# Schedule", current());
    type(KeyCode.DOWN, KeyCode.DOWN);
    assertEquals("# Late", current());
    type(KeyCode.LEFT);
    assertTrue(call(() -> head("Late").getAccessibleText()).endsWith(", folded"));
    assertEquals("# Late", current());
    assertEquals(Set.of("late"), call(() -> workbench.journalView().foldsProperty().get()));
    assertEquals(Set.of("late"), call(() -> window.state().journal().parts()));

    show(CommandId.SHOW_JOURNAL);
    assertTrue(
        call(() ->
                workbench.journalView().lookupAll(".day-part-head").stream()
                    .filter(node -> label(node, ".day-column-title").equals("Late"))
                    .findFirst()
                    .orElseThrow()
                    .getAccessibleText())
            .endsWith(", folded"));
  }

  @Test
  void theLinesHaveTheirNamesAndTheirContrast() {
    AccessibilityAudit audit = new AccessibilityAudit();
    open();
    show(CommandId.SHOW_AGENDA);
    show(CommandId.SHOW_DAY);
    audit("panel", audit);
    show(CommandId.SHOW_MONTH);
    openDay(TODAY);
    audit("band", audit);
    AccessibilityBaseline.check("agenda-day", audit);
  }

  private void audit(String name, AccessibilityAudit audit) {
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> {
      audit.readNames(name, scene.getRoot());
      audit.readSizes(name, scene.getRoot());
    });
    audit.measure(name, scene, scene::getRoot);
    audit.walk(name, scene, scene::getRoot);
  }

  // --- The notes of the periods ----------------------------------------------

  /** Here the link leads to the level of the Journal and creates nothing, and says so. */
  @ParameterizedTest
  @CsvSource({
    "SHOW_THREE_DAYS, Week 5, Show the week in the Journal",
    "SHOW_YEAR, 2027, Show the year in the Journal",
    "SHOW_LIST, Week 5, Show the week in the Journal"
  })
  void theLinkOfAPeriodSaysThatItLeadsToTheJournal(CommandId view, String title, String what) {
    open(
        1000,
        900,
        JournalDays.preferences(
            files, "[notes.weekly]\nmode = \"file\"\n[notes.yearly]\nmode = \"file\"\n"));
    show(CommandId.SHOW_AGENDA);
    show(view);
    HeadlessFx.waitUntil("links", () -> said().stream().anyMatch(text -> text.startsWith(title)));
    assertEquals(title + ", " + what, call(this::said).getFirst());
    HeadlessFx.run(() -> workbench.calendarNote().links().getFirst().fire());
    awaitPage();
    assertTrue(call(() -> workbench.journalView().level() != JournalLevel.DAY));
    assertFalse(files.root().resolve("journal").toFile().exists(), "nothing is created");
  }

  private List<String> said() {
    return workbench.calendarNote().links().stream().map(Node::getAccessibleText).toList();
  }

  // --- To be looked at -------------------------------------------------------

  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "1000, FRENCH", "760, ENGLISH", "760, FRENCH"})
  void images(int width, Language language) {
    messages = Messages.load(language);
    open(width, 940, JournalDays.preferences(files, ""));
    String end = "-" + width + "-" + language.name().substring(0, 2).toLowerCase(Locale.ROOT);
    show(CommandId.SHOW_AGENDA);
    Snapshots.save("agenda-day-panel" + end, scene);
    show(CommandId.SHOW_MONTH);
    openDay(TODAY);
    Snapshots.save("agenda-day-today" + end, scene);
    type(KeyCode.TAB, KeyCode.END);
    Snapshots.save("agenda-day-bottom" + end, scene);
    openDay(TODAY.minusDays(1));
    Snapshots.save("agenda-day-past" + end, scene);
  }
}
