package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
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
import orgami.app.editor.EditorControl;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.PageSubject;
import orgami.app.model.DateWords;
import orgami.app.model.SidebarItem;
import orgami.app.note.Passage;
import orgami.app.platform.SystemCalendar;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;

/** Links and dates that go to a day: to the Journal, and to the page of the day without tabs. */
@ExtendWith(HeadlessFx.class)
class DayLinksTest {
  private static final LocalDate DAY = LocalDate.of(2027, 2, 3);
  private static final String POND =
      """
      #+title: The pond
      By name [[2027-02-03][the name]], by file [[file:../journal/2027-02-03.org][the file]].
      Seen <2027-02-03 Wed 10:00>, noted [2027-02-03 Wed]--[2027-02-05 Fri], see [[2027-02-04]].
      """;

  @TempDir private Path directory;
  private final Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Path pond;
  private Workbench workbench;
  private MainWindow window;
  private Session session;
  private Scene scene;
  private NoteWindow panes;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.today = LocalDate.of(2026, 12, 2);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    if (panes != null) {
      panes.close();
    }
    files.close();
  }

  // --- The layout with tabs -----------------------------------------------------

  /**
   * Opens the Wiki on a note.
   *
   * @param settings more of the preferences of the notes
   */
  private void openWiki(String settings) {
    files.layout = Optional.empty();
    pond = files.write("notes/pond.org", POND);
    files.write("notes/other.org", "#+title: Other\n");
    files.preferences(
        "[notes]\nfile_id = false\nroots = [\"notes\", \"journal\"]\n"
            + settings
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]"
            + EntryWindow.ALL);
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
              SystemCalendar.NONE,
              Optional.empty());
    });
    HeadlessFx.show(window.stage(), 1000, 700);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> fx(workbench::isComplete));
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(window.commands().get(CommandId.SHOW_WIKI)::run);
    awaitWiki();
    choose(pond);
  }

  /** Clicks the line of a note. */
  private void choose(Path note) {
    int index =
        fx(() -> workbench.wikiView().lines().rows()).stream()
            .map(row -> row.key())
            .toList()
            .indexOf(new SidebarItem.Note(note));
    HeadlessFx.click(
        scene,
        () ->
            workbench.wikiView().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell && !cell.isEmpty() && cell.getIndex() == index)
                .findFirst()
                .orElseThrow()
                .lookup(".sidebar-name"));
    HeadlessFx.waitUntil("note", () -> shown().equals(Optional.of(note)));
    awaitWiki();
  }

  private Optional<Path> shown() {
    return fx(() ->
        workbench.wikiView().getScene() == null
            ? Optional.<Path>empty()
            : workbench.wikiView().pane().shownProperty().get().map(PageSubject::file));
  }

  private void awaitWiki() {
    HeadlessFx.waitUntil(
        "wiki",
        () -> fx(() -> workbench.wikiView().getScene() != null && workbench.wikiView().isReady()));
    HeadlessFx.awaitLayout(scene);
  }

  private Node run(String text) {
    return workbench.wikiView().pane().page().lookupAll(".page-run").stream()
        .filter(node -> node instanceof Text run && run.getText().contains(text))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no " + text));
  }

  private void awaitJournal(LocalDate day) {
    HeadlessFx.waitUntil(
        "journal",
        () ->
            fx(() ->
                workbench.journalView().getScene() != null
                    && workbench.journalView().isReady()
                    && workbench
                        .journalView()
                        .lines()
                        .filter(lines -> lines.day().equals(day))
                        .isPresent()));
    HeadlessFx.awaitLayout(scene);
    // Looking writes nothing, and nothing is asked.
    assertFalse(Files.exists(files.root().resolve("journal/" + day.plusDays(1) + ".org")));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
  }

  /** A click on a link or a date of a page, active or not; a range is its first day. */
  @ParameterizedTest
  @CsvSource({
    "the name, 2027-02-03",
    "the file, 2027-02-03",
    "10:00, 2027-02-03",
    "Fri, 2027-02-03",
    "2027-02-04, 2027-02-04"
  })
  void aClickGoesToTheJournalOnTheDay(String text, LocalDate day) {
    openWiki("");
    HeadlessFx.click(scene, () -> run(text));
    awaitJournal(day);
    assertFalse(Files.exists(files.root().resolve("journal")));
    assertEquals(POND, files.read(pond));
    HeadlessFx.run(window.commands().get(CommandId.SHOW_WIKI)::run);
    HeadlessFx.waitUntil("the Wiki as it was", () -> shown().equals(Optional.of(pond)));
  }

  @Test
  void theNoteOfTheDayIsShownInTheJournalAndNotInTheWiki() {
    files.write("journal/2027-02-03.org", "#+title: 2027-02-03\nA fox.\n");
    openWiki("");
    Snapshots.save("day-links-page", scene);
    HeadlessFx.click(scene, () -> run("the file"));
    awaitJournal(DAY);
    assertEquals(Optional.empty(), shown());
  }

  /** What links to a page names a day in words, and goes to it. */
  @Test
  void aNoteOfADayThatLinksHereIsADay() {
    files.write("journal/2027-02-03.org", "#+title: 2027-02-03\nAt [[file:../notes/pond.org]].\n");
    openWiki("");
    HeadlessFx.waitUntil("links", () -> fx(() -> links().size() == 1));
    Hyperlink row = fx(() -> links().getFirst());
    assertTrue(fx(row::getAccessibleText).startsWith("Journal of 3 February 2027"));
    HeadlessFx.run(row::fire);
    awaitJournal(DAY);
  }

  @Test
  void aHeadingOfTheDateTreeThatLinksHereIsADay() {
    files.write(
        "journal.org",
        "* 2027\n** 2027-02 February\n*** 2027-02-03 Wednesday\nAt [[file:notes/pond.org]].\n");
    openWiki("daily.mode = \"datetree\"\n");
    HeadlessFx.waitUntil("links", () -> fx(() -> links().size() == 1));
    Hyperlink row = fx(() -> links().getFirst());
    assertTrue(fx(row::getAccessibleText).contains("Journal of 3 February 2027"));
    HeadlessFx.run(row::fire);
    awaitJournal(DAY);
  }

  private List<Hyperlink> links() {
    return workbench.wikiView().pane().links();
  }

  // --- The layout with panes ------------------------------------------------------

  private void openEditor(String text) {
    panes = new NoteWindow(files, text, "[notes]\nfile_id = false\n");
    HeadlessFx.run(() ->
        panes.workbench.edit(
            Passage.wholeFile(
                panes.session.stateProperty().get().content().outline(panes.file).orElseThrow())));
    HeadlessFx.awaitLayout(panes.scene);
  }

  private void caretAt(String text) {
    HeadlessFx.run(() -> {
      EditorControl control = panes.control();
      var point = control.document().pointAt(control.text().indexOf(text) + 2);
      control.select(point, point);
    });
  }

  private void awaitDayPage() {
    String day = new DateWords(messages, files.today).full(DAY);
    HeadlessFx.waitUntil(
        "day page",
        () -> fx(() -> panes.workbench.dayPage().node().getScene() != null) && panes.says(day));
    assertFalse(Files.exists(files.root().resolve("journal")));
    assertEquals(List.of(), panes.banners());
  }

  /** Whatever names the day where the caret is. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "[[2027-02-03]]",
        "[[file:journal/2027-02-03.org][then]]",
        "<2027-02-03 Wed>",
        "[2027-02-03 Wed 10:00]",
        "[2027-02-03 Wed]--[2027-02-05 Fri]"
      })
  void openLinkGoesToTheDayPageWithoutTabs(String link) {
    String text = "* One\nSee " + link + " now.\n";
    openEditor(text);
    caretAt(link);
    panes.run(CommandId.FOLLOW_LINK);
    awaitDayPage();
    assertEquals(text, files.read(panes.file));
  }

  @Test
  void aDateOfAPlanningLineGoesToItsDayToo() {
    openEditor("* TODO One\nSCHEDULED: <2027-02-03 Wed>\n");
    caretAt("<2027");
    panes.run(CommandId.FOLLOW_LINK);
    awaitDayPage();
  }

  @Test
  void aDateThatIsInNoCalendarIsNone() {
    openEditor("* One\nSee [2027-02-30 Tue] and [[2027-02-30]].\n");
    caretAt("[2027");
    panes.run(CommandId.FOLLOW_LINK);
    HeadlessFx.waitUntil("told", () -> told().equals(messages.text("editor.link.none")));
  }

  private String told() {
    return fx(() ->
        panes.control().lookup(".editor-prompt") instanceof Label label && label.getText() != null
            ? label.getText()
            : "");
  }
}
