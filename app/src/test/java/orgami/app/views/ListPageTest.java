package orgami.app.views;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.stage.StageStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.AgendaList;
import orgami.app.model.Filter;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.ListItem.GroupTitle;
import orgami.app.model.RowIntent;
import orgami.app.shell.MainWindow;
import orgami.app.shell.WindowState;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.engine.preferences.InterfacePreferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.view.AgendaSource;
import orgami.engine.view.Views;

@ExtendWith(HeadlessFx.class)
class ListPageTest {
  /** The first of the built-in views asks for the agenda. */
  private static final ViewPreferences TODAY = Views.of(SampleAgenda.preferences()).getFirst();

  private final List<RowIntent> intents = new ArrayList<>();
  private ListPage page;
  private Scene scene;

  @Test
  void aViewIsEvaluatedInTheBackground() {
    page(Language.ENGLISH);
    boolean[] onFxThread = {true};
    HeadlessFx.run(() ->
        page.show(
            request(
                TODAY,
                (_, _, _, _) -> {
                  onFxThread[0] = Platform.isFxApplicationThread();
                  return List.of();
                })));
    waitFor(AgendaListView.Status.READY);
    assertFalse(onFxThread[0]);

    show(SampleAgenda.view("Deadlines"));
    assertEquals(4, HeadlessFx.call(() -> page.list().listProperty().get().rows()));
  }

  @Test
  void aFailureIsShown() {
    page(Language.ENGLISH);
    HeadlessFx.run(() ->
        page.show(
            request(
                TODAY,
                (_, _, _, _) -> {
                  throw new IllegalStateException("expected by the test");
                })));

    waitFor(AgendaListView.Status.FAILED);
  }

  /** A click on the name of a column sorts by it, and another one reverses the order. */
  @Test
  void anotherOrderComesFromTheEngine() {
    page(Language.ENGLISH);
    window(page.node(), "To bill", 1000, 700);
    show(SampleAgenda.view("To bill"));
    HeadlessFx.awaitLayout(scene);

    clickFirstColumn();
    List<Double> rising = firstColumnOfTheLargestGroup();
    assertTrue(rising.size() > 2 && rising.getFirst() < rising.getLast(), rising.toString());
    assertEquals(rising.stream().sorted().toList(), rising);

    clickFirstColumn();
    assertEquals(rising.reversed(), firstColumnOfTheLargestGroup());
    assertEquals(List.of(), intents);
  }

  @Test
  void snapshotOfADemoViewInTheWindow() {
    page(Language.ENGLISH);
    window(page.node(), "Deadlines", 1000, 640);
    show(SampleAgenda.view("Deadlines"));
    HeadlessFx.awaitLayout(scene);
    Bounds pane = boundsOf(scene.getRoot().lookup(".content-pane"));
    Bounds list = boundsOf(page.list());
    assertTrue(pane.contains(list), list + " in " + pane);
    Snapshots.save("window-deadlines", scene);
  }

  @Test
  void snapshotOfANarrowWindow() {
    page(Language.FRENCH);
    window(page.node(), "To bill", 700, 600);
    show(SampleAgenda.view("To bill"));
    HeadlessFx.run(() -> page.list().requestFocus());
    HeadlessFx.type(KeyCode.DOWN);
    HeadlessFx.awaitLayout(scene);
    assertEquals(2, HeadlessFx.call(() -> page.list().selectionProperty().get().lead()));
    Snapshots.save("window-narrow", scene);
  }

  private void page(Language language) {
    page =
        HeadlessFx.call(
            () -> new ListPage(TestWorkspace.background(), Messages.load(language), intents::add));
  }

  private void window(Node content, String title, double width, double height) {
    Messages messages =
        Messages.load(title.equals("To bill") && width < 900 ? Language.FRENCH : Language.ENGLISH);
    MainWindow window =
        HeadlessFx.call(() -> {
          MainWindow made =
              new MainWindow(
                  StageStyle.EXTENDED,
                  () -> false,
                  InterfacePreferences.DEFAULTS,
                  messages,
                  new Commands(messages, Map.of()),
                  WindowState.DEFAULT);
          made.showContent(title, CommandId.SHOW_LIST, content);
          return made;
        });
    HeadlessFx.show(window.stage(), width, height);
    scene = HeadlessFx.call(() -> window.stage().getScene());
  }

  private static ListPage.Request request(ViewPreferences view, AgendaSource agenda) {
    return new ListPage.Request(
        view,
        Filter.NONE,
        SampleAgenda.preferences(),
        List.of(SampleAgenda.demo()),
        agenda,
        SampleAgenda.TODAY);
  }

  private void show(ViewPreferences view) {
    HeadlessFx.run(() -> page.show(request(view, SampleAgenda.NO_AGENDA)));
    waitFor(AgendaListView.Status.READY);
  }

  private static Bounds boundsOf(Node node) {
    return HeadlessFx.call(() -> node.localToScene(node.getLayoutBounds()));
  }

  private void waitFor(AgendaListView.Status status) {
    HeadlessFx.waitUntil("" + status, () -> page.list().statusProperty().get() == status);
  }

  private void clickFirstColumn() {
    AgendaList before = HeadlessFx.call(() -> page.list().listProperty().get());
    HeadlessFx.click(
        HeadlessFx.call(() ->
            page.list().lookupAll(".column-label").stream()
                .filter(Node::isVisible)
                .min(Comparator.comparingDouble(Node::getLayoutX))
                .orElseThrow()));
    HeadlessFx.waitUntil("another list", () -> page.list().listProperty().get() != before);
    HeadlessFx.awaitLayout(scene);
  }

  private List<Double> firstColumnOfTheLargestGroup() {
    return HeadlessFx.call(() -> {
      List<List<Double>> groups = new ArrayList<>();
      for (var item : page.list().listProperty().get().items()) {
        if (item instanceof GroupTitle) {
          groups.add(new ArrayList<>());
        } else if (item instanceof EntryRow row && !row.cells().isEmpty()) {
          groups.getLast().add(Double.valueOf(row.cells().getFirst().text()));
        }
      }
      return groups.stream().max(Comparator.comparingInt(List::size)).orElseThrow();
    });
  }
}
