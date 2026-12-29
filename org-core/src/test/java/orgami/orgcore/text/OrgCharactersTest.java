package orgami.orgcore.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.BitSet;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.orgcore.SyntaxDump;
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

  /** Every character, against the lists that Emacs gives. */
  @Test
  void classesAreThoseOfEmacs() {
    assertEquals(List.of(), differences("word", OrgCharacters::isWord));
    assertEquals(
        List.of(), differences("space", c -> c < 0x10000 && OrgCharacters.isWhitespace((char) c)));
    // Emacs may know a later version of Unicode than Java.
    assertEquals(List.of(), differences("letter", OrgCharacters::isLetter, true));
    assertEquals(List.of(), differences("before-letter", OrgCharacters::joinsLetter, true));
  }

  private static List<String> differences(String name, IntPredicate found) {
    return differences(name, found, false);
  }

  private static List<String> differences(
      String name, IntPredicate found, boolean definedCharactersOnly) {
    BitSet expected = new BitSet();
    for (String range : SyntaxDump.vocabulary(name)) {
      int dash = range.indexOf('-');
      expected.set(
          Integer.parseInt(range.substring(0, dash), 16),
          Integer.parseInt(range.substring(dash + 1), 16) + 1);
    }
    assertFalse(expected.isEmpty());
    return IntStream.rangeClosed(0, Character.MAX_CODE_POINT)
        .filter(c -> c < Character.MIN_SURROGATE || c > Character.MAX_SURROGATE)
        .filter(c -> !definedCharactersOnly || Character.isDefined(c))
        .filter(c -> expected.get(c) != found.test(c))
        .mapToObj(Integer::toHexString)
        .toList();
  }

  @Test
  void otherLettersHaveTheirOwnCases() {
    assertEquals(OrgCharacters.foldCase("\u00C9T\u00C9"), OrgCharacters.foldCase("\u00E9t\u00E9"));
    assertEquals(OrgCharacters.foldCase("\u03C2"), OrgCharacters.foldCase("\u03A3"));
    assertNotEquals(OrgCharacters.foldCase("\u00E9"), OrgCharacters.foldCase("e"));
  }
}
