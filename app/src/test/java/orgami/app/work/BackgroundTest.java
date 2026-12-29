package orgami.app.work;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import orgami.app.testing.HeadlessFx;

@ExtendWith(HeadlessFx.class)
class BackgroundTest {
  private final List<Object> events = new ArrayList<>();

  @Test
  void workRunsInTheBackgroundAndItsResultOnTheJavafxThread() {
    Background.Slot slot = Background.standard().slot();

    HeadlessFx.run(() ->
        slot.submit(
            Platform::isFxApplicationThread,
            onFxThread -> events.add(List.of(onFxThread, Platform.isFxApplicationThread())),
            events::add));

    HeadlessFx.waitUntil("a result", () -> !events.isEmpty());
    assertEquals(List.of(List.of(false, true)), events);
  }

  @Test
  void aNewRequestReplacesTheEarlierOne() {
    Background.Slot slot = Background.standard().slot();
    CountDownLatch release = new CountDownLatch(1);

    HeadlessFx.run(() -> {
      slot.submit(
          () -> {
            release.await();
            return "old";
          },
          events::add,
          events::add);
      slot.submit(
          () -> {
            release.countDown();
            return "new";
          },
          events::add,
          events::add);
    });

    HeadlessFx.waitUntil("a result", () -> !events.isEmpty());
    // The old result, if it came last, would be there after another turn of the thread.
    HeadlessFx.run(() -> {});
    assertEquals(List.of("new"), events);
  }

  @Test
  void workThatWaitedInVainIsNotDone() {
    List<Runnable> waiting = new java.util.ArrayList<>();
    Background.Slot slot = new Background(waiting::add).slot();
    HeadlessFx.run(() -> {
      slot.submit(() -> events.add("old"), _ -> {}, events::add);
      slot.submit(() -> events.add("new"), _ -> {}, events::add);
    });
    waiting.forEach(Runnable::run);
    assertEquals(List.of("new"), events);
    HeadlessFx.run(slot::cancel);
    waiting.forEach(Runnable::run);
    assertEquals(List.of("new"), events);
  }

  @Test
  void aFailureIsDeliveredToo() {
    HeadlessFx.run(() ->
        Background.standard()
            .slot()
            .submit(
                () -> {
                  throw new IllegalStateException("no");
                },
                events::add,
                events::add));

    HeadlessFx.waitUntil("a failure", () -> !events.isEmpty());
    assertInstanceOf(IllegalStateException.class, events.getFirst());
  }

  @Test
  void workOnTheJavafxThreadIsRefused() {
    assertThrows(IllegalStateException.class, () -> HeadlessFx.run(Background::requireBackground));
    Background.requireBackground();
  }
}
