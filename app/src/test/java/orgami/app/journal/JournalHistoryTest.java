package orgami.app.journal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.journal.JournalHistory.JournalPlace;

class JournalHistoryTest {
  private static final LocalDate DAY = LocalDate.of(2027, 2, 3);

  private final JournalHistory history = new JournalHistory();

  private static JournalPlace place(int days) {
    return new JournalPlace(JournalLevel.DAY, DAY.plusDays(days));
  }

  @Test
  void itGoesBackAndForwardAndForks() {
    assertFalse(history.canStep(-1));
    assertFalse(history.canStep(1));
    history.visit(place(0));
    history.visit(place(1));
    history.visit(place(1));
    history.visit(place(2));
    assertFalse(history.canStep(1));
    assertEquals(Optional.of(place(1)), history.step(-1));
    assertEquals(Optional.of(place(0)), history.step(-1));
    assertEquals(Optional.empty(), history.step(-1));
    assertEquals(Optional.of(place(1)), history.step(1));

    // To show where one has gone back is no visit.
    history.visit(place(1));
    assertTrue(history.canStep(1));
    history.visit(place(5));
    assertFalse(history.canStep(1));
    assertEquals(Optional.of(place(1)), history.step(-1));
    assertEquals(Optional.of(place(5)), history.step(1));
  }

  @Test
  void aPlaceHasItsLevelAndGoesOnWithWhatIsInSight() {
    history.follow(DAY);
    assertEquals(Optional.empty(), history.current());
    for (JournalLevel level : JournalLevel.values()) {
      history.visit(new JournalPlace(level, DAY));
    }
    // The same day at another level is another place.
    int last = JournalLevel.values().length - 1;
    for (int i = last - 1; i >= 0; i--) {
      assertEquals(Optional.of(new JournalPlace(JournalLevel.values()[i], DAY)), history.step(-1));
    }
    // What is ahead stays there while the current place is scrolled.
    history.follow(DAY.minusDays(9));
    assertEquals(Optional.of(place(-9)), history.current());
    assertFalse(history.canStep(-1));
    assertEquals(Optional.of(new JournalPlace(JournalLevel.values()[1], DAY)), history.step(1));
    assertEquals(Optional.of(place(-9)), history.step(-1));
  }

  @Test
  void theFirstPlacesAreForgotten() {
    for (int day = 0; day < JournalHistory.MOST + 10; day++) {
      history.visit(place(day));
    }
    int steps = 0;
    while (history.step(-1).isPresent()) {
      steps++;
    }
    assertEquals(JournalHistory.MOST - 1, steps);
    assertEquals(Optional.of(place(10)), history.current());
  }
}
