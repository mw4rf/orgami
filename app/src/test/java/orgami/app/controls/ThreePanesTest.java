package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.controls.ThreePanes.Column;
import orgami.app.controls.ThreePanes.Side;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.Snapshots;

/** The side panes as drawers over the content; side by side they are in {@code MainWindowTest}. */
@ExtendWith(HeadlessFx.class)
class ThreePanesTest {
  private static final PaneLayout GIVEN = new PaneLayout(true, 250, false, 300);

  private final List<String> asked = new ArrayList<>();
  private ThreePanes panes;
  private Button above;
  private TextField search;
  private Button place;
  private Button otherPlace;
  private Button row;
  private Button otherRow;
  private TextField field;
  private Button below;
  private Scene scene;

  @BeforeEach
  void show() {
    VBox root =
        HeadlessFx.call(() -> {
          panes = new ThreePanes("sidebar width", "inspector width");
          above = new Button("above");
          search = new TextField();
          place = new Button("place");
          otherPlace = new Button("other place");
          row = new Button("row");
          otherRow = new Button("other row");
          field = new TextField("a title");
          below = new Button("below");
          above.setOnAction(_ -> panes.toggleSidebar());
          panes.setSidebar(new VBox(place, otherPlace));
          panes.setContent(new VBox(row, otherRow));
          panes.setInspector(new VBox(field));
          panes.layoutProperty().set(GIVEN);
          panes.setOnFocusContent(() -> asked.add("content"));
          panes.setDrawers(true);
          panes.setPrefHeight(500);
          return new VBox(above, search, panes, below);
        });
    scene = Snapshots.show(root, 1000, 700);
    HeadlessFx.run(row::requestFocus);
  }

  @AfterEach
  void close() {
    HeadlessFx.run(() -> scene.getWindow().hide());
  }

  private Region pane(String type) {
    return HeadlessFx.call(() -> (Region) panes.lookup(type));
  }

  private Node focus() {
    return HeadlessFx.call(scene::getFocusOwner);
  }

  private void toggleSidebar() {
    HeadlessFx.run(panes::toggleSidebar);
    HeadlessFx.awaitLayout(scene);
  }

  private void toggleInspector() {
    HeadlessFx.run(panes::toggleInspector);
    HeadlessFx.awaitLayout(scene);
  }

  private Side open() {
    return HeadlessFx.call(() -> panes.drawerProperty().get());
  }

  @ParameterizedTest
  @ValueSource(doubles = {300, 640, 1000, 1600})
  void theSidePanesAreNeverBesideTheContent(double total) {
    HeadlessFx.run(() -> {
      ThreePanes other = new ThreePanes("a", "b");
      new Pane(other);
      other.layoutProperty().set(new PaneLayout(true, 400, true, 480));
      other.setDrawers(true);
      other.resize(total, 500);
      for (Runnable toggle :
          List.<Runnable>of(
              () -> {}, other::toggleSidebar, other::toggleInspector, other::toggleInspector)) {
        toggle.run();
        other.requestLayout();
        other.layout();
        Region content = (Region) other.lookup(".content-pane");
        assertEquals(0, content.getLayoutX());
        assertEquals(total, content.getWidth());
        Side side = other.drawerProperty().get();
        Region sidebar = (Region) other.lookup(".sidebar-pane");
        Region inspector = (Region) other.lookup(".inspector-pane");
        assertEquals(side == Side.SIDEBAR, sidebar.isVisible());
        assertEquals(side == Side.INSPECTOR, inspector.isVisible());
        assertEquals(side != null, other.lookup(".drawer-veil").isVisible());
        assertEquals(side == Side.SIDEBAR ? Math.min(400, total - 48) : 0, sidebar.getWidth());
        assertEquals(side == Side.INSPECTOR ? Math.min(480, total - 48) : 0, inspector.getWidth());
        if (side == Side.INSPECTOR) {
          assertEquals(total, inspector.getLayoutX() + inspector.getWidth());
        }
      }
    });
  }

  @Test
  void aDrawerHasTheWidthOfThePaneAndTheWholeHeight() {
    toggleSidebar();
    assertEquals(250, pane(".sidebar-pane").getWidth());
    assertEquals(panes.getHeight(), pane(".sidebar-pane").getHeight());
    assertEquals(1000, pane(".drawer-veil").getWidth());
    toggleInspector();
    assertEquals(300, pane(".inspector-pane").getWidth());
    assertFalse(pane(".sidebar-pane").isVisible(), "one at a time");
    assertEquals(Side.INSPECTOR, open());
  }

