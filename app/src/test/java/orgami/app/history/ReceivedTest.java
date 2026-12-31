package orgami.app.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.app.history.Received.Range;

class ReceivedTest {
  private static String id(int number) {
    return String.format("%040x", number);
  }

  @Test
  void onlyTheIdentifiersOfTwoCommitsAreARange() {
    assertEquals(Optional.of(new Range(id(1), id(2))), Range.of(id(1), id(2)));
    assertEquals(Optional.empty(), Range.of(id(1), id(1)));
    assertEquals(Optional.empty(), Range.of("", id(1)));
    assertEquals(Optional.empty(), Range.of(id(1), "notes/a.org"));
    assertEquals(Optional.empty(), Range.of(id(1), id(2).substring(1)));
    assertThrows(IllegalArgumentException.class, () -> new Range(id(1), "HEAD"));
    Range range = new Range(id(1), id(2));
    assertEquals(Optional.of(range), Range.read(range.text()));
    assertEquals(Optional.empty(), Range.read(range.text() + " x"));
  }

  @Test
  void theOldestExchangesAreForgottenFirst() {
    Received received = Received.NONE;
    for (int i = 1; i <= Received.MOST + 3; i++) {
      received = received.with(new Range(id(i), id(i + 1)));
    }
    assertEquals(
        IntStream.rangeClosed(4, Received.MOST + 3)
            .mapToObj(i -> new Range(id(i), id(i + 1)))
            .toList(),
        received.unopened());
    Range last = received.last().orElseThrow();
    assertEquals(new Received(Optional.of(last), List.of()), received.opened(received.unopened()));
  }
}
