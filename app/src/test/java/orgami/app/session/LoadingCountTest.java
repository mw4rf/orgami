package orgami.app.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.session.SessionState.Loading;
import orgami.store.Workspace.Progress;

class LoadingCountTest {
  private final LoadingCount count = new LoadingCount();

  /** Shows each number before the next one comes. */
  private List<Integer> shown(int total, int... numbers) {
    List<Integer> all = new ArrayList<>();
    Loading shown = new Loading(0, 0);
    for (int read : numbers) {
      assertTrue(count.offer(new Progress(read, total)));
      Loading before = shown;
      shown = count.next(before).orElse(before);
      if (shown != before) {
        all.add(shown.read());
      }
    }
    return all;
  }

  @Test
  void aNumberThatComesLateIsNotShown() {
    assertEquals(List.of(0, 2, 4, 5), shown(5, 0, 2, 1, 4, 3, 5));
  }

  @Test
  void ofThoseThatWaitTheFurthestIsShown() {
    assertTrue(count.offer(new Progress(1, 5)));
    assertFalse(count.offer(new Progress(3, 5)));
    assertFalse(count.offer(new Progress(2, 5)));
    assertEquals(new Loading(3, 5), count.next(new Loading(0, 5)).orElseThrow());
    // The next one asks again.
    assertTrue(count.offer(new Progress(4, 5)));
  }

  @Test
  void nothingIsShownOverTheContentAndNothingWaitsAfterIt() {
    assertTrue(count.offer(new Progress(1, 5)));
    assertEquals(Optional.empty(), count.next(new SessionState.Ready()));
    assertTrue(count.offer(new Progress(2, 5)));
  }

  @Test
  void anotherReadingStartsAgain() {
    assertTrue(count.offer(new Progress(0, 7)));
    assertEquals(new Loading(0, 7), count.next(new Loading(4, 5)).orElseThrow());
  }
}