  @Test
  void aDrawerThatLeavesNothingTakesTheWholeWidth() {
    HeadlessFx.run(() -> panes.setDrawerRest(0));
    toggleSidebar();
    assertEquals(1000, pane(".sidebar-pane").getWidth());
    toggleInspector();
    assertEquals(1000, pane(".inspector-pane").getWidth());
    assertEquals(0, pane(".inspector-pane").getLayoutX());
    assertTrue(
        HeadlessFx.call(
            () -> panes.lookupAll(".pane-divider").stream().noneMatch(Node::isVisible)));
    // A command has gone to the page, which nobody would see.
    HeadlessFx.run(row::requestFocus);
    HeadlessFx.awaitLayout(scene);
    assertNull(open());
    assertSame(row, focus());
  }

  @Test
  void theVisibleBindingsFollowTheDrawer() {
    var sidebar = HeadlessFx.call(panes::sidebarVisible);
    var inspector = HeadlessFx.call(panes::inspectorVisible);
    assertFalse(HeadlessFx.call(sidebar::get), "shown in the layout, but no drawer is open");
    toggleSidebar();
    assertTrue(HeadlessFx.call(sidebar::get));
    toggleInspector();
    assertFalse(HeadlessFx.call(sidebar::get));
    assertTrue(HeadlessFx.call(inspector::get));
    toggleInspector();
    assertFalse(HeadlessFx.call(inspector::get));
  }

  @Test
  void theCommandAgainTheVeilAndEscapeClose() {
    toggleSidebar();
    toggleSidebar();
    assertNull(open());
    assertSame(row, focus());

    toggleSidebar();
    HeadlessFx.click(pane(".drawer-veil"));
    HeadlessFx.awaitLayout(scene);
    assertNull(open());
    assertFalse(pane(".drawer-veil").isVisible());
    assertSame(row, focus());

    for (Runnable toggle : List.<Runnable>of(this::toggleSidebar, this::toggleInspector)) {
      toggle.run();
      HeadlessFx.type(KeyCode.ESCAPE);
      HeadlessFx.awaitLayout(scene);
      assertNull(open());
      assertSame(row, focus());
    }
  }

  /** Such as the editor, for which the key has a meaning. */
  @Test
  void escapeIsFirstForWhatHasTheKeyboard() {
    HeadlessFx.run(() -> row.addEventHandler(KeyEvent.KEY_PRESSED, KeyEvent::consume));
    toggleInspector();
    HeadlessFx.run(row::requestFocus);
    HeadlessFx.type(KeyCode.ESCAPE);
    assertEquals(Side.INSPECTOR, open());
    HeadlessFx.run(otherRow::requestFocus);
    HeadlessFx.type(KeyCode.ESCAPE);
    assertNull(open());
  }

  @Test
  void aDrawerHasTheKeyboardAndRemembersWhere() {
    toggleSidebar();
    assertSame(place, focus());
    HeadlessFx.run(otherPlace::requestFocus);
    // The row is what the keyboard goes back to, also through the other drawer.
    toggleInspector();
    assertSame(field, focus());
    assertEquals("", HeadlessFx.call(field::getSelectedText), "the next key replaces nothing");
    toggleSidebar();
    assertSame(otherPlace, focus());
    toggleSidebar();
    assertSame(row, focus());
  }

  @Test
  void aDrawerWithoutAnyControlHasTheKeyboardItself() {
    HeadlessFx.run(() -> panes.setInspector(new Region()));
    toggleInspector();
    assertSame(pane(".inspector-pane"), focus());
    HeadlessFx.type(KeyCode.ESCAPE);
    assertNull(open());
    assertSame(row, focus());
  }

  @Test
  void aClickOnTheButtonGivesTheKeyboardBackToTheRow() {
    HeadlessFx.click(above);
    HeadlessFx.awaitLayout(scene);
    assertEquals(Side.SIDEBAR, open());
    assertSame(place, focus());
    HeadlessFx.click(above);
    HeadlessFx.awaitLayout(scene);
    assertNull(open());
    assertSame(row, focus());
  }

