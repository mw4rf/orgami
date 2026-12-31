package orgami.engine.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The reference of the keys for the user, {@code docs/configuration.md}, names the keys that {@link
 * PreferencesDecoder} reads and no other.
 *
 * <p>The decoder is asked, not described here: it reports each key that it does not know. The keys
 * to ask about are the words between quotes in its source, in each table that the reference has.
 */
class DocumentedPreferencesTest {
  private static final Path ROOT = Path.of(System.getProperty("orgami.repository.directory"));
  private static final Path DOCUMENTATION = ROOT.resolve("docs");
  private static final Path DECODER =
      ROOT.resolve("engine/src/main/java/orgami/engine/preferences/PreferencesDecoder.java");

  /** A row of a table: {@code | `workspace.area[].name` | …}. */
  private static final Pattern ROW = Pattern.compile("\\| `([^`]+)` \\|.*");

  /** A row whose key is not in an array, with its default. */
  private static final Pattern DEFAULT =
      Pattern.compile("\\| `([a-z_.]+)` \\| (?:[^|]*[ ,])?`([^`|]+)` \\|.*");

  /** A row whose key is not in an array and has no default: what applies without it is said. */
  private static final Pattern ABSENT = Pattern.compile("\\| `([a-z_.]+)` \\| [^|]*, absent \\|.*");

  private static final Pattern LITERAL = Pattern.compile("\"([a-z][a-z_]*)\"");
  private static final Pattern EXAMPLE = Pattern.compile("(?ms)^```toml\\n(.*?)^```$");
  private static final String UNKNOWN = "unknown key, ignored";

  @Test
  void everyDocumentedKeyIsRead() throws IOException {
    List<String> unread =
        documented().stream()
            .filter(key -> {
              int last = key.lastIndexOf('.');
              return !unknown(table(key.substring(0, last)) + line(key.substring(last + 1)))
                  .isEmpty();
            })
            .toList();

    assertEquals(List.of(), unread, "in docs/configuration.md, but not read");
  }

  @Test
  void everyKeyThatIsReadIsDocumented() throws IOException {
    Set<String> documented = documented();
    Set<String> words =
        LITERAL
            .matcher(Files.readString(DECODER))
            .results()
            .map(match -> match.group(1))
            .collect(Collectors.toCollection(TreeSet::new));
    Set<String> missing = new TreeSet<>();
    for (String table : tables(documented)) {
      Set<String> read = new TreeSet<>(words);
      read.removeAll(
          unknown(
              table(table)
                  + words.stream()
                      .map(DocumentedPreferencesTest::line)
                      .collect(Collectors.joining())));
      for (String key : read) {
        String path = table.isEmpty() ? key : table + "." + key;
        if (documented.stream().noneMatch(known -> isAtOrBelow(known, path))
            && !isTableWithoutKey(path, words)) {
          missing.add(path);
        }
      }
    }

    assertEquals(Set.of(), missing, "read, but not in docs/configuration.md");
  }

  /**
   * Whether a table is read, but none of its keys yet: there is nothing to document. With its first
   * key it is documented like any other.
   */
  private static boolean isTableWithoutKey(String path, Set<String> words) {
    String lines =
        words.stream().map(DocumentedPreferencesTest::line).collect(Collectors.joining());
    return unknown(table(path) + lines).equals(words);
  }

  /** The default is the last code of the second column, written as in the file. */
  @Test
  void everyDocumentedDefaultIsTheDefault() throws IOException {
    int defaults = 0;
    for (String line : Files.readAllLines(DOCUMENTATION.resolve("configuration.md"))) {
      Matcher row = DEFAULT.matcher(line);
      if (row.matches() && documented().contains(row.group(1))) {
        PreferencesResult read =
            new PreferencesReader().read(row.group(1) + " = " + row.group(2) + "\n");
        assertEquals(Preferences.DEFAULTS, read.preferences(), row.group(1));
        assertEquals(List.of(), read.problems(), row.group(1));
        defaults++;
      } else if (ABSENT.matcher(line).matches()) {
        defaults++;
      }
    }

    long single = documented().stream().filter(key -> !key.matches(".*[\\[<].*")).count();
    assertEquals(single, defaults, "keys outside arrays, each with its default");
  }

