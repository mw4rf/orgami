package orgami.engine.toml.tomlj;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.tomlj.Toml;
import org.tomlj.TomlParseError;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;
import orgami.engine.toml.TomlDocument.SyntaxError;

class SyntaxMessagesTest {
  private static final List<String> TEXTS =
      List.of(
          """
          [ui]
          theme = "dark"
          x = [1, 2, "a"]
          d = 1979-05-27T07:32:00Z
          t = 07:32:00
          f = 1.5e3
          h = 0xFF
          i = { a = 1, b = 2 }
          s = 'x'
          [[view]]
          name = \"""abc
          \"""
          """,
          "a.b = 1\n[a]\nc = 2\n[a.b]\n",
          "i = {a = 1}\n[i.b]\nx = 1\n",
          "v = [1]\n[[v]]\nx = 1\n",
          "[t]\n[[t]]\n",
          "d = 1979-13-45\ne = 25:61:61\ng = 99999999999999999999\nj = 1e999\nk = 0123\n",
          "l = \"\\q\"\nm = \"\\uD800\"\nn = 1979-02-30\no = 1979-05-27T07:32:00+25:00\n",
          "p = 1e-999\n",
          "[]\n",
          "a = [1,",
          "a = {b = 1",
          "[[a]\n",
          "a = '''a");

  private static final String SIGNS = "\"'[]{}=,.#\n\\ 019aTZ:-+_é\u0001\r";

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      textBlock =
          """
          a = 1 2        | unexpected '2', expected a new line or the end of the file
          a =            | unexpected end of the file, expected a value
          a = [/1,       | unexpected end of the file, expected ] or a value; the array opened at line 1, column 5 is unclosed
          a = 1/a = 2    | a is already defined at line 1, column 1
          [t]/[[t]]      | t is no array of tables: it is defined at line 1, column 1
          a = 25:00:00   | wrong date or time: the hour, expected from 00 to 23
          a = 1979-02-30 | there is no such date
          a = "\\q"       | no such escape sequence: \\q
          a = 1e999      | the decimal number is too large
          """)
  void aMessageOfTheLibraryIsAPhrase(String text, String expected) {
    assertEquals(expected, errors(text.replace('/', '\n')).getFirst().what().english());
  }

  /** The texts are broken at random, in the same way each time. */
  @Test
  void everyMessageOfTheLibraryIsKnown() {
    Random random = new Random(20261202);
    Set<String> unknown = new TreeSet<>();
    Set<Kind> said = EnumSet.noneOf(Kind.class);
    for (int i = 0; i < 20_000; i++) {
      String text = i < TEXTS.size() ? TEXTS.get(i) : broken(random);
      List<TomlParseError> errors;
      try {
        errors = Toml.parse(text).errors();
      } catch (RuntimeException | AssertionError e) {
        continue; // The library checks itself in tests only; for the rest, see below.
      }
      for (TomlParseError error : errors) {
        Phrase phrase = SyntaxMessages.phrase(error.getMessage());
        said.add(phrase.kind());
        if (phrase.kind() == Kind.NOT_TOML) {
          unknown.add(error.getMessage());
        }
      }
    }
    assertEquals(Set.of(), unknown);
    assertTrue(said.size() > 15, said.toString());
  }

  private static String broken(Random random) {
    StringBuilder text = new StringBuilder(TEXTS.get(random.nextInt(TEXTS.size())));
    for (int changes = 1 + random.nextInt(3); changes > 0 && !text.isEmpty(); changes--) {
      int at = random.nextInt(text.length());
      char sign = SIGNS.charAt(random.nextInt(SIGNS.length()));
      switch (random.nextInt(3)) {
        case 0 -> text.deleteCharAt(at);
        case 1 -> text.insert(at, sign);
        default -> text.setCharAt(at, sign);
      }
    }
    return text.toString();
  }

  /** The library throws at the last line but one; the error is in the second. */
  @Test
  void aTextOnWhichTheLibraryFailsHasTheErrorsBefore() {
    String text = "a = 1\ni = {a=,}\n[i.b]\nx = 1\n";
    assertThrows(NullPointerException.class, () -> Toml.parse(text));

    SyntaxError error = errors(text).getFirst();

    assertEquals("unexpected ',', expected a value", error.what().english());
    assertEquals(2, error.position().line());
  }

  private static List<SyntaxError> errors(String text) {
    return new TomljSyntax().parse(text).errors();
  }
}
