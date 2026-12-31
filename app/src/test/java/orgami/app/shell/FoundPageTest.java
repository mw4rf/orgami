package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.app.shell.EntryWindow.fx;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.text.Text;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.journal.FoundPage;
import orgami.app.journal.FoundRow;
import orgami.app.journal.JournalDay;
import orgami.app.journal.JournalPage;
import orgami.app.journal.PageSubject;
import orgami.app.journal.SearchKind;
import orgami.app.model.Banner;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.AccessibilityAudit;
import orgami.app.testing.AccessibilityBaseline;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;

/** The search page of the journal layout (plan/UI.md §3 and §4). */
@ExtendWith(HeadlessFx.class)
class FoundPageTest {
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

  /** Invented. */
  private static final String CLUB =
      """
      #+CATEGORY: Club
      * TODO Send the pond plan :garden:
      DEADLINE: <2026-12-02 Wed 18:00>
      The drawing of the pond is in the shed.
      - [ ] Copy it
      * Visit of the pond with the neighbours
      <2026-12-02 Wed 14:00-15:30>
      See [[file:notes/pond.org][the notes]].
      * DONE Measure the pond
      CLOSED: [2026-11-30 Mon 10:00]
      * TODO Order pond liner :shop:
      * Ideas for the pond
      """;

  private static final String POND =
      """
      #+title: The pond
      What was decided, and what is still open.
      * Shape of the pond
      A long side to the south.
      * TODO Choose the pond plants :garden:
      * Neighbours
      They would like to help.
      """;

