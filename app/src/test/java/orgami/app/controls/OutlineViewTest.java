package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.Commands;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem;
import orgami.app.model.ListItem.Branch;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.OutlinePage;
import orgami.app.views.Pages;
import orgami.app.work.Background;

/** The page of a file, on files that other programs write. */
@ExtendWith(HeadlessFx.class)
class OutlineViewTest {
  private static final double HEIGHT = 700;

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private OutlinePage page;
  private AgendaListView view;
  private Scene scene;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void open(Path file) {
    session = files.open();
    Messages messages = Messages.load(Language.ENGLISH);
    page =
        HeadlessFx.call(() ->
            new OutlinePage(
                Background.standard(),
                messages,
                new Pages(new Commands(messages, Map.of()), messages),
                _ -> {}));
    view = page.outline().list();
    scene = Snapshots.show((Parent) page.node(), 900, HEIGHT);
    show(file);
  }

  private void show(Path file) {
    SessionState state = HeadlessFx.call(() -> session.stateProperty().get());
    HeadlessFx.run(() -> page.show(state, state.content().files().get(file)));
    awaitOutline();
  }

  private void awaitOutline() {
    HeadlessFx.waitUntil(
        "outline",
        Duration.ofMinutes(1),
        () -> view.statusProperty().get() == AgendaListView.Status.READY);
    HeadlessFx.awaitLayout(scene);
  }

  private void notes(String text) {
    files.withDemo();
    open(files.write("notes.org", text));
  }

  private List<EntryRow> rows() {
    return HeadlessFx.call(() ->
        view.listProperty().get().items().stream()
            .filter(EntryRow.class::isInstance)
            .map(EntryRow.class::cast)
            .toList());
  }

  private List<String> titles() {
    return rows().stream().map(EntryRow::plainTitle).toList();
  }

  private List<String> selected() {
    return HeadlessFx.call(
        () -> page.outline().selectedRows().stream().map(EntryRow::plainTitle).toList());
  }

  private void select(String title) {
    assertTrue(HeadlessFx.call(() -> page.outline().select(row -> row.plainTitle().equals(title))));
    HeadlessFx.awaitLayout(scene);
  }

  private void type(KeyCode key) {
    HeadlessFx.type(key);
    HeadlessFx.awaitLayout(scene);
  }

  private Stream<Node> shown(String styleClass) {
    return view.lookupAll(styleClass).stream().filter(Node::isVisible);
  }

  private EntryRowNode node(String title) {
    return HeadlessFx.call(() ->
        shown(".entry-row")
            .map(EntryRowNode.class::cast)
            .filter(row -> row.row().plainTitle().equals(title))
            .findFirst()
            .orElseThrow());
  }

  private double top(String title) {
    EntryRowNode row = node(title);
    return HeadlessFx.call(row::getLayoutY);
  }

  // --- The demonstration -----------------------------------------------------

  @Test
  void theDemoOpensWithTwoLevels() {
    files.withDemo();
    open(files.demo());

    List<EntryRow> rows = rows();
    long expected =
        HeadlessFx.call(() -> session.stateProperty().get().content())
            .outline(files.demo())
            .orElseThrow()
            .entries()
            .stream()
            .filter(entry -> entry.entry().level() <= 2)
            .count();
    assertEquals(expected, rows.size());
    assertEquals("CNALBA", rows.get(0).plainTitle());
    assertEquals("Conseil", rows.get(1).plainTitle());
    assertTrue(rows.stream().allMatch(row -> row.branch().orElseThrow().depth() <= 1));
    assertTrue(
        rows.stream()
            .filter(row -> row.branch().orElseThrow().depth() == 0)
            .noneMatch(row -> row.branch().orElseThrow().state() == Branch.State.CLOSED));

    // A heading that is no task shows no badge and no mark, and starts where a badge would.
    EntryRowNode heading = node("Conseil");
    HeadlessFx.run(() -> {
      assertFalse(heading.lookup(".keyword-badge").isVisible());
      assertFalse(heading.lookup(".state-mark").isVisible());
      assertTrue(heading.lookup(".inline-title").getLayoutX() < 60);
    });
    Snapshots.save("outline-demo", scene);

    HeadlessFx.run(page.outline()::unfoldAll);
    HeadlessFx.awaitLayout(scene);
    assertTrue(rows().size() > 200);
    Snapshots.save("outline-demo-unfolded", scene);
    HeadlessFx.run(page.outline()::foldAll);
    HeadlessFx.awaitLayout(scene);
    assertTrue(rows().stream().allMatch(row -> row.branch().orElseThrow().depth() == 0));
    Snapshots.save("outline-demo-folded", scene);
  }

  // --- Folding ---------------------------------------------------------------

  private static final String TREE =
      """
      #+STARTUP: overview
      * One
      ** TODO Two
      *** Three
      ** Four
      * Five
      """;

