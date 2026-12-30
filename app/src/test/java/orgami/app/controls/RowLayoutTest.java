package orgami.app.controls;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Messages.Language;
import orgami.app.model.AgendaList;
import orgami.app.model.DateMark.Kind;
import orgami.app.model.ViewRows;
import orgami.app.testing.SampleAgenda;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

class RowLayoutTest {
  private static final double EM = 13;

  /** How wide a long date is, with its icon. */
  private static final double DATE = 119;

  private final AgendaList bills = list("To bill");

  /** Nothing overlaps, and the title keeps some room, at any width of the pane. */
  @Test
  void partsNeverOverlap() {
    for (double width = 400; width <= 2000; width += 7) {
      RowLayout layout = RowLayout.of(width, EM, 80, DATE, bills);
      List<double[]> parts = new ArrayList<>();
      parts.add(new double[] {layout.keywordX(), layout.keywordWidth()});
      if (layout.priorityWidth() > 0) {
        parts.add(new double[] {layout.priorityX(), layout.priorityWidth()});
      }
      parts.add(new double[] {layout.titleX(), layout.titleEnd() - layout.titleX()});
      if (layout.categoryWidth() > 0) {
        parts.add(new double[] {layout.categoryX(), layout.categoryWidth()});
      }
      for (int i = 0; i < layout.cells().size(); i++) {
        parts.add(new double[] {layout.cells().get(i), layout.cellWidths().get(i)});
      }
      List<Kind> kinds =
          layout.sharedDates()
              ? List.of(Kind.SCHEDULED)
              : List.of(Kind.SCHEDULED, Kind.DEADLINE, Kind.OTHER);
      for (Kind kind : kinds) {
        if (layout.dateX(kind) >= 0) {
          parts.add(new double[] {layout.dateX(kind), layout.dateWidth()});
        }
      }
      for (int i = 1; i < parts.size(); i++) {
        double end = parts.get(i - 1)[0] + parts.get(i - 1)[1];
        assertTrue(parts.get(i)[0] >= end, "part " + i + " at width " + width);
      }
      assertTrue(
          layout.titleEnd() - layout.titleX() >= RowLayout.MIN_TITLE * EM,
          "title at width " + width);
    }
  }

  /** The view asks for its columns, so they stay when the dates have gone. */
  @Test
  void aNarrowListLeavesOutTheColumnsLast() {
    RowLayout wide = RowLayout.of(1200, EM, 80, DATE, bills);
    assertEquals(2, wide.cells().size());
    assertTrue(wide.dateX(Kind.SCHEDULED) > 0);

    RowLayout narrow = RowLayout.of(540, EM, 80, DATE, bills);
    assertEquals(2, narrow.cells().size());
    for (Kind kind : Kind.values()) {
      assertEquals(-1, narrow.dateX(kind));
    }

    assertEquals(1, RowLayout.of(420, EM, 80, DATE, bills).cells().size());
  }

  /** The letters of some systems are wider than those of a Mac: the date is measured. */
  @Test
  void theColumnOfTheDatesIsAsWideAsTheLongestOne() {
    assertEquals(140, RowLayout.of(1200, EM, 80, 140, bills).dateWidth());
    // Within bounds: the titles need the room.
    assertEquals(RowLayout.MAX_DATE * EM, RowLayout.of(1200, EM, 80, 400, bills).dateWidth());
  }

  /** Before the dates go, they share the place of one. */
  @Test
  void theDatesOfANarrowListShareOneColumn() {
    AgendaList all = list(SampleAgenda.view("todo:any", NamedGroup.NONE));
    assertTrue(all.dates().size() > 1, "" + all.dates());
    boolean shared = false;
    for (double width = 400; width <= 2000; width += 7) {
      RowLayout layout = RowLayout.of(width, EM, 80, DATE, all);
      if (layout.sharedDates()) {
        shared = true;
        assertEquals(
            1, all.dates().stream().map(layout::dateX).distinct().count(), "width " + width);
      }
    }
    assertTrue(shared);
  }

  private static AgendaList list(String view) {
    return list(SampleAgenda.view(view));
  }

  private static AgendaList list(ViewPreferences view) {
    return new ViewRows(
            SampleAgenda.preferences(), Messages.load(Language.ENGLISH), SampleAgenda.TODAY)
        .of(SampleAgenda.evaluate(view, SampleAgenda.demo()));
  }
}
