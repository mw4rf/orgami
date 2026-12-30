package orgami.app.note;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class AddedLinesTest {
  private static Optional<String> later(String text, String written, String later) {
    return AddedLines.between(text, written).into(later);
  }

  @Test
  void whatWasTypedSinceGetsTheLines() {
    String text = "* A\n* B\n* C\n";
    String written = "* A\na\n* B\nb\n* C\nc\n";
    assertEquals(Optional.of(written), later(text, written, text));
    assertEquals(
        Optional.of("* A\na\n* B\nb\ntyped\n* C\nc\n"),
        later(text, written, "* A\n* B\ntyped\n* C\n"));
    assertEquals(Optional.of("* A\na\n* B\nb\n* C\nc\nend"), later(text, written, text + "end"));
  }

  /** Where the heading is another one now, its lines are left out; the others come. */
  @Test
  void whatIsNoLongerThereGetsNone() {
    assertEquals(
        Optional.of("* A\na\n* X\n* C\nc\n"),
        later("* A\n* B\n* C\n", "* A\na\n* B\nb\n* C\nc\n", "* A\n* X\n* C\n"));
  }

  @Test
  void whatHasNoNewLinesIsLeftAsItIs() {
    assertEquals(Optional.empty(), later("* A\n", "* A\n", "* A\nx\n"));
    assertEquals(Optional.empty(), later("* A\n* B\n", "* A\n* C\nc\n", "* A\n* B\nx\n"));
  }
}
