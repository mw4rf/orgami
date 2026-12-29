package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class StateDocumentTest {
  private static final PreferencePath WIDTH = PreferencePath.of("window", "width");
  private static final PreferencePath GROUPS = PreferencePath.of("sidebar", "groups");

  @Test
  void valuesAreAddedAndReplacedAndTheRestIsKept() {
    StateDocument before =
        StateDocument.parse("# mine\nfuture = 1\n\n[window]\nwidth = 5 # wide\n").orElseThrow();
    assertEquals(Optional.of(5L), before.value(WIDTH));
    assertEquals(Optional.empty(), before.value(GROUPS));

    StateDocument after = before.with(WIDTH, 7.5).with(GROUPS, List.of("a", "b"));

    assertEquals(Optional.of(7.5), after.value(WIDTH));
    assertEquals(Optional.of(List.of("a", "b")), after.value(GROUPS));
    assertEquals(after.text(), StateDocument.parse(after.text()).orElseThrow().text());
    assertEquals(
        "# mine\nfuture = 1\n\n[window]\nwidth = 7.5 # wide\n",
        after.text().substring(0, before.text().length() + 2));
    assertEquals(Optional.of(List.of()), after.with(GROUPS, List.of()).value(GROUPS));
  }

  @Test
  void whatIsNoTomlIsNoDocumentAndAValueIsNotCrossed() {
    assertEquals(Optional.empty(), StateDocument.parse("[window\nwidth"));
    StateDocument number = StateDocument.parse("window = 3\n").orElseThrow();
    assertThrows(IllegalArgumentException.class, () -> number.with(WIDTH, 1L));
    assertEquals(Optional.of(1L), StateDocument.EMPTY.with(WIDTH, 1L).value(WIDTH));
  }
}
