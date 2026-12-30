package orgami.engine.notes;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import orgami.engine.preferences.NotePreferences.SlugSeparator;

class NoteNamesTest {
  private static String title(String title, String stem, String next) {
    return NoteNames.title(title, stem, next, SlugSeparator.HYPHEN).orElse("-");
  }

  @Test
  void aNameThatCameFromTheTitleGivesAnother() {
    assertEquals("Red oaks", title("Tall trees", "tall-trees", "red-oaks"));
    assertEquals("red oaks", title("tall trees", "tall-trees-2", "red-oaks"));
    assertEquals("Red oaks", title("Tall trees", "20260102-tall-trees", "20260102-red-oaks"));
    assertEquals("\u00C9t\u00E9", title("Hiver", "hiver", "\u00E9t\u00E9"));
    assertEquals(
        Optional.of("Red oaks"),
        NoteNames.title("Tall trees", "tall_trees", "red_oaks", SlugSeparator.UNDERSCORE));
  }

  @Test
  void anotherNameGivesNone() {
    assertEquals("-", title("Tall trees", "garden", "red-oaks"));
    assertEquals("-", title("Tall trees", "my-tall-trees", "red-oaks"));
    assertEquals("-", title("Tall trees", "tall-trees", "-"));
  }
}
