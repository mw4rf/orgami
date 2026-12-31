package orgami.engine.properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.engine.Files;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.EntryInfo.State;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.DurationPreferences;
import orgami.engine.preferences.TypedProperty.Type;

class PropertyDefinitionTest {
  /** The second text is the usual spelling of the first, or nothing if that one is not valid. */
  @ParameterizedTest
  @CsvSource(
      quoteCharacter = '`',
      nullValues = "-",
      value = {
        "INTEGER, 12, 12",
        "INTEGER, -007, -7",
        "INTEGER, +5, 5",
        "INTEGER, 1.0, -",
        "INTEGER, 9999999999999999999, -",
        "DECIMAL, 0.5, 0.5",
        "DECIMAL, .50, 0.5",
        "DECIMAL, 100, 100",
        "DECIMAL, 5., 5",
        "DECIMAL, -0.0, 0",
        "DECIMAL, `0,5`, -",
        "DECIMAL, 1e3, -",
        "DECIMAL, ., -",
        "DURATION, 1:30, 1:30",
        "DURATION, 90, 1:30",
        "DURATION, 0:05, 0:05",
        "DURATION, 26:00, 26:00",
        "DURATION, 1:00:15, 1:00:15",
        "DURATION, 1d 2h 5min, 26:05",
        "DURATION, 1d2:05, 26:05",
        "DURATION, 1.5h, 1:30",
        "DURATION, 1 w, 168:00",
        "DURATION, 1m, 720:00",
        "DURATION, 1y, 8766:00",
        "DURATION, 9999999y, 87659991234:00",
        "DURATION, 999999999y, -",
        "DURATION, 999999999999:59, 999999999999:59",
        "DURATION, 999999999999:59 1h, -",
        "DURATION, 1d 999999999999:59, -",
        "DURATION, 1:5, -",
        "DURATION, 1H, -",
        "DURATION, 2:05 1d, -",
        "DURATION, -1:00, -",
        "DURATION, h, -",
        "DATE, 2026-12-02, 2026-12-02",
        "DATE, <2026-12-02 Wed 13:00>, 2026-12-02",
        "DATE, [2026-12-02], 2026-12-02",
        "DATE, 2026-02-30, -",
        "DATE, 02/12/2026, -",
        "DATE, <2026-12-02 Wed>--<2026-12-03 Thu>, -",
        "URL, https://example.org/a?b, https://example.org/a?b",
        "URL, mailto:anna@example.org, mailto:anna@example.org",
        "URL, example.org, -",
        "URL, https://example.org/a b, -",
        "UUID, 0A1B2C3D-0000-4000-8000-00000000000F, 0a1b2c3d-0000-4000-8000-00000000000f",
        "UUID, 0A1B2C3D-0-4000-8000-F, -",
        "TEXT, any  text, any  text",
      })
  void values(Type type, String text, String usual) {
    PropertyDefinition definition = new PropertyDefinition(type, List.of(), false);
    Optional<TypedValue> value = definition.parse(text);

    assertEquals(Optional.ofNullable(usual), value.map(TypedValue::format));
    if (usual != null) {
      assertEquals(value, definition.parse(usual), "the usual spelling has the same value");
      assertEquals(text, definition.formatOver(text, value.get()), "unchanged value, same text");
    }
  }

  @Test
  void aChangedValueIsWrittenInTheUsualSpelling() {
    PropertyDefinition decimal = new PropertyDefinition(Type.DECIMAL, List.of(), false);
    PropertyDefinition date = new PropertyDefinition(Type.DATE, List.of(), false);
    TypedValue day = new TypedValue.Date(LocalDate.of(2027, 1, 5));

    assertEquals(
        "1.25", decimal.formatOver(".50", new TypedValue.Decimal(new BigDecimal("1.250"))));
    assertEquals("1", decimal.formatOver("free", new TypedValue.Decimal(BigDecimal.ONE)));
    assertEquals("2027-01-05", date.formatOver("2026-12-02", day));
    assertEquals("[2027-01-05 13:00]", date.formatOver("[2026-12-02 Wed 13:00]", day));
  }

  @Test
  void theFileListsTheValuesOfAnEnumeration() {
    String preferences =
        """
        [[property]]
        key = "Phase"
        type = "enum"
        values = ["draft", "final"]
        [[property]]
        key = "Size"
        type = "integer"
        """;
    String text =
        """
        #+PROPERTY: Size_ALL 1 2
        #+PROPERTY: Colour_ALL red "dark blue"
        * One
        ** Two
        :PROPERTIES:
        :phase_all: early late :ETC
        :Size_ALL: 3
        :END:
        *** Three
        """;
    List<EntryInfo> entries = FileOutline.of(Files.file("x.org", preferences, text)).entries();
    EntryInfo one = entries.get(0);
    EntryInfo three = entries.get(2);

    assertEquals(
        new PropertyDefinition(Type.ENUM, List.of("draft", "final"), false),
        PropertyDefinition.of(one, "PHASE"));
    assertEquals(
        new PropertyDefinition(Type.ENUM, List.of("early", "late"), true),
        PropertyDefinition.of(three, "Phase"));
    assertEquals(
        new PropertyDefinition(Type.ENUM, List.of("red", "dark blue"), false),
        PropertyDefinition.of(three, "Colour"));
    assertEquals(
        new PropertyDefinition(Type.INTEGER, List.of("1", "2"), false),
        PropertyDefinition.of(one, "Size"));
    assertEquals(List.of("3"), PropertyDefinition.of(three, "Size").values());
    assertEquals(Type.DURATION, PropertyDefinition.of(one, "effort").type());
    assertEquals(Type.DATE, PropertyDefinition.of(one, "LAST_REPEAT").type());
    assertEquals(Type.TEXT, PropertyDefinition.of(one, "Other").type());

    assertEquals(Optional.empty(), PropertyDefinition.of(one, "Phase").parse("Draft"));
    assertTrue(PropertyDefinition.of(three, "Phase").parse("anything").isPresent());
  }

