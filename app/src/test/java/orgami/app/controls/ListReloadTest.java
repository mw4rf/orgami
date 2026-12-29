package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import javafx.scene.Scene;
import javafx.scene.control.ScrollBar;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.AgendaList;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.views.ListPage;
import orgami.app.work.Background;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

/** What happens to a list when another program writes the file that it shows. */
@ExtendWith(HeadlessFx.class)
class ListReloadTest {
  private static final ViewPreferences EVERY_TASK = SampleAgenda.view("todo:any", NamedGroup.DAY);

  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private ListPage page;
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

  private void show(ViewPreferences wanted) {
    session = files.open();
    page =
        HeadlessFx.call(
            () -> new ListPage(Background.standard(), Messages.load(Language.ENGLISH), _ -> {}));
    view = page.list();
    scene = Snapshots.show(view, 900, 600);
    show(wanted, HeadlessFx.call(() -> session.stateProperty().get()));
  }

  private void show(ViewPreferences wanted, SessionState state) {
    AgendaList before = HeadlessFx.call(() -> view.listProperty().get());
    HeadlessFx.run(() -> page.show(ListPage.Request.of(wanted, Filter.NONE, state)));
    HeadlessFx.waitUntil(
        "list",
        () ->
            view.statusProperty().get() == AgendaListView.Status.READY
                && view.listProperty().get() != before);
    HeadlessFx.awaitLayout(scene);
  }

  /** Returns how many lines were given another text by what the edit causes. */
  private int bindings(ViewPreferences wanted, Runnable edit) {
    int before = HeadlessFx.call(() -> skin().bindings());
    edit.run();
    show(wanted, files.refresh(session, files.demo()));
    return HeadlessFx.call(() -> skin().bindings()) - before;
  }

  private AgendaListSkin skin() {
    return (AgendaListSkin) view.getSkin();
  }

  private ScrollBar bar() {
    return (ScrollBar) view.lookup(".scroll-bar");
  }

  private List<String> selected() {
    return HeadlessFx.call(() -> view.selectedRows().stream().map(EntryRow::plainTitle).toList());
  }

  private void select(Predicate<EntryRow> condition) {
    assertTrue(HeadlessFx.call(() -> view.select(condition)));
    HeadlessFx.awaitLayout(scene);
  }

  private void synthetic(int entries) {
    files.withDemo();
    files.write(
        files.demo(),
        SampleAgenda.synthetic(SampleAgenda.preferences(), entries)
            .getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void inTheDemoFileOneChangedEntryIsOneRowAndTheSelectionStays() {
    files.withDemo();
    ViewPreferences waiting = SampleAgenda.view("todo:any and not done", NamedGroup.NONE);
    show(waiting);
    List<EntryRow> rows =
        HeadlessFx.call(
            () -> view.listProperty().get().items().stream().map(EntryRow.class::cast).toList());
    assertTrue(rows.size() > 5);
    EntryRow chosen = rows.get(1);
    EntryRow edited = rows.get(3);
    select(row -> row == chosen);
    String title = files.read(files.demo());
    String headline =
        edited
            .entry()
            .file()
            .document()
            .source()
            .text(edited.entry().entry().headline().span())
            .stripTrailing();
    assertTrue(title.contains(headline));

    int bindings =
        bindings(
            waiting,
            () ->
                files.write(
                    files.demo(),
                    title
                        .replace(
                            headline + "\n", headline.replace(edited.plainTitle(), "Edited") + "\n")
                        .getBytes(StandardCharsets.UTF_8)));

    assertEquals(1, bindings);
    assertEquals(List.of(chosen.plainTitle()), selected());
    assertNotSame(chosen.entry(), HeadlessFx.call(() -> view.selectedRows().getFirst().entry()));
    assertEquals(
        "Edited",
        HeadlessFx.call(() -> ((EntryRow) view.listProperty().get().items().get(3)).plainTitle()));
  }

  @Test
  void theSelectedEntryStaysSelectedWhenItIsItselfChanged() {
    synthetic(200);
    show(EVERY_TASK);
    select(row -> row.plainTitle().startsWith("Entry 5 "));

    int bindings =
        bindings(
            EVERY_TASK, () -> files.edit(files.demo(), "Entry 5 with", "Entry 5 renamed with"));

    assertEquals(1, bindings);
    assertTrue(selected().getFirst().startsWith("Entry 5 renamed"), "" + selected());

    bindings(
        EVERY_TASK,
        () ->
            files.write(
                files.demo(),
                files
                    .read(files.demo())
                    .replaceFirst("(?s)\\* [A-Z]+ (\\[#.\\] )?Entry 5 renamed.*?\n\\* ", "* ")
                    .getBytes(StandardCharsets.UTF_8)));
    assertEquals(List.of(), selected());
  }

  /** An entry added above what is in sight moves nothing on the screen, and draws nothing. */
  @Test
  void theLinesInSightStayWhereTheyAre() {
    synthetic(2_000);
    show(EVERY_TASK);
    HeadlessFx.run(() -> bar().setValue(20_007));
    HeadlessFx.awaitLayout(scene);
    List<String> before = inSight();
    double top = HeadlessFx.call(() -> bar().getValue());

    int bindings =
        bindings(
            EVERY_TASK,
            () ->
                files.write(
                    files.demo(),
                    files
                        .read(files.demo())
                        .replaceFirst("\n\\* ", "\n* TODO New\nDEADLINE: <2026-11-12 Thu>\n* ")
                        .getBytes(StandardCharsets.UTF_8)));

    assertEquals(before, inSight());
    assertEquals(0, bindings);
    double row = HeadlessFx.call(() -> view.heights().row());
    assertEquals(top + row, HeadlessFx.call(() -> bar().getValue()), 0.01);
  }

  /** A selection far from what is in sight does not make the list jump. */
  @Test
  void aSelectionOutOfSightDoesNotScroll() {
    synthetic(2_000);
    show(EVERY_TASK);
    select(row -> row.plainTitle().startsWith("Entry 3 "));
    HeadlessFx.run(() -> bar().setValue(20_007));
    HeadlessFx.awaitLayout(scene);
    List<String> before = inSight();

    assertEquals(
        0, bindings(EVERY_TASK, () -> files.edit(files.demo(), "Entry 9 with", "Entry 9 is with")));

    assertEquals(before, inSight());
    assertTrue(selected().getFirst().startsWith("Entry 3 "));
  }

  /** The places and the titles of the rows in sight. */
  private List<String> inSight() {
    return HeadlessFx.call(() ->
        view.lookupAll(".entry-row").stream()
            .filter(javafx.scene.Node::isVisible)
            .map(EntryRowNode.class::cast)
            .sorted(java.util.Comparator.comparingDouble(EntryRowNode::getLayoutY))
            .map(node -> node.getLayoutY() + " " + node.row().plainTitle())
            .toList());
  }
}