  /** Without this, a table that is no longer recognised would leave the other tests green. */
  @Test
  void theTablesOfTheReferenceAreFound() throws IOException {
    Set<String> tables = tables(documented());

    assertTrue(
        tables.containsAll(
            List.of("", "workspace.area[]", "todo.keyword.<WORD>", "view[].block[]", "ui")));
    assertTrue(tables.contains("capture.template[].target"));
    assertFalse(tables.contains("shortcuts"), "its keys are names that the user chooses");
  }

  @ParameterizedTest
  @ValueSource(strings = {"configuration.md", "emacs.md", "git-and-export.md", "keyboard.md"})
  void everyExampleIsValid(String page) throws IOException {
    List<String> examples = examples(page);

    assertFalse(examples.isEmpty());
    for (String example : examples) {
      assertEquals(List.of(), new PreferencesReader().read(example).problems(), example);
    }
  }

  /** Its examples are the parts of one file. */
  @Test
  void theWorkedExampleIsValid() throws IOException {
    String file = String.join("\n", examples("adapting.md"));

    assertEquals(List.of(), new PreferencesReader().read(file).problems());
  }

  private static List<String> examples(String page) throws IOException {
    return EXAMPLE
        .matcher(Files.readString(DOCUMENTATION.resolve(page)))
        .results()
        .map(match -> match.group(1))
        .toList();
  }

  /** The keys in the first column of the tables whose first column is named "Key". */
  private static Set<String> documented() throws IOException {
    Set<String> keys = new TreeSet<>();
    boolean inTable = false;
    for (String line : Files.readAllLines(DOCUMENTATION.resolve("configuration.md"))) {
      inTable = line.startsWith("| Key |") || inTable && line.startsWith("|");
      Matcher row = ROW.matcher(line);
      if (inTable && row.matches()) {
        assertTrue(keys.add(row.group(1)), () -> "twice: " + row.group(1));
      }
    }
    return keys;
  }

  /** The tables with keys that the decoder names; "" is the file itself. */
  private static Set<String> tables(Set<String> keys) {
    Set<String> tables = new TreeSet<>(Set.of(""));
    for (String key : keys) {
      String below = key;
      while (below.contains(".")) {
        String name = below.substring(below.lastIndexOf('.') + 1);
        below = below.substring(0, below.lastIndexOf('.'));
        if (!name.startsWith("<")) {
          tables.add(below);
        }
      }
    }
    return tables;
  }

  private static boolean isAtOrBelow(String key, String path) {
    return key.equals(path) || key.startsWith(path + ".") || key.startsWith(path + "[].");
  }

  /** The headers that lead to a table: {@code a[].b} gives {@code [[a]]} and {@code [a.b]}. */
  private static String table(String path) {
    if (path.isEmpty()) {
      return "";
    }
    StringBuilder text = new StringBuilder();
    List<String> steps = new ArrayList<>();
    String[] parts = path.split("\\.");
    for (int i = 0; i < parts.length; i++) {
      boolean several = parts[i].endsWith("[]");
      steps.add(name(parts[i].replace("[]", "")));
      String header = String.join(".", steps);
      if (several) {
        text.append("[[").append(header).append("]]\n");
      } else if (i == parts.length - 1) {
        text.append('[').append(header).append("]\n");
      }
    }
    return text.toString();
  }

  /** A key with a value that is wrong for most: only whether the key is known matters. */
  private static String line(String key) {
    return name(key) + " = 0\n";
  }

  private static String name(String key) {
    return key.startsWith("<") ? "EXAMPLE" : key;
  }

  /** The last step of each key that the decoder does not know. */
  private static Set<String> unknown(String text) {
    return new PreferencesReader()
        .read(text).problems().stream()
            .peek(problem -> assertFalse(problem.path().isEmpty(), problem.message() + "\n" + text))
            .filter(problem -> problem.message().equals(UNKNOWN))
            .map(problem -> problem.path().substring(problem.path().lastIndexOf('.') + 1))
            .collect(Collectors.toSet());
  }
}