  /** File content never reaches a log (plan/TESTING.md §7). */
  @ParameterizedTest
  @CsvSource({
    "INTEGER, 7341",
    "DECIMAL, 73.41",
    "DURATION, 73:41",
    "DATE, 2026-07-31",
    "ENUM, secret",
    "TEXT, secret",
    "URL, x:secret",
    "UUID, 0a1b2c3d-0000-4000-8000-00000000000f"
  })
  void descriptionsHaveNoContent(Type type, String text) {
    PropertyDefinition definition = new PropertyDefinition(type, List.of(text), false);
    TypedValue value = definition.parse(text).orElseThrow();

    assertTrue(definition.toString().matches("PropertyDefinition\\[type=\\w+, values=1]"));
    assertTrue(value.toString().matches("[A-Z][a-z]+(\\[length=\\d+])?"), type.toString());
  }

  @Test
  void listsOfValues() {
    assertEquals(
        List.of("a", "0:10", "b c", "", "d\"e", "f g", "h"),
        PropertyDefinition.readList(" a\t0:10 \"b c\" \"\" \"d\\\"e\" f\\ g \"h"));
    assertEquals(List.of("a", "b", "c"), PropertyDefinition.readList("a\"b\"c"));
    assertEquals(List.of(), PropertyDefinition.readList(" "));
  }

  /** The totals of plan/examples/DEMO-NOTES.md §2. */
  @Test
  void decimalsOfTheDemoFileAddUp() {
    List<EntryInfo> entries = FileOutline.of(Files.demo()).entries();

    assertEquals(new BigDecimal("145.5"), hours(entries));
    assertEquals(
        new BigDecimal("65"),
        hours(
            entries.stream()
                .filter(entry -> entry.keyword().equals(Optional.of("FACTURER")))
                .filter(entry -> entry.state().equals(Optional.of(State.DONE)))
                .toList()));
  }

  private static BigDecimal hours(List<EntryInfo> entries) {
    BigDecimal total = BigDecimal.ZERO;
    for (EntryInfo entry : entries) {
      Optional<TypedValue> value =
          entry
              .property("BILL_TIME")
              .flatMap(text -> PropertyDefinition.of(entry, "BILL_TIME").parse(text.text()));
      if (value.isPresent() && value.get() instanceof TypedValue.Decimal(BigDecimal hours)) {
        total = total.add(hours);
      }
    }
    return total.stripTrailingZeros();
  }

  /** No text makes a type fail, and what is read always reads back. */
  @ParameterizedTest
  @EnumSource(Type.class)
  void anyTextIsReadOrRefused(Type type) {
    PropertyDefinition definition = new PropertyDefinition(type, List.of("1", "h"), false);
    Random random = new Random(7);
    for (int i = 0; i < 20_000; i++) {
      StringBuilder text = new StringBuilder();
      for (int n = random.nextInt(12); n > 0; n--) {
        text.append("0123456789:.-+ hmindwy[]<>\u0661".charAt(random.nextInt(27)));
      }
      Optional<TypedValue> value = definition.parse(text.toString());
      value.ifPresent(v -> assertEquals(value, definition.parse(v.format())));
    }
    assertTrue(definition.parse("9".repeat(100_000) + "h").isEmpty() || type == Type.TEXT);
  }

  /** The expected texts are the sums of Emacs in the oracle cases {@code sum-durations…}. */
  @ParameterizedTest
  @CsvSource({
    "1d, 8:00",
    "1.5d, 12:00",
    "1d 2:05, 10:05",
    "1w, 40:00",
    "1w 1d 0:30, 48:30",
    "1m, 720:00",
    "1y, 8766:00",
    "2h 10min, 2:10",
    "90, 1:30"
  })
  void aDayAndAWeekAreAsLongAsThePreferencesSay(String text, String expected) {
    PropertyDefinition definition =
        PropertyDefinition.of(Type.DURATION, new DurationPreferences(8, 5));

    assertEquals(expected, definition.parse(text).orElseThrow().format());
  }

  /** What would be another duration without the preferences is not turned into hours. */
  @ParameterizedTest
  @CsvSource({"2d, true", "1w, true", "2h, false", "1m, false", "90, false", "soon, false"})
  void onlyDaysAndWeeksDependOnTheUnits(String text, boolean expected) {
    assertEquals(
        expected,
        PropertyDefinition.of(Type.DURATION, new DurationPreferences(8, 5)).dependsOnUnits(text));
    assertFalse(
        PropertyDefinition.of(Type.DURATION, DurationPreferences.DEFAULTS).dependsOnUnits(text));
  }
}
