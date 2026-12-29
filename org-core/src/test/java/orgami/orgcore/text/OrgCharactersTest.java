package orgami.orgcore.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.tree.FileKeyword;

class OrgCharactersTest {
  @ParameterizedTest
  @ValueSource(strings = {"CLOCKS", "clocks", "cLoCkS"})
  void asciiLettersAreAlikeInBothCases(String text) {
    assertTrue(OrgCharacters.startsWithIgnoringCase("x" + text, 1, "CLOCKS"));
    assertTrue(OrgCharacters.startsWithIgnoringCase("x" + text, 1, "clocks"));
    assertFalse(OrgCharacters.startsWithIgnoringCase("x" + text, 2, "CLOCKS"));
    assertFalse(OrgCharacters.startsWithIgnoringCase(text, -1, "CLOCKS"));
    assertEquals("clocks", OrgCharacters.foldCase(text));
  }

  /** Java folds the Kelvin sign, the long s and the Turkish letters to ASCII; Emacs does not. */
  @Test
  void noOtherCharacterIsAnAsciiLetter() {
    assertFalse(OrgCharacters.startsWithIgnoringCase("CLOC\u212A", 0, "CLOCK"));
    assertFalse(OrgCharacters.startsWithIgnoringCase("\u017Frc", 0, "src"));
    assertFalse(OrgCharacters.startsWithIgnoringCase("@", 0, "`"));
    for (int c = 0x80; c <= Character.MAX_CODE_POINT; c++) {
      if (OrgCharacters.foldCase(Character.toString(c)).charAt(0) < 0x80) {
        throw new AssertionError("U+" + Integer.toHexString(c));
      }
    }
    assertTrue(FileKeyword.of("t\u0131tle").isEmpty());
    assertTrue(FileKeyword.of("Title").isPresent());
  }

  @Test
  void otherLettersHaveTheirOwnCases() {
    assertEquals(OrgCharacters.foldCase("\u00C9T\u00C9"), OrgCharacters.foldCase("\u00E9t\u00E9"));
    assertEquals(OrgCharacters.foldCase("\u03C2"), OrgCharacters.foldCase("\u03A3"));
    assertNotEquals(OrgCharacters.foldCase("\u00E9"), OrgCharacters.foldCase("e"));
  }
}