  @Test
  void theKeysWalkTheTree() {
    notes(TREE);
    HeadlessFx.run(view::requestFocus);
    select("One");
    type(KeyCode.RIGHT);
    assertEquals(List.of("One", "Two", "Four", "Five"), titles());
    assertEquals(List.of("One"), selected());
    type(KeyCode.RIGHT);
    assertEquals(List.of("Two"), selected());
    type(KeyCode.RIGHT);
    type(KeyCode.RIGHT);
    assertEquals(List.of("Three"), selected());
    // Nothing to unfold.
    type(KeyCode.RIGHT);
    assertEquals(List.of("Three"), selected());
    type(KeyCode.LEFT);
    assertEquals(List.of("Two"), selected());
    type(KeyCode.LEFT);
    assertEquals(List.of("One", "Two", "Four", "Five"), titles());
    type(KeyCode.LEFT);
    type(KeyCode.LEFT);
    assertEquals(List.of("One", "Five"), titles());
    assertEquals(List.of("One"), selected());

    typed("*");
    assertEquals(List.of("One", "Two", "Three", "Four", "Five"), titles());
    typed("-");
    assertEquals(List.of("One", "Five"), titles());
    typed("+");
    assertEquals(5, titles().size());
    // Letters still go to a title.
    typed("f");
    assertEquals(List.of("Four"), selected());
  }

  private void typed(String character) {
    HeadlessFx.run(() ->
        view.fireEvent(
            new KeyEvent(
                KeyEvent.KEY_TYPED, character, "", KeyCode.UNDEFINED, false, false, false, false)));
    HeadlessFx.awaitLayout(scene);
  }

