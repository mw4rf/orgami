package orgami.oracle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import orgami.oracle.LispReader.Symbol;

/**
 * The dump of Org's defaults can be read. Comparing it with orgami's built-in defaults comes with
 * those defaults.
 */
class OrgDefaultsTest {
  @Test
  void everyLineIsReadable() throws IOException {
    Map<String, Object> defaults = read();

    assertEquals(-77L, defaults.get("org-tags-column"));
    assertEquals("%-10s %s", defaults.get("org-property-format"));
    assertEquals(new Symbol("nil"), defaults.get("org-log-done"));
    assertEquals(
        List.of(List.of(new Symbol("sequence"), "TODO", "DONE")),
        defaults.get("org-todo-keywords"));
  }

  private static Map<String, Object> read() throws IOException {
    Map<String, Object> defaults = new HashMap<>();
    for (String line : Files.readAllLines(OracleFiles.directory().resolve("org-defaults.txt"))) {
      if (line.startsWith("#")) {
        continue;
      }
      int space = line.indexOf(' ');
      String variable = line.substring(0, space);
      Object previous = defaults.put(variable, LispReader.read(line.substring(space + 1)));
      assertNull(previous, variable + " appears twice");
    }
    assertFalse(defaults.isEmpty());
    return defaults;
  }
}