  @TempDir private Path directory;
  private Messages messages = Messages.load(Language.ENGLISH);
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path club;
  private Path pond;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.layout = Optional.empty();
    files.today = TODAY;
    files.clock = Clock.fixed(Instant.parse("2026-12-02T09:40:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    if (window != null) {
      HeadlessFx.run(window.stage()::hide);
    }
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void preferences(String ui, String more) {
    files.preferences(
        "[ui]\n"
            + ui
            + "[notes]\nfile_id = false\nroots = [\"notes\"]\n[notes.daily]\ndirectory = \"days\"\n"
            + "[workspace]\nroots = ["
            + TestWorkspace.quoted(files.root())
            + "]\n"
            + more);
  }

  private void withPond() {
    club = files.write("club.org", CLUB);
    pond = files.write("notes/pond.org", POND);
    files.write("notes/birds.org", "#+title: Birds\nThey drink at the [[file:pond.org][pond]].\n");
    files.write("days/2026-12-02.org", "#+title: 2026-12-02\nFrost.\n");
    preferences("", "");
  }

  private void open(double width, double height) {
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
    HeadlessFx.show(window.stage(), width, height);
    scene = fx(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, one -> one.phase() instanceof Ready);
    awaitNote();
  }

  private void awaitJournal() {
    HeadlessFx.waitUntil(
        "journal", () -> isInSight(workbench.journalView()) && workbench.journalView().isReady());
    HeadlessFx.awaitLayout(scene);
  }

  /** The Journal is on today, whose note is there if the test has written one. */
  private void awaitNote() {
    awaitJournal();
    if (club != null) {
      HeadlessFx.waitUntil(
          "note",
          () ->
              scene.lookup(".status-file") instanceof Labeled label
                  && label.getText().equals("2026-12-02.org"));
      awaitJournal();
    }
  }

  private void awaitList(AgendaListView list) {
    HeadlessFx.waitUntil(
        "list",
        () ->
            list.getScene() != null && list.statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private static boolean isInSight(Node node) {
    return node != null && node.getScene() != null && EntryWindow.isInSight(node);
  }

  private void run(CommandId id) {
    HeadlessFx.waitUntil(id + " enabled", () -> !window.commands().get(id).disabled().get());
    HeadlessFx.run(window.commands().get(id)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private FoundPage page() {
    return workbench.foundPage();
  }

  private TextField field() {
    return page().field();
  }

  private void write(String text) {
    run(CommandId.SEARCH);
    HeadlessFx.run(() -> {
      field().setText(text);
      field().end();
    });
    HeadlessFx.waitUntil("results", page()::isReady);
    HeadlessFx.awaitLayout(scene);
  }

  private static String title(FoundRow row) {
    return row.entry()
        .map(EntryInfo::title)
        .orElseGet(() -> row.file().file().path().getFileName().toString());
  }

  private List<String> titles() {
    return fx(() -> page().list().getItems().stream().map(FoundPageTest::title).toList());
  }

  private String selected() {
    return fx(() -> page().selectedProperty().get().map(FoundPageTest::title).orElse(""));
  }

  private void choose(String title) {
    HeadlessFx.run(() -> field().requestFocus());
    int place = fx(() -> page().list().getSelectionModel().getSelectedIndex());
    for (int i = titles().indexOf(title) - place; i > 0; i--) {
      HeadlessFx.type(KeyCode.DOWN);
    }
    assertEquals(title, selected());
  }

  private static Stream<Node> all(Node node) {
    return node instanceof Parent parent
        ? Stream.concat(
            Stream.of(node), parent.getChildrenUnmodifiable().stream().flatMap(FoundPageTest::all))
        : Stream.of(node);
  }

  private List<String> texts(String type) {
    return fx(() ->
        all(page().node())
            .filter(node -> node.getStyleClass().contains(type) && isInSight(node))
            .map(node -> ((Labeled) node).getText())
            .toList());
  }

  /** What is said of the query; the field of the other layouts has another one, out of sight. */
  private Labeled problem() {
    return scene.getRoot().lookupAll(".query-problem").stream()
        .filter(Node::isVisible)
        .map(Labeled.class::cast)
        .findFirst()
        .orElseThrow();
  }

  private Bounds bounds(Node node) {
    return fx(() -> node.localToScene(node.getLayoutBounds()));
  }

  private void awaitPreview() {
    HeadlessFx.waitUntil("preview", () -> page().node().lookup(".found-preview .page-run") != null);
    HeadlessFx.waitUntil("links", () -> !texts("found-links-title").isEmpty());
    HeadlessFx.awaitLayout(scene);
  }

  private List<String> onDisk() {
    return Stream.of(club, pond).map(files::read).toList();
  }

  // --- The query -----------------------------------------------------------------

  /** The search of the other layouts is asked the same in {@link SearchTest}. */
  @Test
  void everyWayToAskFindsItsEntries() {
    SearchQueries.write(files);
    preferences("", SearchQueries.PREFERENCES);
    open(1000, 700);
    for (SearchQueries.Asked asked : SearchQueries.all()) {
      write(asked.query());
      HeadlessFx.waitUntil(
          asked.query(),
          Duration.ofSeconds(10),
          () -> titles().stream().sorted().toList().equals(asked.titles()));
    }
    for (SearchQueries.Refused refused : SearchQueries.refused()) {
      write(refused.query());
      assertEquals(refused.problem(), fx(() -> problem().getText()));
    }
  }

  @ParameterizedTest
  @CsvSource({
    "ENGLISH, :shop:, tag:shop",
    "ENGLISH, this week, date:this-week",
    "FRENCH, cette semaine :shop:, date:this-week tag:shop",
    "FRENCH, this week, date:this-week",
    "FRENCH, demain, date:tomorrow"
  })
  void theAddedWaysToWriteAreTheSameQueries(Language language, String added, String query) {
    messages = Messages.load(language);
    SearchQueries.write(files);
    preferences("", SearchQueries.PREFERENCES);
    open(1000, 700);
    write(added);
    List<String> found = titles();
    write(query);
    assertEquals(titles(), found);
  }

  @Test
  void anErrorIsToldWhereItIsAndTheLastResultsStay() {
    withPond();
    open(1000, 700);
    write(":garden: nope:x");
    Labeled problem = fx(this::problem);
    assertEquals("unknown filter (character 10)", fx(problem::getText));
    assertTrue(bounds(problem).getMinY() >= bounds(field()).getMaxY(), "under the field");
    assertEquals(List.of(), titles());

    write(":garden:");
    assertFalse(fx(problem::isVisible));
    assertEquals(2, titles().size());
    write(":garden: and");
    assertEquals("a condition is missing (character 13)", fx(problem::getText));
    assertEquals(2, titles().size());
    PseudoClass stale = PseudoClass.getPseudoClass("stale");
    assertTrue(fx(() -> page().list().getPseudoClassStates().contains(stale)));
    assertEquals(List.of("Results of the last valid query"), texts("found-count"));
    assertTrue(fx(() -> window.commands().get(CommandId.SAVE_SEARCH).disabled().get()));
    Snapshots.save("search-page-error", scene);

    run(CommandId.SHOW_JOURNAL);
    awaitNote();
    assertFalse(fx(problem::isVisible), "it goes with the page");
  }

  /** A condition is a token once the caret is past it, and a text again when it goes back. */
  @Test
  void aConditionIsATokenUntilTheCaretIsInIt() {
    withPond();
    open(1000, 700);
    write(":garden:");
    assertEquals(0, tokens(), "it is being typed");
    HeadlessFx.type(KeyCode.SPACE);
    HeadlessFx.awaitLayout(scene);
    assertEquals(1, tokens());
    Node token = fx(() -> page().node().lookup(".found-token"));
    assertTrue(bounds(token).getWidth() > 40);
    HeadlessFx.type(KeyCode.BACK_SPACE);
    HeadlessFx.awaitLayout(scene);
    assertEquals(0, tokens());
    HeadlessFx.type(KeyCode.BACK_SPACE);
    assertEquals(":garden", fx(() -> field().getText()));
  }

  private int tokens() {
    return fx(() ->
        (int)
            all(page().node())
                .filter(node -> node.getStyleClass().contains("found-token"))
                .count());
  }

  // --- The results ------------------------------------------------------------------

  @Test
  void theResultsAreByDayThenWithoutDateThenTheNotes() {
    withPond();
    open(1000, 700);
    write("pond");
    assertEquals(
        List.of(
            "Visit of the pond with the neighbours",
            "Send the pond plan",
            "Measure the pond",
            "Order pond liner",
            "Ideas for the pond",
            "birds.org",
            "pond.org",
            "Shape of the pond",
            "Choose the pond plants"),
        titles());
    assertEquals(List.of("Notes"), texts("found-group").stream().filter("Notes"::equals).toList());

    run(CommandId.SEARCH_AGENDA);
    assertEquals(List.of("Visit of the pond with the neighbours", "Send the pond plan"), titles());
    run(CommandId.SEARCH_TASKS);
    assertEquals(
        List.of(
            "Send the pond plan", "Measure the pond", "Order pond liner", "Choose the pond plants"),
        titles());
    run(CommandId.SEARCH_NOTES);
    assertEquals(
        List.of("birds.org", "pond.org", "Shape of the pond", "Choose the pond plants"), titles());
    run(CommandId.SEARCH_LINKS);
    assertEquals(List.of("Visit of the pond with the neighbours", "birds.org"), titles());
    assertEquals(
        List.of("Links"),
        fx(() ->
            all(page().node())
                .filter(node -> node instanceof ToggleButton one && one.isSelected())
                .map(node -> ((ToggleButton) node).getText())
                .toList()));
    assertEquals(SearchKind.LINKS, fx(() -> page().kindProperty().get()));
  }

  /**
   * An area that is no agenda keeps its entries out of the lists, not its notes out of a search.
   */
  @Test
  void theNotesOfAnAreaOutOfTheAgendaAreFound() {
    withPond();
    Path fish =
        files.write(
            "notes/fish.org",
            """
            #+title: Fish
            They need a deep [[file:pond.org][pond]].
            * TODO Buy fish for the pond :garden:
            SCHEDULED: <2026-12-02 Wed 09:00>
            * Food
            As the [[file:birds.org][birds of the pond]] have.
            * COMMENT The old pond
            """);
    files.write("notes/days/2026-12-01.org", "Ice on the pond.\n");
    files.write("notes/old.org_archive", "* The pond of last year\n");
    files.write(
        "other/plan.org", "See [[file:../notes/pond.org][the pond]].\n* A pond elsewhere\n");
    preferences(
        "",
        """
        [[workspace.area]]
        name = "Notes"
        paths = ["notes/**", "other/**"]
        agenda = false
        """);
    open(1000, 700);
    List<String> before = onDisk();
    List<String> entries =
        List.of(
            "Visit of the pond with the neighbours",
            "Send the pond plan",
            "Measure the pond",
            "Order pond liner",
            "Ideas for the pond");
    List<String> notes =
        List.of(
            "birds.org",
            "2026-12-01.org",
            "fish.org",
            "Buy fish for the pond",
            "Food",
            "pond.org",
            "Shape of the pond",
            "Choose the pond plants");
    write("pond");
    assertEquals(Stream.concat(entries.stream(), notes.stream()).toList(), titles());
    assertTrue(
        fx(() ->
            page().list().getItems().stream()
                .skip(entries.size())
                .allMatch(row -> row.group() instanceof FoundRow.Notes)));

    run(CommandId.SEARCH_AGENDA);
    assertEquals(entries.subList(0, 2), titles());
    run(CommandId.SEARCH_TASKS);
    assertEquals(List.of("Send the pond plan", "Measure the pond", "Order pond liner"), titles());
    run(CommandId.SEARCH_LINKS);
    assertEquals(
        List.of("Visit of the pond with the neighbours", "birds.org", "fish.org", "Food"),
        titles());
    run(CommandId.SEARCH_NOTES);
    assertEquals(notes, titles());

    // What is selected is followed in a note as in any file.
    choose("Food");
    files.write(
        fish,
        files
            .read(fish)
            .replace("* Food", "* Pond snails\n* Food")
            .getBytes(StandardCharsets.UTF_8));
    files.refresh(session, fish);
    HeadlessFx.waitUntil("changed", () -> titles().contains("Pond snails"));
    assertEquals("Food", selected());

    write("fish");
    run(CommandId.SEARCH_NOTES);
    choose("fish.org");
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "note in the Wiki",
        () ->
            fx(() ->
                workbench.wikiView().getScene() != null
                    && workbench.wikiView().file().equals(Optional.of(fish))));
    assertEquals(before, onDisk());
  }

  /** What the smoke check waits for. */
  @Test
  void theWindowIsCompleteWithTheResultsOrBlank() {
    withPond();
    open(1000, 700);
    run(CommandId.SEARCH);
    HeadlessFx.waitUntil("blank", () -> workbench.isComplete());
    assertTrue(fx(() -> isInSight(page().node())));
    HeadlessFx.run(() -> {
      field().setText("pond");
      assertFalse(workbench.isComplete(), "it is being searched");
    });
    HeadlessFx.waitUntil("results", () -> workbench.isComplete());
    assertEquals(9, titles().size());
  }

  @Test
  void theSelectionStaysWhenTheFilesChange() {
    withPond();
    open(1000, 700);
    write("pond");
    choose("Order pond liner");
    files.write(
        club,
        CLUB.replace("* Ideas", "* TODO Fill the pond\n* Ideas").getBytes(StandardCharsets.UTF_8));
    files.refresh(session, club);
    HeadlessFx.waitUntil("changed", () -> titles().contains("Fill the pond"));
    assertEquals("Order pond liner", selected());
  }

  /** There may be thousands: only the lines in sight are made. */
  @Test
  void manyResultsHaveFewCells() {
    StringBuilder text = new StringBuilder();
    for (int i = 0; i < 5000; i++) {
      text.append("* TODO Row ").append(i).append('\n');
    }
    files.write("many.org", text.toString());
    preferences("", "");
    open(1000, 700);
    write("row");
    assertEquals(5000, titles().size());
    assertTrue(
        fx(() ->
            all(page().node()).filter(node -> node.getStyleClass().contains("found-row")).count()
                < 60));
  }

  @Test
  void theSelectedResultHasAnArrowAndADayWithoutATimeADash() {
    withPond();
    files.write("fence.org", "* TODO Paint the pond fence\nSCHEDULED: <2026-12-02 Wed>\n");
    open(1000, 700);
    write("pond");
    for (String title : List.of("Paint the pond fence", "Order pond liner", "pond.org")) {
      choose(title);
      HeadlessFx.awaitLayout(scene);
      HeadlessFx.run(() -> {
        List<Node> arrows = inSight(".found-arrow");
        assertEquals(1, arrows.size(), "on the selected line only");
        Node line = arrows.getFirst().getParent();
        assertTrue(isIn(page().selectedNode(), line));
        Node file = line.lookup(".found-file");
        assertTrue(
            arrows.getFirst().getBoundsInParent().getMinX() >= file.getBoundsInParent().getMaxX());
      });
    }
    HeadlessFx.run(() -> {
      for (Node row : inSight(".found-row")) {
        if (((ListCell<?>) row).getItem() instanceof FoundRow found) {
          String time = ((Labeled) row.lookup(".found-time")).getText();
          assertEquals(found.day().isEmpty(), time.isEmpty(), "nothing where no result has a time");
          assertEquals(found.day().isPresent() && found.time().isEmpty(), time.equals("—"));
        }
      }
    });
  }

  /** The place of the arrow comes from the name of the file, not from a title that is cut. */
  @Test
  void theArrowTakesNoRoomFromALongTitle() {
    withPond();
    String title = "Quince " + "and pear and apple and plum ".repeat(5).strip();
    files.write("a-file-with-a-name-of-its-own.org", "* " + title + "\n");
    open(640, 700);
    write("quince");
    HeadlessFx.run(() -> {
      Node line = inSight(".found-arrow").getFirst().getParent();
      Labeled file = (Labeled) line.lookup(".found-file");
      Node drawn = line.lookup(".found-title");
      double room = line.getLayoutBounds().getWidth() - drawn.getLayoutX();
      double end = room - drawn.getLayoutBounds().getWidth();
      assertTrue(file.getWidth() < file.prefWidth(-1), "the name is cut");
      // What is after the title is no wider than the name was with the margin of the line.
      assertTrue(end <= file.prefWidth(-1) + 22, end + " after a name of " + file.prefWidth(-1));
    });
  }

  private List<Node> inSight(String selector) {
    return page().node().lookupAll(selector).stream().filter(EntryWindow::isInSight).toList();
  }

  // --- The preview ------------------------------------------------------------------

  @Test
  void theSelectedResultIsAPageToRead() {
    withPond();
    open(1000, 700);
    List<String> before = onDisk();
    write("shed");
    assertEquals("Send the pond plan", selected());
    awaitPreview();
    assertEquals(List.of("Nothing links here"), texts("found-links-title"));
    assertTrue(
        fx(() -> all(page().node()).filter(CheckBox.class::isInstance).allMatch(Node::isDisabled)));

    write("file:pond");
    run(CommandId.SEARCH_NOTES);
    choose("pond.org");
    HeadlessFx.waitUntil(
        "links", () -> texts("found-links-title").equals(List.of("2 links to here")));
    HeadlessFx.run(() -> field().requestFocus());
    HeadlessFx.type(KeyCode.TAB);
    assertFalse(fx(() -> field().isFocused()));
    assertTrue(fx(() -> isIn(page().node().lookup(".found-preview"), scene.getFocusOwner())));
    assertTrue(texts("found-key-word").contains("Back to the search"));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertTrue(fx(() -> field().isFocused()));
    assertEquals("file:pond", fx(() -> field().getText()));
    assertEquals(before, onDisk());
  }

  private void clickPencil() {
    awaitPreview();
    HeadlessFx.awaitLayout(scene);
    Node pencil = fx(() -> page().node().lookup(".found-preview .page-pencil"));
    assertEquals(messages.text("page.edit"), fx(pencil::getAccessibleText));
    HeadlessFx.click(scene, () -> pencil);
  }

  /** The editor is open on a text, with the keyboard. */
  private void awaitEditor(String start) {
    HeadlessFx.waitUntil(
        "editor",
        () ->
            fx(() ->
                workbench.notes().isOpen()
                    && workbench.notes().editor().focusedProperty().get()
                    && workbench.notes().editor().text().startsWith(start)));
    HeadlessFx.awaitLayout(scene);
  }

  /** The pencil goes where Enter goes, and does there what the pencil of the page does. */
  @Test
  void thePencilOfThePreviewOpensTheResultToBeWritten() {
    withPond();
    Path shop = files.write("shop.org", "* TODO Order a hose\nThirty metres.\n");
    open(1000, 700);
    List<String> before = onDisk();

    write("pond");
    choose("Visit of the pond with the neighbours");
    clickPencil();
    awaitEditor("<2026-12-02 Wed 14:00-15:30>\nSee");
    assertTrue(fx(() -> workbench.journalView().pane().isEditor()), "in the page of the Journal");
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitLine("Visit of the pond with the neighbours");

    write("file:pond");
    run(CommandId.SEARCH_NOTES);
    choose("pond.org");
    clickPencil();
    awaitEditor("#+title: The pond");
    assertTrue(fx(() -> workbench.wikiView().pane().isEditor()), "in the page of the Wiki");
    HeadlessFx.type(KeyCode.ESCAPE);

    // Without a date and out of the notes, a result is in the outline of its file.
    write("hose");
    clickPencil();
    awaitEditor("Thirty metres.");
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitOutlineOf(shop);
    assertEquals(before, onDisk());
  }

  /** What the agenda of the day leaves out is edited in its file. */
  @Test
  void thePencilOfWhatItsDayLeavesOut() {
    withPond();
    // Without the part Done, the day leaves out what was closed on it.
    preferences("[ui.journal]\nparts = [\"schedule\", \"to-do\"]\n", "");
    files.write(
        "past.org", "* DONE Rake the leaves\nCLOSED: [2026-11-30 Mon 10:00]\nUnder the oak.\n");
    open(1000, 700);
    write("closed:any and rake");
    clickPencil();
    awaitEditor("Under the oak.");
    assertFalse(fx(() -> workbench.journalView().pane().isEditor()));
  }

  /** The preview is only read: a link to a note that is not there says so, and makes none. */
  @Test
  void aLinkOfThePreviewOffersNoNote() {
    withPond();
    files.write("ask.org", "* Quince tree\nAsk [[file:notes/hedge.org][Hedge]] first.\n");
    open(1000, 700);
    write("quince");
    awaitPreview();
    HeadlessFx.click(
        scene,
        () ->
            page().node().lookupAll(".found-preview .page-run").stream()
                .filter(node -> node instanceof Text run && run.getText().contains("Hedge"))
                .findFirst()
                .orElseThrow());
    HeadlessFx.waitUntil("told", () -> fx(() -> window.banners().banners().size() == 1));
    Banner told = fx(() -> window.banners().banners().getFirst());
    assertEquals(List.of(), told.actions());
    assertEquals(
        messages.text(
            "editor.link.not-a-workspace-file.named", files.root().resolve("notes/hedge.org")),
        told.title());
  }

  @Test
  void aNameOfNoNoteIsToldInThePreview() {
    withPond();
    files.write("ask.org", "* Quince tree\nAsk [[Hedge row]] first.\n");
    open(1000, 700);
    write("quince");
    awaitPreview();
    HeadlessFx.click(
        scene,
        () ->
            page().node().lookupAll(".found-preview .page-run").stream()
                .filter(node -> node instanceof Text run && run.getText().contains("Hedge"))
                .findFirst()
                .orElseThrow());
    HeadlessFx.waitUntil("told", () -> fx(() -> window.banners().banners().size() == 1));
    Banner told = fx(() -> window.banners().banners().getFirst());
    assertEquals(List.of(), told.actions());
    assertEquals(messages.text("editor.link.no-note", "Hedge row"), told.title());
  }

  @ParameterizedTest
  @ValueSource(strings = {"Hedge day", "2027-02-03 Wed"})
  void aLinkToADayAndADateOfThePreviewGoToTheJournal(String text) {
    withPond();
    files.write(
        "ask.org", "* Quince tree\nAsk [[2027-02-03][Hedge day]], noted [2027-02-03 Wed].\n");
    open(1000, 700);
    write("quince");
    awaitPreview();
    HeadlessFx.click(
        scene,
        () ->
            page().node().lookupAll(".found-preview .page-run").stream()
                .filter(node -> node instanceof Text run && run.getText().contains(text))
                .findFirst()
                .orElseThrow());
    awaitJournal();
    assertEquals(
        Optional.of(LocalDate.of(2027, 2, 3)),
        fx(() -> workbench.journalView().day().map(lines -> lines.day())));
    assertEquals(List.of(), fx(() -> window.banners().banners()));
  }

  private static boolean isIn(Node node, Node one) {
    return one != null && (one == node || isIn(node, one.getParent()));
  }

  // --- The keys -----------------------------------------------------------------------

  @Test
  void enterOpensEachResultWhereItLives() {
    withPond();
    open(1000, 700);
    List<String> before = onDisk();

    write("pond");
    choose("Visit of the pond with the neighbours");
    HeadlessFx.type(KeyCode.ENTER);
    awaitLine("Visit of the pond with the neighbours");
    assertTrue(fx(() -> isIn(workbench.journalView(), scene.getFocusOwner())));

    // Another line of the same day, whose lines are there already.
    write("pond");
    choose("Send the pond plan");
    HeadlessFx.type(KeyCode.ENTER);
    awaitLine("Send the pond plan");

    write("pond");
    choose("Order pond liner");
    HeadlessFx.type(KeyCode.ENTER);
    awaitOutlineOf(club);
    HeadlessFx.waitUntil(
        "selected",
        () ->
            workbench.selectedEntriesProperty().get().stream()
                .map(EntryInfo::title)
                .toList()
                .equals(List.of("Order pond liner")));

    write("pond");
    choose("pond.org");
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "note in the Wiki",
        () ->
            fx(() ->
                workbench.wikiView().getScene() != null
                    && workbench.wikiView().file().equals(Optional.of(pond))));

    // The agenda of a day leaves out what is finished: it is shown in its file.
    write("measure");
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "finished entry",
        () ->
            workbench.selectedEntriesProperty().get().stream()
                .map(EntryInfo::title)
                .toList()
                .equals(List.of("Measure the pond")));
    awaitOutlineOf(club);
    assertEquals(before, onDisk());
  }

  /**
   * The Journal is on today with the line of an entry selected, and shows the page of the entry.
   */
  private void awaitLine(String title) {
    awaitJournal();
    JournalPage journal = workbench.journalView();
    assertEquals(Optional.of(title), fx(() -> journal.entry().map(EntryInfo::title)));
    assertEquals(Optional.of(TODAY), fx(() -> journal.day().map(JournalDay::day)));
    PseudoClass chosen = PseudoClass.getPseudoClass("selected");
    assertEquals(
        List.of(title),
        fx(() ->
            all(journal)
                .filter(node -> node.getStyleClass().contains("journal-row"))
                .filter(node -> node.getPseudoClassStates().contains(chosen))
                .flatMap(FoundPageTest::all)
                .filter(node -> node.getStyleClass().contains("journal-row-title"))
                .map(node -> ((Text) node).getText())
                .toList()));
    assertEquals(
        Optional.of(title),
        fx(() -> journal.pane().asked().flatMap(PageSubject::ofEntry).map(EntryInfo::title)));
    assertEquals(
        List.of(title),
        fx(() ->
            workbench.selectedEntriesProperty().get().stream().map(EntryInfo::title).toList()));
  }

  /** The lines of the day may leave an entry out: it is shown in its file. */
  @Test
  void enterOpensWhatItsDayLeavesOutInItsFile() {
    withPond();
    Path past =
        files.write(
            "past.org",
            """
            * DONE Sweep the terrace
            SCHEDULED: <2026-12-01 Tue 09:00>
            * DONE Oil the gate
            SCHEDULED: <2026-12-02 Wed 09:00>
            """);
    preferences("", "[agenda]\nskip_scheduled_if_done = true\n");
    open(1000, 700);
    List<String> before = onDisk();
    // One on the day of the Journal, and one on another day.
    for (String title : List.of("Oil the gate", "Sweep the terrace")) {
      write(title);
      assertEquals(title, selected());
      assertTrue(fx(() -> page().selectedProperty().get().orElseThrow().day().isPresent()));
      HeadlessFx.type(KeyCode.ENTER);
      awaitOutlineOf(past);
      HeadlessFx.waitUntil(
          "selected",
          () ->
              workbench.selectedEntriesProperty().get().stream()
                  .map(EntryInfo::title)
                  .toList()
                  .equals(List.of(title)));
    }
    // The Journal is on the other day now: the lines of this one are still to be made.
    write("visit");
    HeadlessFx.type(KeyCode.ENTER);
    awaitLine("Visit of the pond with the neighbours");
    assertEquals(before, onDisk());
  }

  private void awaitOutlineOf(Path file) {
    HeadlessFx.waitUntil(
        "outline",
        () ->
            isInSight(workbench.outline().outline().list())
                && scene.lookup(".status-file") instanceof Labeled label
                && label.getText().equals(file.getFileName().toString()));
  }

  /** Enter right after the last letter opens what these letters find. */
  @Test
  void enterWaitsForTheResults() {
    withPond();
    open(1000, 700);
    run(CommandId.SEARCH);
    HeadlessFx.run(() -> field().setText("liner"));
    HeadlessFx.type(KeyCode.ENTER);
    awaitOutlineOf(club);
  }

  @Test
  void escapeEmptiesTheFieldThenLeaves() {
    withPond();
    open(1000, 700);
    write("pond");
    assertTrue(texts("found-key-word").contains("Clear"));
    HeadlessFx.type(KeyCode.ESCAPE);
    HeadlessFx.awaitLayout(scene);
    assertEquals("", fx(() -> field().getText()));
    assertTrue(fx(() -> field().isFocused()));
    assertEquals(List.of(), titles());
    assertTrue(texts("found-key-word").contains("Leave"));
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitNote();
    assertFalse(fx(() -> isInSight(page().node())));
  }

  // --- The view -----------------------------------------------------------------------

  @ParameterizedTest
  @CsvSource({
    "SEARCH_ALL, tag:garden",
    "SEARCH_AGENDA, tag:garden and date:any",
    "SEARCH_TASKS, tag:garden and todo:any",
    "SEARCH_NOTES, tag:garden and file:notes/",
    "SEARCH_JOURNAL, tag:garden and file:days/"
  })
  void theSearchIsSavedAsAViewOfItsKind(CommandId kind, String query) {
    withPond();
    open(1000, 700);
    List<String> before = onDisk();
    write(":garden:");
    run(kind);
    run(CommandId.SAVE_SEARCH);
    assertTrue(texts("found-key-word").contains("Cancel"));
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(":garden:", fx(() -> field().getText()), "Escape closed the row only");
    run(CommandId.SAVE_SEARCH);
    HeadlessFx.run(() -> ((TextField) scene.getFocusOwner()).setText("Garden"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "saved", () -> files.read(files.preferencesFile()).contains("name = \"Garden\""));
    assertTrue(
        files.read(files.preferencesFile()).contains("query = \"" + query + "\""),
        files.read(files.preferencesFile()));
    awaitList(workbench.list().list());
    assertEquals(before, onDisk());
  }

  /** An inactive date gives a day to a result only if the query asks for it, as a closing date. */
  @Test
  void theViewOfADateThatIsAskedForKeepsIt() {
    withPond();
    files.write("said.org", "* Quince tree\nSaid on [2026-11-30 Mon].\n");
    open(1000, 700);
    write("inactive:any and quince");
    run(CommandId.SEARCH_AGENDA);
    assertEquals(List.of("Quince tree"), titles());
    run(CommandId.SAVE_SEARCH);
    HeadlessFx.run(() -> ((TextField) scene.getFocusOwner()).setText("Said"));
    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil(
        "saved", () -> files.read(files.preferencesFile()).contains("name = \"Said\""));
    assertTrue(
        files
            .read(files.preferencesFile())
            .contains("query = \"inactive:any and quince and (date:any or inactive:any)\""),
        files.read(files.preferencesFile()));
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void theRowOfTheNameSaysWhatTheViewCannotHave(Language language) {
    messages = Messages.load(language);
    withPond();
    open(1000, 700);
    // Every result is an entry of the lists.
    write(":garden:");
    run(CommandId.SEARCH_NOTES);
    run(CommandId.SAVE_SEARCH);
    assertEquals(List.of(), texts("save-problem"));
    HeadlessFx.type(KeyCode.ESCAPE);

    write("pond");
    run(CommandId.SEARCH_NOTES);
    run(CommandId.SAVE_SEARCH);
    String some = messages.text("search.page.save.files");
    assertEquals(List.of(some), texts("save-problem"));
    Snapshots.save("search-page-save-files-" + language.name().toLowerCase(Locale.ROOT), scene);
    run(CommandId.SEARCH_TASKS);
    run(CommandId.SAVE_SEARCH);
    assertEquals(List.of(), texts("save-problem"));

    // The same results, of which the lists have none any more; the row stays open.
    run(CommandId.SEARCH_NOTES);
    run(CommandId.SAVE_SEARCH);
    assertEquals(List.of(some), texts("save-problem"));
    preferences(
        "", "[[workspace.area]]\nname = \"Notes\"\npaths = [\"notes/**\"]\nagenda = false\n");
    session.refresh();
    HeadlessFx.waitUntil(
        "none",
        () -> texts("save-problem").equals(List.of(messages.text("search.page.save.files.none"))));
  }

  // --- To be looked at -----------------------------------------------------------------

  /** Each is drawn in light and in dark. */
  @ParameterizedTest
  @CsvSource({"1000, ENGLISH", "760, ENGLISH", "1000, FRENCH", "640, FRENCH"})
  void images(double width, Language language) {
    messages = Messages.load(language);
    withPond();
    open(width, 700);
    String name = "search-page-" + (int) width + "-" + language.name().toLowerCase(Locale.ROOT);
    run(CommandId.SEARCH);
    Snapshots.save(name + "-empty", scene);
    write("todo:any " + (language == Language.FRENCH ? "cette semaine" : "this week") + " or pond");
    choose("Order pond liner");
    choose("birds.org");
    awaitPreview();
    Snapshots.save(name, scene);
    run(CommandId.SAVE_SEARCH);
    Snapshots.save(name + "-saving", scene);
  }

  @ParameterizedTest
  @CsvSource({"light", "dark"})
  void nothingIsWorseThanRecorded(String theme) {
    withPond();
    preferences("theme = \"" + theme + "\"\n", "");
    open(1000, 700);
    AccessibilityAudit audit = new AccessibilityAudit();
    audited(audit, "search page, blank", () -> run(CommandId.SEARCH));
    audited(
        audit,
        "search page",
        () -> {
          write("pond");
          awaitPreview();
        });
    audited(audit, "search page, saving", () -> run(CommandId.SAVE_SEARCH));
    AccessibilityBaseline.check("search-page-" + theme, audit);
  }

  private void audited(AccessibilityAudit audit, String name, Runnable opening) {
    opening.run();
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.run(() -> audit.readNames(name, page().node()));
    audit.measure(name, scene, () -> page().node());
    audit.walk(name, scene, () -> page().node());
  }

  // --- What a new search starts with --------------------------------------------

  @ParameterizedTest
  @CsvSource({"all, ALL", "agenda, AGENDA", "tasks, TASKS", "notes, NOTES", "links, LINKS"})
  void aSearchStartsWithTheKindOfThePreferences(String word, SearchKind kind) {
    withPond();
    open(1000, 700);
    String text = files.read(files.preferencesFile()) + "[search]\nkind = \"" + word + "\"\n";
    files.preferences(text);
    session.refresh();
    TestWorkspace.await(session, state -> state.preferences().search().kind().word().equals(word));
    run(CommandId.SEARCH);
    HeadlessFx.waitUntil("kind", () -> page().kindProperty().get() == kind);
  }

  @Test
  void theResultIsNotShownAsAPageIfThePreferencesSaySo() {
    withPond();
    preferences("", "[search]\npreview = false\n");
    open(1000, 700);
    run(CommandId.SEARCH);
    HeadlessFx.run(() -> field().setText("pond"));
    HeadlessFx.waitUntil("results", () -> page().isReady() && !titles().isEmpty());
    HeadlessFx.run(() -> page().list().getSelectionModel().select(0));
    HeadlessFx.awaitLayout(scene);
    assertFalse(
        fx(() -> {
          Node preview = page().node().lookup(".found-preview");
          return preview != null && isInSight(preview);
        }));
    assertFalse(
        fx(() ->
            page().node().lookupAll(".found-key-word").stream()
                .anyMatch(
                    word -> word.isVisible() && ((Labeled) word).getText().equals("Preview"))));
    Snapshots.save("found-without-preview", scene);
  }
}
