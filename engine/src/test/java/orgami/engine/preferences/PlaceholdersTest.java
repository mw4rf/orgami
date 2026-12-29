package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PlaceholdersTest {
  private static final LocalDate DAY = LocalDate.of(987, 6, 5);

  private static String fill(String text) {
    return Placeholders.fill(text, DAY, Optional.of("a {dd} }} $1 \\"));
  }

  @Test
  void whatIsFilled() {
    assertEquals("0987-06-05", fill("{yyyy}-{MM}-{dd}"));
    assertEquals("<a {dd} }} $1 \\>", fill("<{title}>"), "what is put in is not read again");
    assertEquals("{dd} {05} {{ } { {} {3} {a b}", fill("{{dd}} {{{dd}}} {{{{ } { {} {3} {a b}"));
    assertEquals("\\usepackage{geometry}", fill("\\usepackage{{geometry}}"));
  }

  @Test
  void theWordsInBraces() {
    assertEquals(
        List.of("a", "title"), Placeholders.in("{a} {{b}} {c d} {{{title}}} {3} {").toList());
  }

  @Test
  void othersAreADefectHere() {
    assertThrows(IllegalArgumentException.class, () -> fill("{x}"));
    assertThrows(
        IllegalArgumentException.class, () -> Placeholders.fill("{title}", DAY, Optional.empty()));
  }
}
