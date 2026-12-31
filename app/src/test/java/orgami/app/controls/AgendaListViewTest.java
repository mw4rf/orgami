package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BackgroundFill;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Paint;
import javafx.scene.robot.Robot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.AgendaList;
import orgami.app.model.DateMark;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.model.RowIntent;
import orgami.app.model.ViewRows;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.PulseRecorder;
import orgami.app.testing.SampleAgenda;
import orgami.app.testing.Snapshots;
import orgami.app.testing.TestWorkspace;
import orgami.app.theme.Theme;
import orgami.app.theme.Tint;
import orgami.engine.preferences.ListPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;
import orgami.engine.view.ViewEvaluator;

@ExtendWith(HeadlessFx.class)
class AgendaListViewTest {
  private static final double WIDTH = 900;
  private static final double HEIGHT = 600;

  private final Preferences preferences = SampleAgenda.preferences();
  private Messages messages = Messages.load(Language.ENGLISH);
  private final List<RowIntent> intents = new ArrayList<>();
  private AgendaListView view;
  private Scene scene;

  // --- Virtualisation --------------------------------------------------------

  /**
   * The number of nodes depends on the height of the viewport and not on the length of the list.
   * The durations are printed for the report; a busy machine must not fail the test.
   */
  @Test
  void fiftyThousandRowsScrollWithTheNodesOfOneViewport() {
    AgendaList list = synthetic(50_000, NamedGroup.DAY);
    assertEquals(50_000, list.rows());
    show(list);
    // One more than fit, as the first and the last one are cut. A day is higher than the viewport,
    // so there is one title at most.
    int limit = (int) Math.ceil(HEIGHT / rowHeight()) + 1;
    ScrollBar bar = bar();
    int[] most = {0};
    // At every pulse: a list that keeps its lines would exhaust the memory before the end.
    Runnable bound =
        () -> {
          most[0] = Math.max(most[0], nodes(EntryRowNode.class));
          assertTrue(most[0] <= limit, most[0] + " rows, not more than " + limit + " fit");
        };

    PulseRecorder.Work wheel =
        PulseRecorder.record(
            scene,
            60,
            300,
            pulse -> {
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
    HeadlessFx.run(bound);
    // The title that stays is always there.
    int titles = HeadlessFx.call(() -> nodes(TitleLine.class)) - 1;

    System.out.println("AgendaListView: 50,000 rows, 47 px per pulse: " + wheel);
    System.out.println("AgendaListView: 50,000 rows, whole viewport per pulse: " + jumps);
    System.out.println("AgendaListView: " + most[0] + " row nodes at most, limit " + limit);
    assertTrue(titles <= 1, titles + " titles");
  }

  /** Taking a node out of the scene and putting it back makes JavaFX style it again. */
  @Test
  void linesAreRecycledInPlace() {
    show(synthetic(2_000, NamedGroup.NONE));
    // Between two rows, so that as many are in sight as there can be.
    scrollTo(1_013);
    Set<Node> before = HeadlessFx.call(() -> new HashSet<>(viewport().getChildren()));

    for (double top : new double[] {1_020, 9_000, 40_000, 0}) {
      scrollTo(top);
    }

    assertEquals(before, HeadlessFx.call(() -> new HashSet<>(viewport().getChildren())));
  }

  @Test
  void eachPositionShowsTheRowsThatBelongThere() {
    AgendaList list = synthetic(2_000, NamedGroup.DAY);
    show(list);
    ListGeometry geometry = HeadlessFx.call(() -> new ListGeometry(list, view.heights()));

    for (double top : new double[] {0, 333, 20_001, 1e9}) {
      scrollTo(top);
      double at = HeadlessFx.call(() -> bar().getValue());
      List<EntryRow> expected = new ArrayList<>();
      for (int i = geometry.at(at); i <= geometry.at(at + HEIGHT - 1); i++) {
        if (list.items().get(i) instanceof EntryRow row) {
          expected.add(row);
        }
      }
      assertEquals(
          expected, HeadlessFx.call(() -> rows().stream().map(EntryRowNode::row).toList()));
    }
  }

  /** A trackpad moved slowly sends less than a pixel at a time. */
  @Test
  void theWheelScrollsByFractionsOfAPixel() {
    show(synthetic(200, NamedGroup.NONE));

    for (int i = 0; i < 10; i++) {
      HeadlessFx.run(() -> wheel(-0.4));
    }
    assertEquals(4, HeadlessFx.call(() -> bar().getValue()), 1e-6);
    HeadlessFx.awaitLayout(scene);
    // The rows stay on whole pixels.
    assertEquals(-4, HeadlessFx.call(() -> rows().getFirst().getLayoutY()));

    HeadlessFx.run(() -> wheel(1e6));
    assertEquals(0, HeadlessFx.call(() -> bar().getValue()));
    HeadlessFx.run(() -> wheel(-1e6));
    assertTrue(HeadlessFx.call(() -> bar().getValue() == bar().getMax()));
  }

  @Test
  void theCompactDensityLowersTheLines() {
    show(synthetic(20, NamedGroup.DAY));
    double comfortable = rowHeight();

    HeadlessFx.run(() -> {
      // As in the window, the density is a class of the root above the list.
      scene.setRoot(new StackPane(view));
      Theme.apply(scene, TestWorkspace.PANES);
    });
    HeadlessFx.awaitLayout(scene);
    assertEquals(comfortable, rowHeight());
    HeadlessFx.run(() -> scene.getRoot().getStyleClass().add("compact"));
    HeadlessFx.awaitLayout(scene);

    assertTrue(rowHeight() < comfortable, rowHeight() + " < " + comfortable);
    assertEquals(rowHeight(), HeadlessFx.call(() -> rows().getFirst().getHeight()));
  }

  @Test
  void theSortMenuOffersTheOrdersOfItsBlock() {
    AgendaList list = list(SampleAgenda.view("To bill"));
    int second = list.size() - 1;

    HeadlessFx.run(() -> {
      List<MenuItem> first = SortMenu.items(messages, list, 0, intents::add);
      first.getLast().fire();
      SortMenu.items(messages, list, second, intents::add).get(1).fire();
      assertEquals("Label", first.getLast().getText());
    });

    assertEquals(
        List.of(new RowIntent.Sort(0, "PELIKAN_BILLING_LABEL"), new RowIntent.Sort(1, "")),
        intents);
  }

  @Test
  void theTitleOfTheGroupStaysUntilTheNextOnePushesItOut() {
    show(synthetic(200, NamedGroup.DAY));
    double group = HeadlessFx.call(() -> view.heights().group());
    // 25 rows for each day.
    double next = group + 25 * rowHeight();
    assertFalse(HeadlessFx.call(() -> sticky() != null));

    scrollTo(100);
    String title = HeadlessFx.call(() -> name(sticky()));
    assertEquals(0, HeadlessFx.call(() -> sticky().getLayoutY()));
    assertEquals("Thursday 12 November 2026", title);

    scrollTo(next - 10);
    assertEquals(title, HeadlessFx.call(() -> name(sticky())));
    assertEquals(10 - group, HeadlessFx.call(() -> sticky().getLayoutY()));

    scrollTo(next + 1);
    assertEquals("Friday 13 November 2026", HeadlessFx.call(() -> name(sticky())));
    assertEquals(0, HeadlessFx.call(() -> sticky().getLayoutY()));
  }

  /** JavaFX draws a small round corner about ten times slower (plan/ARCHITECTURE.md §8). */
  @Test
  void rowsAvoidTheSlowBackgroundOfJavafx() {
    show(synthetic(100, NamedGroup.DAY));
    HeadlessFx.type(KeyCode.DOWN);
    HeadlessFx.awaitLayout(scene);

    List<Double> radii =
        HeadlessFx.call(() ->
            view.lookupAll("*").stream()
                .filter(node -> node instanceof Region region && region.getBackground() != null)
                .filter(node -> shown(node) && !(node instanceof ScrollBar) && !inBar(node))
                .map(Region.class::cast)
                .flatMap(region ->
                    region.getBackground().getFills().stream()
                        .map(fill -> effectiveRadius(region, fill)))
                .toList());

    assertTrue(radii.size() > 40, "" + radii.size());
    assertEquals(List.of(), radii.stream().filter(radius -> radius > 0 && radius <= 4).toList());
  }

  // --- Selection -------------------------------------------------------------

  @Test
  void theKeyboardMovesAndExtendsTheSelection() {
    AgendaList list = synthetic(300, NamedGroup.DAY);
    show(list);

    HeadlessFx.type(KeyCode.DOWN);
    assertEquals(List.of(1), selected());
    HeadlessFx.type(KeyCode.DOWN, KeyCode.DOWN, KeyCode.UP);
    assertEquals(List.of(2), selected());
    HeadlessFx.type(KeyCode.END);
    assertEquals(List.of(list.size() - 1), selected());
    assertTrue(HeadlessFx.call(() -> bar().getValue() == bar().getMax()));
    HeadlessFx.type(KeyCode.HOME);
    assertEquals(List.of(1), selected());
    HeadlessFx.awaitLayout(scene);
    // Its title comes into view with it.
    assertEquals(0, HeadlessFx.call(() -> bar().getValue()));

    HeadlessFx.type(KeyCode.PAGE_DOWN);
    int page = selected().getFirst();
    assertTrue(page > 10 && page < 25, "" + page);
    HeadlessFx.type(KeyCode.PAGE_UP);
    assertEquals(List.of(1), selected());

    shiftType(KeyCode.DOWN, KeyCode.DOWN);
    assertEquals(List.of(1, 2, 3), selected());
    shiftType(KeyCode.UP);
    assertEquals(List.of(1, 2), selected());

    HeadlessFx.typeShortcut(KeyCode.A);
    assertEquals(300, selected().size());
  }

  /** The title of a group is not selected with the rows around it. */
  @Test
  void aRangeSkipsTheTitles() {
    show(synthetic(60, NamedGroup.DAY));
    HeadlessFx.run(() -> view.select(row -> row.plainTitle().startsWith("Entry 25 ")));

    shiftType(KeyCode.DOWN);

    assertEquals(List.of(25, 27), selected());
    assertEquals(2, HeadlessFx.call(() -> view.selectedRows().size()));
  }

  @Test
  void lettersGoToTheNextTitle() {
    show(
        rows(
            SampleAgenda.view("todo:any", NamedGroup.NONE),
            "* TODO Écrire\n* TODO beta\n* TODO *beat* it\n* TODO été indien\n* TODO bz\n"));

    letters("b");
    assertEquals(List.of(1), selected());
    letters("e");
    assertEquals(List.of(1), selected());
    letters("a");
    assertEquals(List.of(2), selected());
    HeadlessFx.run(() -> view.show(view.listProperty().get()));
    HeadlessFx.type(KeyCode.ESCAPE);
    letters("ete");
    assertEquals(List.of(3), selected());
    HeadlessFx.type(KeyCode.ESCAPE);
    letters("e");
    assertEquals(List.of(0), selected());
  }

  @Test
  void clicksSelectOneSeveralOrARange() {
    show(synthetic(20, NamedGroup.NONE));

    HeadlessFx.click(title(2));
    assertEquals(List.of(2), selected());
    clickWith(true, title(5));
    assertEquals(List.of(2, 3, 4, 5), selected());
    clickWith(false, title(3));
    assertEquals(List.of(2, 4, 5), selected());
    clickWith(false, title(8));
    assertEquals(List.of(2, 4, 5, 8), selected());
    assertTrue(HeadlessFx.call(view::isFocused));
    HeadlessFx.awaitLayout(scene);
    assertEquals(
        List.of(2, 4, 5, 8),
        HeadlessFx.call(() ->
            rows().stream()
                .filter(
                    node -> (boolean) node.queryAccessibleAttribute(AccessibleAttribute.SELECTED))
                .map(node -> (int) node.queryAccessibleAttribute(AccessibleAttribute.INDEX))
                .toList()));
  }

  @Test
  void theSelectionFollowsItsEntriesIntoAnotherOrder() {
    AgendaList list = synthetic(10, NamedGroup.NONE);
    show(list);
    HeadlessFx.click(title(2));
    EntryRow row = HeadlessFx.call(() -> view.selectedRows().getFirst());

    HeadlessFx.run(() -> view.show(new AgendaList(list.items().reversed())));
    assertEquals(List.of(7), selected());
    assertEquals(List.of(row), HeadlessFx.call(view::selectedRows));

    // Read again, the file gives other entries.
    AgendaList again = synthetic(10, NamedGroup.NONE);
    HeadlessFx.run(() -> view.show(again));
    assertEquals(List.of(), selected());
  }

  // --- Intents ---------------------------------------------------------------

  @Test
  void thePartsOfARowAskForWhatTheyShow() {
    show(synthetic(20, NamedGroup.NONE));
    EntryRowNode node = HeadlessFx.call(() -> rows().get(3));
    EntryRow row = HeadlessFx.call(node::row);

    HeadlessFx.click(part(node, ".state-mark"));
    HeadlessFx.click(part(node, ".keyword-badge"));
    HeadlessFx.click(
        HeadlessFx.call(() ->
            node.lookupAll(".date-label").stream()
                .filter(Node::isVisible)
                .findFirst()
                .orElseThrow()));
    HeadlessFx.type(KeyCode.ENTER);

    assertEquals(
        List.of(
            new RowIntent.ToggleDone(List.of(row)),
            new RowIntent.ChooseState(row),
            new RowIntent.ChangeDate(row, DateMark.Kind.DEADLINE),
            new RowIntent.Open(row)),
        intents);
  }

  @Test
  void aDoubleClickOpens() {
    show(synthetic(20, NamedGroup.NONE));
    EntryRow row = HeadlessFx.call(() -> rows().get(4).row());

    HeadlessFx.click(title(4));
    HeadlessFx.click(title(4));

    assertEquals(List.of(new RowIntent.Open(row)), intents);
  }

  @Test
  void theNameOfAColumnSortsByIt() {
    show(list(SampleAgenda.view("To bill")));

    HeadlessFx.click(
        HeadlessFx.call(() ->
            view.lookupAll(".column-label").stream()
                .filter(Node::isVisible)
                .min(Comparator.comparingDouble(Node::getLayoutX))
                .orElseThrow()));

    assertEquals(List.of(new RowIntent.Sort(0, "BILL_TIME")), intents);
  }

  // --- What is shown ---------------------------------------------------------

  /** The keyword of the preferences, through the stylesheet, down to the colour of the text. */
  @Test
  void badgesArePaintedInTheColourOfTheirKeyword() {
    show(synthetic(40, NamedGroup.NONE));

    HeadlessFx.run(() -> {
      Set<Object> colours = new HashSet<>();
      for (EntryRowNode node : rows()) {
        String word = node.row().keyword().orElseThrow().word();
        KeywordBadge badge = (KeywordBadge) node.lookup(".keyword-badge");
        Tint expected = Tint.of(preferences.todo().keywords().get(word).color(), Tint.NEUTRAL);
        assertTrue(badge.getStyleClass().contains(expected.styleClass()), word);
        colours.add(((Label) badge.lookup(".pill-text")).getTextFill());
      }
      assertTrue(colours.size() >= 5, "" + colours.size());
    });
  }

  @Test
  void anEmptyOrAnUnfinishedListSaysSo() {
    show(AgendaList.EMPTY);
    assertEquals(List.of("Nothing here"), messagesShown());

    HeadlessFx.run(() -> view.statusProperty().set(AgendaListView.Status.LOADING));
    assertEquals(List.of("Loading…"), messagesShown());

    AgendaList list = synthetic(10, NamedGroup.NONE);
    HeadlessFx.run(() -> view.show(list));
    assertEquals(List.of(), messagesShown());

    // The rows stay while other ones are on their way.
    HeadlessFx.run(() -> view.statusProperty().set(AgendaListView.Status.LOADING));
    HeadlessFx.awaitLayout(scene);
    assertEquals(List.of(), messagesShown());
    assertEquals(10, HeadlessFx.call(() -> rows().size()));

    HeadlessFx.run(() -> view.statusProperty().set(AgendaListView.Status.FAILED));
    assertEquals(List.of("This view cannot be shown"), messagesShown());
  }

  @Test
  void snapshotOfAGroupedListWithATotal() {
    // The second block of the view, which adds up, fits in one image with its total.
    ViewPreferences bills = SampleAgenda.view("To bill");
    show(
        list(new ViewPreferences(bills.name(), bills.key(), List.of(bills.blocks().get(1)))),
        WIDTH,
        990);
    Snapshots.save("list-total", scene);
  }

  @Test
  void snapshotOfALongListInItsMiddle() {
    show(synthetic(50_000, NamedGroup.DAY));
    HeadlessFx.run(() -> bar().setValue(Math.floor(bar().getMax() / 2)));
    HeadlessFx.awaitLayout(scene);
    Snapshots.save("list-middle", scene);
  }

  /** As pale as one that is done, whose keyword and mark are others. */
  @Test
  void aTaskThatHasToWaitIsPale() {
    Preferences waiting =
        new PreferencesReader().read("todo.enforce_dependencies = true").preferences();
    String text = "* TODO Paint the fence\n** TODO Buy the paint\n** DONE Choose the colour\n";
    show(
        new ViewRows(waiting, messages, SampleAgenda.TODAY)
            .of(
                new ViewEvaluator(waiting, (files, first, last, today) -> List.of())
                    .evaluate(
                        SampleAgenda.view("todo:any", NamedGroup.NONE),
                        List.of(SampleAgenda.outline(waiting, text)),
                        SampleAgenda.TODAY)),
        WIDTH,
        300);
    Map<String, Paint> colours = new HashMap<>();
    HeadlessFx.run(() ->
        view.lookupAll(".entry-row").stream()
            .map(EntryRowNode.class::cast)
            .filter(Node::isVisible)
            .forEach(row -> {
              boolean waits = row.getAccessibleText().contains(messages.text("row.blocked"));
              Label title = (Label) row.lookup(".inline-title > .label");
              colours.put(waits + " " + title.getText(), title.getTextFill());
            }));
    assertEquals(
        Set.of("true Paint the fence", "false Buy the paint", "false Choose the colour"),
        colours.keySet());
    assertEquals(colours.get("false Choose the colour"), colours.get("true Paint the fence"));
    assertNotEquals(colours.get("true Paint the fence"), colours.get("false Buy the paint"));
    Snapshots.save("list-blocked", scene);
  }

  @Test
  void snapshotOfTheSelection() {
    // The keywords and the tags are those of the preferences, whatever they are.
    List<String> open =
        preferences.todo().sequences().getFirst().active().stream().map(Object::toString).toList();
    List<String> done =
        preferences.todo().sequences().getFirst().done().stream().map(Object::toString).toList();
    List<String> coloured = preferences.tags().colors().keySet().stream().sorted().toList();
    String manyTags = String.join(":", preferences.tags().persistent().subList(0, 7));
    show(
        rows(
            SampleAgenda.view("todo:any", NamedGroup.NONE),
            """
            #+CATEGORY: Sample
            * %s [#A] Prepare the *meeting* and its /exhibits/ :%s:%s:
            SCHEDULED: <2026-12-01 Tue 9:30> DEADLINE: <2026-11-30 Mon>
            * %s [#B] Read [[https://example.org][the decision]] again, then file =annex-3.pdf= :%s:
            DEADLINE: <2026-12-04 Fri 18:00>
            * %s Meeting with several people about a subject whose title is far too long to fit in a row :%s:
            SCHEDULED: <2026-12-02 Wed 14:00-15:30>
            * %s Answer of the expert [1/3]
            DEADLINE: <2027-01-15 Fri>
            * %s Letter to the registry
            CLOSED: [2026-12-01 Tue 11:02] DEADLINE: <2026-12-01 Tue>
            """
                .formatted(
                    open.get(1),
                    coloured.get(0),
                    coloured.get(1),
                    open.get(0),
                    coloured.get(2),
                    open.get(2),
                    manyTags,
                    open.get(4),
                    done.getFirst())));
    // The ring is for who comes with the keyboard: here from a field above the list.
    HeadlessFx.run(() -> {
      TextField field = new TextField();
      scene.setRoot(new VBox(field, view));
      VBox.setVgrow(view, Priority.ALWAYS);
      Theme.apply(scene, TestWorkspace.PANES);
      field.requestFocus();
    });
    HeadlessFx.type(KeyCode.TAB, KeyCode.DOWN, KeyCode.DOWN);
    HeadlessFx.awaitLayout(scene);
    assertTrue(HeadlessFx.call(view::isFocusVisible));
    Snapshots.save("list-selected", view);
  }

  /**
   * The French words for dates are the longest ones; none may be cut, however wide the letters of
   * the system are. The second font has wider ones than those of any system, and every host has it.
   */
  @ParameterizedTest
  @ValueSource(strings = {"System", "Monospaced"})
  void frenchDatesFitInTheirColumn(String font) {
    ViewPreferences bills = SampleAgenda.view("To bill");
    messages = Messages.load(Language.FRENCH);
    show(
        list(new ViewPreferences(bills.name(), bills.key(), List.of(bills.blocks().get(1)))),
        WIDTH,
        990);
    if (font.equals("System")) {
      Snapshots.save("list-french", scene);
    } else {
      HeadlessFx.run(() -> {
        Parent root = scene.getRoot();
        root.setStyle(root.getStyle() + "; -fx-font-family: \"" + font + "\"");
        view.applyCss();
        view.requestLayout();
      });
      HeadlessFx.awaitLayout(scene);
    }

    HeadlessFx.run(() -> {
      int dates = 0;
      for (Node node : view.lookupAll(".date-label > .label")) {
        if (shown(node)) {
          Label label = (Label) node;
          dates++;
          assertTrue(label.getWidth() >= label.prefWidth(-1), label.getText());
        }
      }
      assertTrue(dates > 10, "" + dates);
    });
  }

  // --- Helpers ---------------------------------------------------------------

  private void show(AgendaList list) {
    show(list, WIDTH, HEIGHT);
  }

  private void show(AgendaList list, double width, double height) {
    view =
        HeadlessFx.call(() -> {
          AgendaListView made = new AgendaListView(messages);
          made.setHandler(intents::add);
          made.show(list);
          return made;
        });
    scene = Snapshots.show(view, width, height);
    HeadlessFx.run(view::requestFocus);
    HeadlessFx.awaitLayout(scene);
  }

  private AgendaList list(ViewPreferences viewPreferences) {
    return adapter().of(SampleAgenda.evaluate(viewPreferences, SampleAgenda.demo()));
  }

  private AgendaList rows(ViewPreferences viewPreferences, String text) {
    return adapter()
        .of(SampleAgenda.evaluate(viewPreferences, SampleAgenda.outline(preferences, text)));
  }

  private AgendaList synthetic(int count, NamedGroup groupBy) {
    return rows(SampleAgenda.view("todo:any", groupBy), SampleAgenda.synthetic(preferences, count));
  }

  private ViewRows adapter() {
    return new ViewRows(preferences, messages, SampleAgenda.TODAY);
  }

  private double rowHeight() {
    return HeadlessFx.call(() -> view.heights().row());
  }

  private ScrollBar bar() {
    return (ScrollBar) view.lookup(".scroll-bar");
  }

  private void scrollTo(double top) {
    HeadlessFx.run(() -> bar().setValue(Math.min(top, bar().getMax())));
    HeadlessFx.awaitLayout(scene);
  }

  private Pane viewport() {
    return (Pane) view.lookup(".list-viewport");
  }

  /** All that exist, hidden ones too. */
  private int nodes(Class<? extends ListLine> type) {
    return (int) viewport().getChildren().stream().filter(type::isInstance).count();
  }

  /** The rows in sight, from the top. */
  private List<EntryRowNode> rows() {
    return viewport().getChildren().stream()
        .filter(node -> node instanceof EntryRowNode && node.isVisible())
        .map(EntryRowNode.class::cast)
        .sorted(Comparator.comparingDouble(Node::getLayoutY))
        .toList();
  }

  private Node title(int row) {
    return HeadlessFx.call(() -> rows().get(row).lookup(".inline-title"));
  }

  private static Node part(EntryRowNode row, String selector) {
    return HeadlessFx.call(() -> row.lookup(selector));
  }

  private TitleLine sticky() {
    return viewport().getChildren().stream()
        .filter(node -> node instanceof TitleLine && node.isVisible() && node.getViewOrder() < 0)
        .map(TitleLine.class::cast)
        .findFirst()
        .orElse(null);
  }

  private static String name(TitleLine line) {
    return ((Label) line.lookup(".line-name")).getText();
  }

  private List<Integer> selected() {
    return HeadlessFx.call(() -> view.selectionProperty().get().rows().stream().boxed().toList());
  }

  private List<String> messagesShown() {
    return HeadlessFx.call(() ->
        view.lookupAll(".message-title").stream().map(node -> ((Label) node).getText()).toList());
  }

  private static void shiftType(KeyCode... keys) {
    HeadlessFx.run(() -> {
      Robot robot = new Robot();
      robot.keyPress(KeyCode.SHIFT);
      for (KeyCode key : keys) {
        robot.keyType(key);
      }
      robot.keyRelease(KeyCode.SHIFT);
    });
  }

  /** The robot of the headless platform reports no modifier with the mouse. */
  private static void clickWith(boolean shift, Node node) {
    HeadlessFx.run(() -> {
      boolean mac =
          new KeyCodeCombination(KeyCode.A, KeyCombination.SHORTCUT_DOWN)
              .match(
                  new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.A, false, false, false, true));
      for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_CLICKED)) {
        node.fireEvent(
            new MouseEvent(
                type,
                0,
                0,
                0,
                0,
                MouseButton.PRIMARY,
                1,
                shift,
                !shift && !mac,
                false,
                !shift && mac,
                true,
                false,
                false,
                true,
                false,
                true,
                null));
      }
    });
  }

  /** The robot types keys and not characters. */
  private void letters(String text) {
    HeadlessFx.run(() ->
        text.chars()
            .forEach(letter ->
                view.fireEvent(
                    new KeyEvent(
                        KeyEvent.KEY_TYPED,
                        Character.toString(letter),
                        "",
                        KeyCode.UNDEFINED,
                        false,
                        false,
                        false,
                        false))));
  }

  private void wheel(double deltaY) {
    view.fireEvent(
        new ScrollEvent(
            ScrollEvent.SCROLL,
            9,
            9,
            9,
            9,
            false,
            false,
            false,
            false,
            false,
            false,
            0,
            deltaY,
            0,
            deltaY,
            ScrollEvent.HorizontalTextScrollUnits.NONE,
            0,
            ScrollEvent.VerticalTextScrollUnits.NONE,
            0,
            0,
            null));
  }

  private static boolean shown(Node node) {
    for (Node at = node; at != null; at = at.getParent()) {
      if (!at.isVisible() || at.getOpacity() == 0) {
        return false;
      }
    }
    return true;
  }

  private static boolean inBar(Node node) {
    for (Node at = node; at != null; at = at.getParent()) {
      if (at instanceof ScrollBar) {
        return true;
      }
    }
    return false;
  }

  /** JavaFX reduces a radius to half of the smallest side. */
  private static double effectiveRadius(Region region, BackgroundFill fill) {
    double side =
        Math.min(
            region.getWidth() - fill.getInsets().getLeft() - fill.getInsets().getRight(),
            region.getHeight() - fill.getInsets().getTop() - fill.getInsets().getBottom());
    return Math.min(fill.getRadii().getTopLeftHorizontalRadius(), side / 2);
  }

  @Test
  void theTitleOfTheGroupLeavesWithItsRowsIfThePreferencesSaySo() {
    show(synthetic(200, NamedGroup.DAY));
    scrollTo(100);
    assertTrue(HeadlessFx.call(() -> sticky() != null));
    ListPreferences one =
        new PreferencesReader().read("lists.sticky_titles = false").preferences().lists();
    HeadlessFx.run(() -> view.follow(one));
    HeadlessFx.awaitLayout(HeadlessFx.call(view::getScene));
    assertFalse(HeadlessFx.call(() -> sticky() != null));
    HeadlessFx.run(() -> view.follow(ListPreferences.DEFAULTS));
    HeadlessFx.awaitLayout(HeadlessFx.call(view::getScene));
    assertTrue(HeadlessFx.call(() -> sticky() != null));
  }
}
