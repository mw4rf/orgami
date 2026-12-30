package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.PortableName.Problem;
import orgami.store.PortableName.Reason;

/** The rule is the same on every system. */
class PortableNameTest {
  private static Optional<Problem> wrong(Reason reason, String what) {
    return Optional.of(new Problem(reason, what));
  }

  @ParameterizedTest
  @ValueSource(strings = {"<", ">", ":", "\"", "/", "\\", "|", "?", "*"})
  void theCharacterIsNamed(String character) {
    assertEquals(
        wrong(Reason.CHARACTER, character), PortableName.problem("a" + character + "b.org"));
  }

  @Test
  void everyReservedWordIsNamed() {
    for (String word : List.of("CON", "Prn", "aux", "NUL", "COM1", "com9", "Lpt1", "LPT9")) {
      for (String end : List.of("", ".org", ".tar.org", " .org")) {
        assertEquals(wrong(Reason.RESERVED, word), PortableName.problem(word + end), word + end);
      }
    }
  }

  @Test
  void theOtherReasons() {
    for (char c : new char[] {0, '\t', '\n', 0x1f, 0x7f}) {
      assertEquals(wrong(Reason.CONTROL_CHARACTER, ""), PortableName.problem("a" + c + "b"));
    }
    assertEquals(wrong(Reason.END, ""), PortableName.problem("a."));
    assertEquals(wrong(Reason.END, ""), PortableName.problem("a.org "));
  }

  /** Linux counts bytes: an accented letter has two. */
  @Test
  void theLengthIsThatOfTheBytes() {
    assertEquals(Optional.empty(), PortableName.problem("a".repeat(251) + ".org"));
    assertEquals(wrong(Reason.TOO_LONG, ""), PortableName.problem("a".repeat(252) + ".org"));
    assertEquals(Optional.empty(), PortableName.problem("\u00e9".repeat(125) + ".org"));
    assertEquals(wrong(Reason.TOO_LONG, ""), PortableName.problem("\u00e9".repeat(126) + ".org"));
  }

  @ParameterizedTest
  @CsvSource({
    "con.org, con_.org",
    "AUX, AUX_",
    "com1.2026.org, com1_.2026.org",
    "console.org, console.org",
    "2026-con.org, 2026-con.org",
    "con_.org, con_.org"
  })
  void aReservedWordGetsTheSameEndEachTime(String name, String expected) {
    assertEquals(expected, PortableName.withoutDevice(name));
    assertEquals(Optional.empty(), PortableName.problem(expected));
  }

  @Test
  void namesThatOnlyCaseOrAccentsTellApartAreAlike() {
    Path folder = Path.of("some");
    assertTrue(PortableName.alike(folder.resolve("Ash.org"), folder.resolve("ash.org")));
    assertTrue(PortableName.alike(folder.resolve("\u00e9"), folder.resolve("e\u0301")));
    assertFalse(PortableName.alike(folder.resolve("ash.org"), folder.resolve("elm.org")));
    assertFalse(PortableName.alike(folder.resolve("a"), Path.of("other", "a")));
  }

  @Test
  void aProblemDoesNotShowTheNameToALog() {
    assertFalse(new Problem(Reason.RESERVED, "Aux").toString().contains("Aux"));
  }
}
