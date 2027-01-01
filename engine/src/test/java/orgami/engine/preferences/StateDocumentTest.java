package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

  @Test
  void aKeyIsTakenOutWithItsCommentsAndNothingElse() {
    StateDocument before =
        StateDocument.parse(
                """
                # mine
                future = 1

                [window]
                x = 3
                # how wide
                width = 5 # wide

                [sidebar]
                groups = ["a"]
                """)
            .orElseThrow();

    StateDocument after = before.without(WIDTH).without(GROUPS);

    assertEquals(Optional.empty(), after.value(WIDTH));
    assertEquals(Optional.empty(), after.value(GROUPS));
    assertEquals(Optional.of(3L), after.value(PreferencePath.of("window", "x")));
    assertEquals(Optional.of(1L), after.value(PreferencePath.of("future")));
    assertTrue(after.text().startsWith("# mine\nfuture = 1\n\n[window]\nx = 3\n"), after.text());
    assertEquals(Optional.of(7L), after.with(WIDTH, 7L).value(WIDTH));
  }

  @Test
  void aKeyThatIsAbsentChangesNothing() {
    StateDocument before = StateDocument.parse("window = 3 # odd\n").orElseThrow();
    assertSame(before, before.without(WIDTH));
    assertSame(before, before.without(GROUPS));
    assertSame(StateDocument.EMPTY, StateDocument.EMPTY.without(WIDTH));
    assertEquals(
        "window = {}\n",
        StateDocument.parse("window = {width = 1}\n").orElseThrow().without(WIDTH).text());
  }
}
