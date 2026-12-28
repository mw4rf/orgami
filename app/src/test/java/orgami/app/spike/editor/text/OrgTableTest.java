package orgami.app.spike.editor.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class OrgTableTest {
  private static final List<String> LINES =
      List.of("before", "| a | b |", "|---+---|", "| c |   |", "after");

  @Test
  void visitsEveryCellForwardAndBackward() {
    List<TextPoint> cells =
        List.of(new TextPoint(1, 2), new TextPoint(1, 6), new TextPoint(3, 2), new TextPoint(3, 6));

    assertEquals(cells, walk(new TextPoint(1, 0), true));
    assertEquals(cells.reversed().subList(1, 4), walk(cells.getLast(), false));
  }

  @Test
  void leavesARuleForTheNearestCell() {
    assertEquals(Optional.of(new TextPoint(3, 2)), neighbour(new TextPoint(2, 4), true));
    assertEquals(Optional.of(new TextPoint(1, 6)), neighbour(new TextPoint(2, 4), false));
  }

  @Test
  void hasNoCellOutsideATable() {
    assertEquals(Optional.empty(), neighbour(new TextPoint(0, 2), true));
    assertEquals(Optional.empty(), neighbour(new TextPoint(4, 0), false));
  }

  private static List<TextPoint> walk(TextPoint from, boolean forward) {
    List<TextPoint> cells = new ArrayList<>();
    Optional<TextPoint> next = neighbour(from, forward);
    while (next.isPresent()) {
      cells.add(next.get());
      next = neighbour(next.get(), forward);
    }
    return cells;
  }

  private static Optional<TextPoint> neighbour(TextPoint from, boolean forward) {
    return OrgTable.neighbour(LINES::get, LINES.size(), from, forward);
  }
}
