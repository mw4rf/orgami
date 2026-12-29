package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.app.testing.SampleAgenda;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.Preferences;
import orgami.engine.preferences.PreferencesReader;

/** The colour of an entry in the calendar, as the preferences say. */
class EntryColorsTest {
  private static final String COLORS =
      """
      [[todo.sequence]]
      active = ["TODO", "GROW"]
      done = ["DONE", "EATEN"]
      [todo.keyword.GROW]
      color = "green"
      [todo.keyword.EATEN]
      color = "#123456"
      [tags.color]
      shade = "blue"
      water = "teal"
      odd = "no colour"
      """;

  private static final String TEXT =
      """
      #+CATEGORY: Garden
      * GROW Beans :odd:water:shade:
      ** TODO Poles
      ** TODO Net :shade:
      * EATEN Peas :other:
      * DONE Rake :odd:
      * Path
      """;

  private static List<String> classes(String colorBy) {
    Preferences preferences =
        new PreferencesReader()
            .read("agenda.color_by = \"" + colorBy + "\"\n" + COLORS)
            .preferences();
    EntryColors colors = EntryColors.of(preferences);
    return SampleAgenda.outline(preferences, TEXT).entries().stream()
        .map(entry -> colors.of(entry).styleClass())
        .toList();
  }

  @Test
  void aKeywordGivesTheColourThatItHasInTheLists() {
    assertEquals(
        List.of("tint-green", "tint-open", "tint-open", "tint-custom", "tint-done", "tint-neutral"),
        classes("keyword"));
  }

  /** Tags without a colour, or with one that is none, are passed over. */
  @Test
  void theFirstTagWithAColourGivesItAndItsOwnComeBeforeThoseAbove() {
    assertEquals(
        List.of(
            "tint-teal", "tint-blue", "tint-blue", "tint-neutral", "tint-neutral", "tint-neutral"),
        classes("tag"));
  }

  @Test
  void aCategoryGivesTheColourUnlessThePreferencesSayOtherwise() {
    List<String> tints = classes("category");
    assertEquals(1, tints.stream().distinct().count());
    assertFalse(tints.contains("tint-gray"));

    EntryInfo entry = SampleAgenda.outline(Preferences.DEFAULTS, TEXT).entries().getFirst();
    assertEquals(
        EntryColors.byCategory().of(entry), EntryColors.of(Preferences.DEFAULTS).of(entry));
  }
}
