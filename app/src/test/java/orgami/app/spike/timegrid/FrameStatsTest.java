package orgami.app.spike.timegrid;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class FrameStatsTest {
  @Test
  void nearestRank() {
    double[] values = IntStream.rangeClosed(1, 200).mapToDouble(i -> 201 - i).toArray();

    assertEquals(new FrameStats(100, 190, 198, 200), FrameStats.of(values));
    assertEquals(new FrameStats(3, 3, 3, 3), FrameStats.of(new double[] {3}));
    assertTrue(Double.isNaN(FrameStats.of(new double[0]).median()));
  }

  @Test
  void countsStrictlyOverTheLimit() {
    assertEquals(1, FrameStats.countOver(new double[] {10, 16.7, 16.8}, 16.7));
  }

  @Test
  void waveGoesBackAndForth() {
    assertEquals(0, Scenario.wave(0, 100));
    assertEquals(100, Scenario.wave(100, 100));
    assertEquals(70, Scenario.wave(130, 100));
    assertEquals(30, Scenario.wave(230, 100));
    assertEquals(0, Scenario.wave(50, 0));
  }
}