  @Test
  void theArrowFoldsAndTheSelectionGoesToWhatIsAround() {
    notes(TREE);
    HeadlessFx.click(node("One").lookup(".disclosure"));
    HeadlessFx.awaitLayout(scene);
    assertEquals(4, titles().size());
    // Folding is not selecting.
    assertEquals(List.of(), selected());
    HeadlessFx.click(node("Two").lookup(".disclosure"));
    HeadlessFx.awaitLayout(scene);
    select("Three");
    HeadlessFx.click(node("One").lookup(".disclosure"));
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("One", "Five"), titles());
    assertEquals(List.of("One"), selected());
    HeadlessFx.click(node("One").lookup(".disclosure"));
    HeadlessFx.awaitLayout(scene);
    // What was unfolded inside still is.
    assertEquals(List.of("One", "Two", "Three", "Four", "Five"), titles());
  }

  @Test
  void anEditOfAnotherProgramKeepsFoldingSelectionAndPlace() {
    StringBuilder text = new StringBuilder("#+STARTUP: overview\n");
    for (int i = 0; i < 60; i++) {
      text.append("* E").append(i).append("\n** TODO C").append(i).append("\n*** D").append(i);
      text.append('\n');
    }
    notes(text.toString());
    Path file = files.root().resolve("notes.org");
    select("E40");
    HeadlessFx.run(view::requestFocus);
    type(KeyCode.RIGHT);
    select("C40");
    double before = top("C40");
    int bindings = HeadlessFx.call(() -> skin().bindings());

    files.edit(file, "* E10\n", "* New\n** Inside\n* E10\n");
    files.edit(file, "** TODO C40\n", "** DONE C40\nA note.\n");
    TestWorkspace.refresh(session);
    show(file);

    List<String> titles = titles();
    assertEquals(62, titles.size());
    assertEquals(List.of("E39", "E40", "C40", "E41"), titles.subList(40, 44));
    assertEquals(List.of("C40"), selected());
    assertTrue(rows().get(42).done());
    assertEquals(before, top("C40"), 0.5);
    assertEquals(1, HeadlessFx.call(() -> skin().bindings()) - bindings);

    // Another file, and back.
    show(files.demo());
    assertEquals(List.of(), selected());
    assertTrue(titles().contains("CNALBA"));
    show(file);
    assertEquals(titles, titles());
  }

  private AgendaListSkin skin() {
    return (AgendaListSkin) view.getSkin();
  }

  // --- Text and banner -------------------------------------------------------

  private static final String TEXTS =
      """
      #+TITLE: Notes
      This file keeps what the *association* decides.

      * Meetings
      ** TODO [#A] Prepare the [[https://example.org][agenda]] :visio:
      DEADLINE: <2026-12-04 Fri 18:00>
      :PROPERTIES:
      :ID: 1
      :END:
      Ask everyone for their /subjects/ before Friday.
      - the budget
        - of this year
      - the premises
      ** Minutes
      #+begin_src
      code
      #+end_src
      * Statutes
      Adopted in =2019=.
      """;

  @Test
  void theFirstLinesOfTheTextsAreShownOnDemand() {
    notes(TEXTS);
    HeadlessFx.run(view::requestFocus);
    select("Prepare the agenda");
    int size = HeadlessFx.call(() -> view.listProperty().get().size());

    HeadlessFx.run(page::toggleBodies);
    awaitOutline();
    HeadlessFx.waitUntil("texts", () -> view.listProperty().get().size() > size);
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of("Prepare the agenda"), selected());
    long lines =
        HeadlessFx.call(() ->
            view.listProperty().get().items().stream()
                .filter(ListItem.BodyLine.class::isInstance)
                .count());
    assertEquals(1 + 3 + 3 + 1, lines);
    Snapshots.save("outline-text", scene);
    // A line of text is no entry.
    HeadlessFx.click(HeadlessFx.call(() -> shown(".body-line").findFirst().orElseThrow()));
    assertEquals(List.of("Prepare the agenda"), selected());

    HeadlessFx.run(page::toggleBodies);
    HeadlessFx.waitUntil("no texts", () -> view.listProperty().get().size() == size);
  }

  @Test
  void aFileThatCannotBeWrittenSaysWhy() {
    files.withDemo();
    Path archive = files.write("old.org_archive", TREE);
    files.write("agenda/latin.org", "x");
    files.write(files.root().resolve("agenda/latin.org"), new byte[] {'*', ' ', (byte) 0xe9});
    open(files.demo());
    assertFalse(HeadlessFx.call(() -> page.node().lookup(".file-banner").isVisible()));
    Path latin = files.root().resolve("agenda/latin.org");
    show(latin);
    String text = HeadlessFx.call(() -> ((Label) page.node().lookup(".file-banner")).getText());
    assertTrue(text.contains("not valid UTF-8"), text);
    assertFalse(HeadlessFx.call(() -> page.outline().isVisible()));
    boolean listed =
        HeadlessFx.call(() -> session.stateProperty().get().content().files().containsKey(archive));
    if (listed) {
      show(archive);
      assertTrue(HeadlessFx.call(() -> page.outline().isVisible()));
    }
  }

  // --- Size ------------------------------------------------------------------

  /** As in AgendaListViewTest: durations are printed for the report, only counts are asserted. */
  @Test
  void twentyThousandEntriesScrollWithTheNodesOfOneViewport() {
    StringBuilder text = new StringBuilder("#+STARTUP: showall\n");
    for (int i = 0; i < 20_000; i++) {
      int level = i % 20 == 0 ? 1 : i % 5 == 0 ? 2 : 3;
      text.append("*".repeat(level)).append(level == 3 ? " TODO " : " ").append("Entry ").append(i);
      text.append(level == 3 ? " with *bold*\nDEADLINE: <2026-12-04 Fri>\n" : "\n");
    }
    files.withDemo();
    files.write(files.demo(), text.toString().getBytes(StandardCharsets.UTF_8));
    long started = System.nanoTime();
    open(files.demo());
    long opened = System.nanoTime();
    assertEquals(20_000, rows().size());

    EntryRowNode top = node("Entry 0");
    int limit = (int) Math.ceil(HEIGHT / HeadlessFx.call(top::getHeight)) + 1;
    ScrollBar bar = HeadlessFx.call(() -> (ScrollBar) view.lookup(".scroll-bar"));
    int[] most = {0};
    Runnable bound =
        () -> {
          most[0] = Math.max(most[0], view.lookupAll(".entry-row").size());
          assertTrue(most[0] <= limit, most[0] + " rows, not more than " + limit + " fit");
        };
    PulseRecorder.Work wheel =
        PulseRecorder.record(
            scene,
            60,
            300,
            _ -> {
              bar.setValue(bar.getValue() + 47);
              bound.run();
            });
    PulseRecorder.Work jumps =
        PulseRecorder.record(
            scene,
            30,
            300,
            pulse -> {
              bar.setValue(bar.getMax() * ((pulse * 37) % 331) / 331);
              bound.run();
            });
    HeadlessFx.run(() -> bar.setValue(0));
    HeadlessFx.awaitLayout(scene);
    long[] folds = new long[20];
    EntryRow root = rows().getFirst();
    for (int i = 0; i < folds.length; i++) {
      boolean open = i % 2 == 1;
      folds[i] =
          HeadlessFx.call(() -> {
            long start = System.nanoTime();
            view.branches().orElseThrow().unfold(root, open, false);
            page.node().getScene().getRoot().layout();
            return System.nanoTime() - start;
          });
    }
    Arrays.sort(folds);
    System.out.printf(
        "OutlineView: 20,000 entries read and shown in %d ms%n", (opened - started) / 1_000_000);
    System.out.println("OutlineView: 20,000 entries, 47 px per pulse: " + wheel);
    System.out.println("OutlineView: 20,000 entries, whole viewport per pulse: " + jumps);
    System.out.printf(
        "OutlineView: one fold among 20,000: median %.1f ms, worst %.1f ms; %d row nodes, limit %d%n",
        folds[10] / 1e6, folds[19] / 1e6, most[0], limit);
  }
}
