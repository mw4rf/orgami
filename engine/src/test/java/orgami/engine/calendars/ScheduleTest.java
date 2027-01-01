package orgami.engine.calendars;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;

class ScheduleTest {
  private static final Instant NOW = Instant.parse("2027-01-01T08:00:00Z");
  private static final Duration RHYTHM = Duration.ofMinutes(90);

  private static Instant after(long minutes) {
    return NOW.plus(Duration.ofMinutes(minutes));
  }

  private static void assertNext(Instant expected, Schedule schedule) {
    assertEquals(Optional.of(expected), schedule.next(NOW, RHYTHM));
  }

  @Test
  void oneThatWasNeverReadIsDueNow() {
    assertNext(NOW, Schedule.from(Optional.empty()));
  }

  @Test
  void aSuccessHoldsForTheRhythm() {
    assertNext(after(90), Schedule.from(Optional.of(NOW)));
    assertNext(after(1), Schedule.from(Optional.of(after(-89))));
    assertNext(after(-10), Schedule.from(Optional.of(after(-100))));
    assertNext(after(90), Schedule.from(Optional.empty()).begun().succeeded(NOW));
  }

  @Test
  void theWaitsAfterFailuresAreCountedFromTheLastTry() {
    Schedule schedule = Schedule.from(Optional.of(after(-1000)));
    List<Duration> waits = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      schedule = schedule.begun().failed(NOW);
      waits.add(Duration.between(NOW, schedule.next(NOW, RHYTHM).orElseThrow()));
    }
    assertEquals(
        List.of(1, 5, 15, 60, 60, 60), waits.stream().map(wait -> (int) wait.toMinutes()).toList());

    schedule = schedule.begun().succeeded(NOW);
    assertNext(after(90), schedule);
    assertNext(after(1), schedule.begun().failed(NOW));
  }

  @Test
  void whatIsAskedForIsDueNowAndOnce() {
    Schedule asked = Schedule.from(Optional.of(NOW)).ask();
    assertNext(NOW, asked);
    assertNext(NOW, Schedule.from(Optional.empty()).begun().failed(NOW).ask());

    Schedule begun = asked.begun();
    assertEquals(Optional.empty(), begun.next(NOW, RHYTHM));
    assertEquals(begun, begun.ask());
    assertNext(after(90), begun.ask().succeeded(NOW));
  }

  @Test
  void aClockThatWasSetBackHoldsNothingUp() {
    assertNext(NOW, Schedule.from(Optional.of(after(5000))));
    assertNext(NOW, Schedule.from(Optional.empty()).begun().failed(after(5000)));
  }

  /** Whatever comes, and unless the user asks, a minute is between two tries. */
  @Test
  void twoTriesAreAMinuteApart() {
    Random random = new Random(16);
    for (int run = 0; run < 500; run++) {
      Duration rhythm = Duration.ofMinutes(5 + random.nextInt(200));
      Schedule schedule = Schedule.from(Optional.empty());
      Instant now = NOW;
      Instant answered = Instant.MIN;
      for (int step = 0; step < 200; step++) {
        now = now.plusSeconds(random.nextInt(120));
        if (schedule.next(now, rhythm).orElseThrow().isAfter(now)) {
          continue;
        }
        assertFalse(now.isBefore(answered.plusSeconds(60)));
        answered = now.plusSeconds(random.nextInt(60));
        now = answered;
        schedule =
            random.nextBoolean() ? schedule.begun().failed(now) : schedule.begun().succeeded(now);
      }
      assertTrue(answered.isAfter(NOW));
    }
  }
}
