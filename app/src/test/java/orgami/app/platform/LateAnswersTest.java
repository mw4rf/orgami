package orgami.app.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** That a late answer is that of no other request, with slots of the test: nothing is native. */
class LateAnswersTest {
  private static final Duration LIMIT = Duration.ofSeconds(30);

  private final List<FakeSlot> slots = new ArrayList<>();
  private final List<String> released = new ArrayList<>();
  private final LateAnswers<String, FakeSlot> answers = new LateAnswers<>(FakeSlot::new);

  /** What the system has put in it is there at once, or does not come in time. */
  private final class FakeSlot implements LateAnswers.Slot<String> {
    final Queue<String> held = new ArrayDeque<>();
    final List<Duration> limits = new ArrayList<>();

    FakeSlot() {
      slots.add(this);
    }

    @Override
    public Optional<String> await(Duration limit) {
      limits.add(limit);
      return Optional.ofNullable(held.poll());
    }

    @Override
    public void release(String answer) {
      released.add(answer);
    }
  }

  private static final Consumer<LateAnswers.Slot<String>> SILENT = _ -> {};

  private Optional<String> ask(String answer) {
    return answers.ask(LIMIT, slot -> slot.held.add(answer));
  }

  @Test
  void oneSlotServesRequestsThatAreAnswered() {
    assertEquals(Optional.of("first"), ask("first"));
    assertEquals(Optional.of("second"), ask("second"));
    assertEquals(1, slots.size());
    assertEquals(List.of(LIMIT, LIMIT), slots.getFirst().limits);
    // They are the caller's.
    assertEquals(List.of(), released);
  }

  @Test
  void aLateAnswerIsReleasedAtTheNextRequest() {
    assertEquals(Optional.empty(), answers.ask(LIMIT, SILENT::accept));
    slots.getFirst().held.add("late");
    assertEquals(Optional.of("second"), ask("second"));
    assertEquals(List.of("late"), released);
    // Its answer has come: it can be used again.
    assertEquals(1, slots.size());
  }

  /** The answer of the first comes while the second waits, before that of the second. */
  @Test
  void aLateAnswerIsNotThatOfTheRequestUnderWay() {
    assertEquals(Optional.empty(), answers.ask(LIMIT, SILENT::accept));
    assertEquals(
        Optional.of("second"),
        answers.ask(
            LIMIT,
            slot -> {
              slots.getFirst().held.add("late");
              slot.held.add("second");
            }));
    assertEquals(2, slots.size());
    assertEquals(List.of(), released);

    // Nor does it end the wait of a request that is not answered.
    assertEquals(Optional.empty(), answers.ask(LIMIT, SILENT::accept));
    assertEquals(List.of("late"), released);
  }

  @Test
  void theEndReleasesWhatCameAndWaitsForNothing() {
    answers.releaseLate();
    answers.ask(LIMIT, SILENT::accept);
    answers.ask(LIMIT, SILENT::accept);
    slots.getFirst().held.add("late");
    answers.releaseLate();
    assertEquals(List.of("late"), released);
    answers.releaseLate();
    assertEquals(List.of("late"), released);
    assertEquals(List.of(LIMIT, Duration.ZERO, Duration.ZERO), slots.getFirst().limits);
    assertEquals(List.of(LIMIT, Duration.ZERO, Duration.ZERO), slots.getLast().limits);
  }

  /** Nobody knows whether the system took it. */
  @Test
  void theSlotOfARequestThatFailedIsNotUsedAgain() {
    assertThrows(
        IllegalStateException.class,
        () ->
            answers.ask(
                LIMIT,
                _ -> {
                  throw new IllegalStateException("native call");
                }));
    assertEquals(Optional.of("second"), ask("second"));
    assertEquals(2, slots.size());
  }
}
