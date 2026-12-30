package orgami.engine.index;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class WrittenPathTest {
  @Test
  void thePathsOfWindowsHaveSlashes() {
    assertEquals("C:/org/a.org", WrittenPath.withSlashes("C:\\org\\a.org", "\\"));
    assertEquals("//host/share/a.org", WrittenPath.withSlashes("\\\\host\\share\\a.org", "\\"));
  }

  @Test
  void aBackslashInANameStaysElsewhere() {
    assertEquals("a\\b.org", WrittenPath.withSlashes("a\\b.org", "/"));
  }

  @Test
  void theSystemOfThePathDecides() {
    assertEquals("sub/a.org", WrittenPath.of(Path.of("sub", "a.org")));
  }
}
