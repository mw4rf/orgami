package orgami.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.app.testing.SampleAgenda;
import orgami.engine.preferences.AgendaPreferences.NamedSpan;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.ViewPreferences;
import orgami.engine.preferences.ViewPreferences.NamedGroup;

class FilterTest {
  private final Preferences preferences = SampleAgenda.preferences();

  private String query(Filter filter, String query, boolean agenda) {
    ViewPreferences view =
        new ViewPreferences(
            "v",
            Optional.empty(),
            List.of(
                new ViewPreferences.Block(
                    "",
                    query,
                    agenda ? Optional.of(NamedSpan.DAY) : Optional.empty(),
                    NamedGroup.NONE,
                    List.of(),
                    List.of(),
                    Optional.empty())));
    return filter.in(view, preferences).blocks().getFirst().query();
  }

  @Test
  void itNarrowsTheQueryOfEveryKindOfBlock() {
    Filter filter = Filter.NONE.toggleCategory("My cat").toggleTag("b").toggleTag("a");

    assertEquals(
        "(done or tag:x) and cat:\"My cat\" and tag:a and tag:b",
        query(filter, "done or tag:x", false));
    assertEquals("tag:a", query(Filter.NONE.toggleTag("a"), "", true));
    // What is wrong with a query is said, not hidden by the filter.
    assertEquals("(", query(filter, "(", false));
  }

  @Test
  void chosenAgainAnItemIsTakenOff() {
    Filter filter = Filter.NONE.toggleCategory("a").toggleCategory("b").toggleTag("t");
    assertEquals(List.of("b", "t"), filter.names());
    assertEquals(Filter.NONE, filter.toggleCategory("b").toggleTag("t"));
    ViewPreferences view = SampleAgenda.view("Waiting");
    assertSame(view, Filter.NONE.in(view, preferences));
  }
}