  @Test
  void whatIsGoneGetsNoKeyboard() {
    toggleSidebar();
    HeadlessFx.run(() -> panes.setContent(new VBox(new Button("another page"))));
    toggleSidebar();
    assertEquals(List.of("content"), asked);
  }

  @Test
  void theKeyboardStaysWhereTheUserHasGoneMeanwhile() {
    toggleInspector();
    HeadlessFx.run(search::requestFocus);
    toggleInspector();
    assertSame(search, focus());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void theTabKeyDoesNotGoBehindADrawer(boolean inspector) {
    if (inspector) {
      toggleInspector();
    } else {
      toggleSidebar();
    }
    List<Node> seen = new ArrayList<>();
    for (int i = 0; i < 12; i++) {
      HeadlessFx.type(KeyCode.TAB);
      HeadlessFx.awaitLayout(scene);
      seen.add(focus());
    }
    assertFalse(seen.contains(row));
    assertFalse(seen.contains(otherRow));
    assertTrue(seen.containsAll(List.of(above, below)), "the rest of the window is reached");
    assertTrue(seen.contains(inspector ? field : otherPlace));
    assertFalse(HeadlessFx.call(row::isDisabled), "what is behind is as it was");
    assertEquals(inspector ? Side.INSPECTOR : Side.SIDEBAR, open());
  }

  @Test
  void theArrowsDoNotGoBehindADrawer() {
    toggleSidebar();
    HeadlessFx.type(KeyCode.RIGHT, KeyCode.RIGHT, KeyCode.DOWN, KeyCode.RIGHT);
    HeadlessFx.awaitLayout(scene);
    assertEquals(Side.SIDEBAR, open());
  }

  /** A command that goes to a page has chosen a place; the inspector is about the page. */
  @Test
  void theSidebarGivesWayWhenThePageGetsTheKeyboard() {
    toggleSidebar();
    HeadlessFx.run(otherRow::requestFocus);
    assertNull(open());
    assertSame(otherRow, focus());

    toggleInspector();
    HeadlessFx.run(row::requestFocus);
    assertEquals(Side.INSPECTOR, open());
    HeadlessFx.type(KeyCode.TAB);
    assertSame(field, focus());
    HeadlessFx.run(row::requestFocus);
    HeadlessFx.type(KeyCode.ESCAPE);
    assertNull(open());
    assertSame(row, focus());
  }

  @Test
  void theLayoutOfThePanesComesBackAsItWas() {
    toggleSidebar();
    toggleInspector();
    assertEquals(GIVEN, HeadlessFx.call(() -> panes.layoutProperty().get()));
    HeadlessFx.run(() -> panes.setDrawers(false));
    HeadlessFx.awaitLayout(scene);
    assertEquals(GIVEN, HeadlessFx.call(() -> panes.layoutProperty().get()));
    assertNull(open());
    assertEquals(250, pane(".sidebar-pane").getWidth());
    assertEquals(250, pane(".content-pane").getLayoutX());
    assertFalse(pane(".inspector-pane").isVisible());
    assertFalse(pane(".drawer-veil").isVisible());
    assertSame(row, focus());

    // The keyboard is not left in a pane that goes.
    HeadlessFx.run(place::requestFocus);
    HeadlessFx.run(() -> panes.setDrawers(true));
    assertEquals(List.of("content"), asked);
  }

  @ParameterizedTest
  @CsvSource({
    "1200, 760, 220, 760",
    "1000, 760, 120, 760",
    "760, 760, 0, 760",
    "640, 760, 0, 640",
    "1200, 988, 106, 988",
    "1200, Infinity, 0, 1200"
  })
  void aPageOfTextIsInTheMiddle(double total, double measure, double x, double width) {
    assertEquals(new Column(x, width), Column.in(total, measure));
  }

  @Test
  void onlyThePageIsNarrowerNotItsBackground() {
    HeadlessFx.run(() -> panes.setMeasure(760));
    HeadlessFx.awaitLayout(scene);
    Region page = HeadlessFx.call(() -> (Region) row.getParent());
    assertEquals(760, page.getWidth());
    assertEquals(120, page.getLayoutX());
    assertEquals(1000, pane(".content-pane").getWidth());
    HeadlessFx.run(() -> panes.setMeasure(Double.POSITIVE_INFINITY));
    HeadlessFx.awaitLayout(scene);
    assertEquals(1000, page.getWidth());
  }
}
