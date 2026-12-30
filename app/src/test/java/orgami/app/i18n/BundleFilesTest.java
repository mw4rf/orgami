package orgami.app.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Looks at the files of the texts themselves. Once loaded, a key that is there twice is there once,
 * with its last text, so {@link MessagesTest} cannot see that a join of two branches left both.
 */
class BundleFilesTest {
  private static final Path FOLDER = Path.of("src", "main", "resources", "orgami", "app", "i18n");

  @ParameterizedTest
  @ValueSource(strings = {"messages_en.properties", "messages_fr.properties"})
  void noKeyIsThereTwice(String name) throws IOException {
    try (Reader file = Files.newBufferedReader(FOLDER.resolve(name))) {
      List<String> keys = keys(file);
      assertFalse(keys.isEmpty());
      assertEquals(List.of(), twice(keys), name);
    }
  }

  @Test
  void aKeyThatIsThereTwiceIsNamed() throws IOException {
    assertEquals(List.of("a.b"), twice(keys(new StringReader("a.b=1\nc=2\n# c=3\na.b = 4\n"))));
  }

  private static List<String> twice(List<String> keys) {
    return keys.stream()
        .distinct()
        .filter(key -> keys.indexOf(key) != keys.lastIndexOf(key))
        .toList();
  }

  /** Returns the key of each line, read as the application reads them. */
  private static List<String> keys(Reader file) throws IOException {
    List<String> keys = new ArrayList<>();
    new Properties() {
      private static final long serialVersionUID = 1L;

      @Override
      public synchronized Object put(Object key, Object value) {
        keys.add((String) key);
        return super.put(key, value);
      }
    }.load(file);
    return keys;
  }
}
