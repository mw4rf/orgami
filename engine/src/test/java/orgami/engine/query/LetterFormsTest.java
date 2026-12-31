package orgami.engine.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.text.Normalizer;
import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import orgami.engine.git.Repository;
import orgami.engine.preferences.SearchPreferences;
import orgami.engine.preferences.SearchPreferences.LetterCase;

class LetterFormsTest {
  private static boolean finds(String wanted, boolean anyCase, boolean anyAccent, String text) {
    return LetterForms.of(wanted, anyCase, anyAccent).pattern().matcher(text).matches();
  }

  @Test
  void theExpressionHoldsTheFormsAndNothingSpecial() {
    assertEquals(Optional.empty(), LetterForms.of("a.b", false, false).expression());
    assertEquals(
        Optional.of("(\u00e9|\u00c9)\\. 1"), LetterForms.of("\u00e9. 1", true, false).expression());
    assertEquals(Optional.of("[xX]\\*\\(\\["), LetterForms.of("x*([", true, false).expression());
    String all = LetterForms.of("e", true, true).expression().orElseThrow();
    assertTrue(all.startsWith("([eE]|"), all);
    for (String form : new String[] {"\u00c9", "\u00ea", "\u1ec7", "\u0301", "\u0323"}) {
      assertTrue(all.contains("|" + form) || all.contains("(" + form), form);
    }
  }

  /** On a Mac git composes what it is asked, where two characters that compose are neighbours. */
  @Test
  void nothingInTheExpressionComposes() {
    for (String wanted : new String[] {"e\u0301t\u0301", "=\u0338", "\uac01", "\u00e9e\u0301"}) {
      for (Repository.Letters letters : Repository.Letters.values()) {
        String expression = letters.forms(wanted).expression().orElse(wanted);
        assertTrue(
            Normalizer.isNormalized(
                expression.replaceAll("[\u212a\u212b]", ""), Normalizer.Form.NFC));
      }
    }
    LetterForms exact = LetterForms.of("e\u0301.", false, false);
    assertEquals(Optional.of("e(\u0301)\\."), exact.expression());
    assertTrue(exact.pattern().matcher("e\u0301.").matches());
  }

  @Test
  void theFormsAreThoseOfTheSearch() {
    assertTrue(finds("\u0153\u00df", true, false, "\u0152\u1e9e"));
    assertFalse(finds("\u00df", true, true, "ss"));
    assertFalse(finds("o", true, true, "\u00f8"));
    assertTrue(finds("\u0439", true, true, "\u0418"));
    assertFalse(finds("\u0439", true, false, "\u0418"));
    // Not a mark of Latin letters, and one that no letter is composed with.
    assertTrue(finds("e", false, true, "e\u0308\u0332"));
    assertTrue(finds("=", false, true, "\u2260"));
    // Three letters have two small forms. The search misses the other one at the start of a word.
    assertTrue(finds("s\u03c3\u0131", true, false, "\u017f\u03c2i"));
    assertTrue(finds("\u03b9", true, false, "\u0345"));
    assertFalse(finds("\u03b9", true, true, "\u0345"));
    // Accents alone are what is sought.
    assertTrue(finds("\u0301", false, true, "\u0301"));
    String syllable = "\uac01";
    assertTrue(finds(syllable, true, true, Normalizer.normalize(syllable, Normalizer.Form.NFD)));
    assertFalse(finds(syllable, true, false, "\uac00"));
  }

  @Test
  void aTextThatIsTooLongIsLookedForAsItIs() {
    String most = "b".repeat(LetterForms.MAX_TEXT);
    assertTrue(finds(most, true, true, most.toUpperCase()));
    assertFalse(finds(most + "b", true, true, (most + "b").toUpperCase()));
    assertTrue(finds(most + "b", true, true, most + "b"));
    assertEquals(Optional.empty(), LetterForms.of(most + "b", true, true).expression());
    // Each has too many forms.
    String vowels = "a".repeat(LetterForms.MAX_TEXT);
    assertEquals(Optional.empty(), LetterForms.of(vowels, true, true).expression());
    assertFalse(finds(vowels, true, true, vowels.toUpperCase()));
    assertThrows(IllegalArgumentException.class, () -> LetterForms.of("", true, true));
  }

  /** The words that git looks for and that a passage marks are those that the search page finds. */
  @Test
  void aTextIsFoundIfTheSearchFindsIt() {
    String[] letters = {
      "e",
      "E",
      "\u00e9",
      "\u00c9",
      "\u1ec7",
      "e\u0301",
      "E\u0301",
      "\u0301",
      "t",
      "T",
      "\u1e6b",
      "\u0153",
      "\u0152",
      "\u00df",
      "\u1e9e",
      "i",
      "\u0130",
      "I",
      "k",
      "\u212a",
      "s",
      "\u00e5",
      "\u212b",
      "\u03c3",
      "\u03a3",
      "\u03af",
      "\u0439",
      "\u0438",
      ".",
      "=",
      "\u2260",
      " ",
      "\ud801\udc00",
      "\ud801\udc28",
      "["
    };
    Random random = new Random(20261231);
    int found = 0;
    for (int i = 0; i < 10_000; i++) {
      String text = some(letters, random, 6);
      String wanted = some(letters, random, 2);
      for (LetterCase letterCase : LetterCase.values()) {
        for (boolean anyAccent : new boolean[] {false, true}) {
          SearchPreferences defaults = SearchPreferences.DEFAULTS;
          SearchPreferences preferences =
              new SearchPreferences(
                  defaults.groupBy(), defaults.kind(), defaults.preview(), letterCase, anyAccent);
          boolean expected = new TextSearch(wanted, preferences).isIn(text);
          boolean is =
              LetterForms.of(wanted, preferences.ignoresCaseOf(wanted), anyAccent)
                  .pattern()
                  .matcher(text)
                  .find();
          found += is ? 1 : 0;
          assertEquals(
              expected, is, () -> escaped(wanted) + " in " + escaped(text) + " " + preferences);
        }
      }
    }
    assertTrue(found > 5_000);
  }

  private static String some(String[] letters, Random random, int most) {
    StringBuilder text = new StringBuilder();
    for (int left = 1 + random.nextInt(most); left > 0; left--) {
      text.append(letters[random.nextInt(letters.length)]);
    }
    return text.toString();
  }

  private static String escaped(String text) {
    StringBuilder escaped = new StringBuilder();
    text.chars().forEach(c -> escaped.append(String.format("\\u%04x", c)));
    return escaped.toString();
  }
}
