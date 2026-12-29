package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import orgami.app.controls.PaneLayout.Widths;

class PaneLayoutTest {
  private static final PaneLayout LAYOUT = new PaneLayout(true, 220, true, 280);

  @Test
  void sidePanesKeepTheirWidthWhileThereIsRoom() {
    assertEquals(new Widths(220, 700, 280), LAYOUT.in(1200));
    assertEquals(new Widths(220, 400, 280), LAYOUT.in(900));
  }

  @Test
  void sidePanesShrinkThenDisappear() {
    assertEquals(new Widths(220, 400, 230), LAYOUT.in(850));
    assertEquals(new Widths(190, 400, 220), LAYOUT.in(810));
    assertEquals(new Widths(220, 579, 0), LAYOUT.in(799));
    assertEquals(new Widths(190, 400, 0), LAYOUT.in(590));
    assertEquals(new Widths(0, 500, 0), LAYOUT.in(500));
  }

  @Test
  void toggledPaneIsShownOrHiddenAsTheUserSeesIt() {
    // Both do not fit in 700: the inspector is left out although it is chosen.
    PaneLayout inspector = LAYOUT.toggleInspector(700);
    assertEquals(new Widths(0, 420, 280), inspector.in(700));
    assertEquals(new Widths(220, 480, 0), inspector.toggleSidebar(700).in(700));
    assertEquals(new Widths(0, 700, 0), inspector.toggleInspector(700).in(700));
    assertEquals(LAYOUT, LAYOUT.toggleSidebar(1200).toggleSidebar(1200));
  }

  @Test
  void theContentAlwaysHasItsWidthInTheSmallestWindow() {
    for (double total = 640; total < 1000; total++) {
      for (PaneLayout layout : new PaneLayout[] {LAYOUT, LAYOUT.toggleInspector(640)}) {
        Widths widths = layout.in(total);
        assertTrue(widths.content() >= PaneLayout.CONTENT_MIN, total + ": " + widths);
        assertEquals(total, widths.sidebar() + widths.content() + widths.inspector(), 1e-9);
      }
    }
  }
}
