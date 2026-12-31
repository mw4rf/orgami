package orgami.app.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.app.testing.SampleAgenda;
import orgami.app.theme.Tint;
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

  /** A colour that is none, and a category without one, leave the choice to orgami. */
  @Test
  void aCategoryHasTheColourOfThePreferences() {
    String text =
        "* a\n:PROPERTIES:\n:CATEGORY: Garden\n:END:\n* b\n:PROPERTIES:\n:CATEGORY: At home\n:END:\n"
            + "* c\n:PROPERTIES:\n:CATEGORY: Odd\n:END:\n* d\n:PROPERTIES:\n:CATEGORY: Other\n:END:\n";
    String table =
        "[agenda.category_color]\nGarden = \"brown\"\n\"At home\" = \"#123456\"\nOdd = \"no colour\"\n";
    List<Tint> own = tints(table, text);
    List<Tint> usual = tints("", text);

    assertEquals("tint-brown", own.get(0).styleClass());
    assertEquals("tint-custom", own.get(1).styleClass());
    assertEquals(usual.subList(2, 4), own.subList(2, 4));
    // The colours of the categories are for this choice only.
    assertEquals(Tint.NEUTRAL, tints("agenda.color_by = \"none\"\n" + table, text).getFirst());
  }

  @Test
  void aPriorityGivesTheColourOfItsRank() {
    String text = "* [#A] a\n* [#B] b\n* [#C] c\n* d\n* [#E] e\n* [#Z] z\n";
    assertEquals(
        List.of("tint-red", "tint-orange", "tint-blue", "tint-neutral", "tint-teal", "tint-teal"),
        tints("agenda.color_by = \"priority\"\n", text).stream().map(Tint::styleClass).toList());
    assertEquals(
        List.of("tint-red", "tint-orange", "tint-teal"),
        tints(
                "agenda.color_by = \"priority\"\n",
                "#+PRIORITIES: 1 9 5\n* [#1] a\n* [#2] b\n* [#9] c\n")
            .stream()
            .map(Tint::styleClass)
            .toList());
  }

  /** Whatever the category, and as the category that a file has by its name. */
  @Test
  void aFileGivesOneColour() {
    List<Tint> tints = tints("agenda.color_by = \"file\"\n", "#+CATEGORY: Garden\n* a\n* b :x:\n");
    assertEquals(tints("", "* a\n* b\n"), tints);
    assertFalse(tints.contains(Tint.NEUTRAL));
  }

  @Test
  void withoutColoursAllAreAlike() {
    assertEquals(
        List.of(Tint.NEUTRAL, Tint.NEUTRAL),
        tints("agenda.color_by = \"none\"\n", "* TODO [#A] a\n* DONE b :x:\n"));
  }

  private static List<Tint> tints(String given, String text) {
    Preferences preferences = new PreferencesReader().read(given).preferences();
    EntryColors colors = EntryColors.of(preferences);
    return SampleAgenda.outline(preferences, text).entries().stream().map(colors::of).toList();
  }
}
