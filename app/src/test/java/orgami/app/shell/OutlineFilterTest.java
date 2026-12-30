package orgami.app.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.SidebarModel.Row;
import orgami.app.platform.OperatingSystem;
import orgami.app.session.Session;
import orgami.app.session.SessionState.Ready;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.InterfacePreferences;

/** The filter of the outline of a file: the sparse tree of Org (plan/M10.md, M10-T21). */
@ExtendWith(HeadlessFx.class)
class OutlineFilterTest {
  private static final PseudoClass STALE = PseudoClass.getPseudoClass("stale");

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private MainWindow window;
  private Workbench workbench;
  private Scene scene;
  private Path garden;

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    garden =
        files.write(
            "garden.org",
            """
            #+STARTUP: show2levels
            * Spring
            ** Seeds
            *** TODO Order the seeds :shop:
            *** DONE Read the catalogue
            ** Tools
            *** TODO Repair the spade
            * Summer
            ** Watering
            *** TODO Buy a hose :shop:
            """);
    files.write("house.org", "* TODO Paint the door\n** The colour\n");
    files.preferences(
        "# mine\n[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n");
  }

  @AfterEach
  void close() {
    files.close();
  }

  private void show(Language language) {
    Messages messages = Messages.load(language);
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
    HeadlessFx.show(window.stage(), 1000, 640);
    scene = HeadlessFx.call(() -> window.stage().getScene());
    session.start();
    TestWorkspace.await(session, state -> state.phase() instanceof Ready);
    HeadlessFx.waitUntil("sidebar", () -> !workbench.sidebar().rows().isEmpty());
    HeadlessFx.awaitLayout(scene);
    open("garden.org", "Spring");
  }

  private void open(String file, String entry) {
    HeadlessFx.run(() -> {
      List<Row> lines = workbench.sidebar().rows();
      for (int i = 0; i < lines.size(); i++) {
        if (lines.get(i).label().equals(file)) {
          ((ListView<?>) scene.lookup(".sidebar-list")).scrollTo(i);
        }
      }
    });
    HeadlessFx.awaitLayout(scene);
    HeadlessFx.click(
        HeadlessFx.call(() ->
            scene.getRoot().lookupAll(".sidebar-row").stream()
                .filter(node ->
                    node instanceof ListCell<?> cell
                        && cell.getItem() instanceof Row row
                        && row.label().equals(file))
                .findFirst()
                .orElseThrow()));
    awaitRow(entry);
  }

  private void awaitRow(String entry) {
    HeadlessFx.waitUntil(entry, () -> isReady() && titles().contains(entry));
    HeadlessFx.awaitLayout(scene);
  }

  private boolean isReady() {
    return outline().statusProperty().get() == AgendaListView.Status.READY;
  }

  private AgendaListView outline() {
    return workbench.outline().outline().list();
  }

  private TextField field() {
    return (TextField) scene.lookup(".outline-filter").lookup(".text-field");
  }

  private void run(CommandId command) {
    HeadlessFx.run(window.commands().get(command)::run);
    HeadlessFx.awaitLayout(scene);
  }

  private void write(String text) {
    HeadlessFx.run(() -> {
      window.commands().get(CommandId.FILTER_OUTLINE).run();
      field().setText(text);
      field().end();
    });
  }

  private List<EntryRow> rows() {
    return outline().listProperty().get().items().stream()
        .filter(EntryRow.class::isInstance)
        .map(EntryRow.class::cast)
        .toList();
  }

  private List<String> titles() {
    return rows().stream().map(EntryRow::plainTitle).toList();
  }

  /** What is around an entry found is in parentheses. */
  private void awaitRows(String... titles) {
    HeadlessFx.waitUntil(
        String.join(", ", titles),
        () ->
            isReady()
                && rows().stream()
                    .map(row ->
                        row.branch().orElseThrow().context()
                            ? "(" + row.plainTitle() + ")"
                            : row.plainTitle())
                    .toList()
                    .equals(List.of(titles)));
    HeadlessFx.awaitLayout(scene);
  }

  private List<String> selected() {
    return workbench.selectedEntriesProperty().get().stream().map(EntryInfo::title).toList();
  }

  private String count() {
    return HeadlessFx.call(() -> ((Labeled) scene.lookup(".filter-count")).getText());
  }

  private Labeled problem() {
    return (Labeled) workbench.outline().node().lookup(".query-problem");
  }

  private boolean isStale() {
    return HeadlessFx.call(
        () -> workbench.outline().outline().getPseudoClassStates().contains(STALE));
  }

  private static final String[] WHOLE = {"Spring", "Seeds", "Tools", "Summer", "Watering"};

  @Test
  void aFilterLeavesWhatIsFoundAndEscapeBringsTheOutlineBackAsItWasFolded() {
    show(Language.ENGLISH);
    awaitRows(WHOLE);
    assertFalse(HeadlessFx.call(() -> scene.lookup(".outline-filter").isVisible()));

    HeadlessFx.run(() -> outline().requestFocus());
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      KeyCode shortcut =
          OperatingSystem.current().hasCommandKey() ? KeyCode.COMMAND : KeyCode.CONTROL;
      robot.keyPress(shortcut);
      robot.keyPress(KeyCode.SHIFT);
      robot.keyType(KeyCode.L);
      robot.keyRelease(KeyCode.SHIFT);
      robot.keyRelease(shortcut);
    });
    assertTrue(HeadlessFx.call(() -> field().isFocused()));
    HeadlessFx.type(KeyCode.S, KeyCode.P, KeyCode.A, KeyCode.D, KeyCode.E);
    awaitRows("(Spring)", "(Tools)", "Repair the spade");
    assertEquals("1 entry", count());
    Snapshots.save("outline-filter", scene);

    HeadlessFx.type(KeyCode.ENTER);
    HeadlessFx.waitUntil("focus", () -> outline().isFocused());
    assertEquals(List.of("Repair the spade"), HeadlessFx.call(this::selected));
    // Something is folded under the filter: that is forgotten with it.
    run(CommandId.FOLD_ALL);
    awaitRows("(Spring)");
    HeadlessFx.type(KeyCode.ESCAPE);
    awaitRows(WHOLE);
    assertFalse(HeadlessFx.call(() -> scene.lookup(".outline-filter").isVisible()));
    assertTrue(HeadlessFx.call(() -> outline().isFocused()));
  }

  @Test
  void theThreeCommandsStartTheQuery() {
    show(Language.ENGLISH);
    run(CommandId.FILTER_BY_KEYWORD);
    assertEquals("todo:", HeadlessFx.call(() -> field().getText()));
    // Nothing is wrong with what the user has not typed.
    assertFalse(HeadlessFx.call(() -> problem().isVisible()));
    awaitRows(WHOLE);
    HeadlessFx.run(() -> field().appendText("DONE"));
    awaitRows("(Spring)", "(Seeds)", "Read the catalogue");

    run(CommandId.FILTER_BY_TAG);
    assertEquals("tag:", HeadlessFx.call(() -> field().getText()));
    awaitRows(WHOLE);
    HeadlessFx.run(() -> field().appendText("shop"));
    awaitRows("(Spring)", "(Seeds)", "Order the seeds", "(Summer)", "(Watering)", "Buy a hose");
    assertEquals("2 entries", count());

    run(CommandId.FILTER_OUTLINE);
    assertEquals("tag:shop", HeadlessFx.call(() -> field().getSelectedText()));
    run(CommandId.FILTER_BY_TEXT);
    assertEquals("", HeadlessFx.call(() -> field().getText()));
    awaitRows(WHOLE);

    write("nothing");
    HeadlessFx.waitUntil("none", () -> isReady() && rows().isEmpty());
    assertEquals("0 entries", count());
    HeadlessFx.run(() -> field().clear());
    awaitRows(WHOLE);
    assertEquals("", count());
    assertTrue(HeadlessFx.call(() -> field().isFocused()));
  }

  @Test
  void aQueryThatIsNotValidIsToldAndTheLastResultStays() {
    show(Language.ENGLISH);
    write("nope:x");
    HeadlessFx.waitUntil("problem", () -> problem().isVisible());
    assertEquals("unknown filter (character 1)", problem().getText());
    assertTrue(isStale());
    awaitRows(WHOLE);

    write("tag:shop");
    awaitRows("(Spring)", "(Seeds)", "Order the seeds", "(Summer)", "(Watering)", "Buy a hose");
    assertFalse(isStale());
    assertFalse(HeadlessFx.call(() -> problem().isVisible()));

    write("tag:shop and");
    HeadlessFx.waitUntil("problem", () -> problem().isVisible());
    assertEquals("a condition is missing (character 13)", problem().getText());
    assertTrue(isStale());
    assertEquals("Filtered by the last valid query", count());
    assertEquals(6, HeadlessFx.call(this::titles).size());
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("outline-filter-error", scene);
    // The user stays in the field.
    HeadlessFx.type(KeyCode.ENTER);
    assertTrue(HeadlessFx.call(() -> field().isFocused()));

    HeadlessFx.type(KeyCode.ESCAPE);
    awaitRows(WHOLE);
    assertFalse(isStale());
    assertFalse(HeadlessFx.call(() -> problem().isVisible()));
  }

  @Test
  void aChangeOfTheFileKeepsTheFilterAndAnotherFileEndsIt() {
    show(Language.ENGLISH);
    write("todo:TODO and tag:shop");
    awaitRows("(Spring)", "(Seeds)", "Order the seeds", "(Summer)", "(Watering)", "Buy a hose");
    files.edit(garden, "TODO Repair the spade", "TODO Repair the spade :shop:");
    files.refresh(session, garden);
    awaitRows(
        "(Spring)",
        "(Seeds)",
        "Order the seeds",
        "(Tools)",
        "Repair the spade",
        "(Summer)",
        "(Watering)",
        "Buy a hose");
    assertEquals("3 entries", count());

    // An entry that is not found any more goes, and the filter stays.
    HeadlessFx.run(
        () -> workbench.outline().outline().select(row -> row.plainTitle().equals("Buy a hose")));
    run(CommandId.MARK_DONE);
    HeadlessFx.waitUntil("done", () -> files.read(garden).contains("DONE Buy a hose"));
    awaitRows("(Spring)", "(Seeds)", "Order the seeds", "(Tools)", "Repair the spade");

    open("house.org", "Paint the door");
    assertFalse(HeadlessFx.call(() -> scene.lookup(".outline-filter").isVisible()));
    open("garden.org", "Spring");
    awaitRows(WHOLE);
  }

  @Test
  void aFilterThatHidesTheEntryToGoToEnds() {
    show(Language.ENGLISH);
    write("spade");
    awaitRows("(Spring)", "(Tools)", "Repair the spade");
    EntryInfo hose =
        session.stateProperty().get().content().outline(garden).orElseThrow().entries().getLast();
    HeadlessFx.run(() -> workbench.goTo(hose));
    HeadlessFx.waitUntil("selected", () -> selected().equals(List.of("Buy a hose")));
    awaitRows("Spring", "Seeds", "Tools", "Summer", "Watering", "Buy a hose");

    write("spade");
    awaitRows("(Spring)", "(Tools)", "Repair the spade");
    EntryInfo spade = HeadlessFx.call(() -> rows().getLast().entry());
    HeadlessFx.run(() -> workbench.goTo(spade));
    HeadlessFx.waitUntil("selected", () -> selected().equals(List.of("Repair the spade")));
    awaitRows("(Spring)", "(Tools)", "Repair the spade");
  }
}
