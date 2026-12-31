package orgami.app.views.preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;

/**
 * The tables of {@code docs/configuration.md} from a variable of Org or Emacs to the key that
 * stands for it say what the catalogue says, and nothing else.
 */
class DocumentedOrgVariablesTest {
  private static final Path PAGE = Path.of("..", "docs", "configuration.md");
  private static final String SECTION = "\n## The Org variables they stand for\n";
  private static final Pattern CODE = Pattern.compile("`([^`]+)`");
  private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9-]*[a-z0-9]");

  /**
   * A row of a table.
   *
   * @param keys a key, or a table that stands for all of its keys
   */
  private record Row(Set<String> variables, Set<String> keys) {
    boolean has(String key) {
      return keys.stream().anyMatch(one -> key.equals(one) || key.startsWith(one + "."));
    }
  }

  private static List<Row> rows() throws IOException {
    String page = Files.readString(PAGE);
    int start = page.indexOf(SECTION) + SECTION.length();
    List<Row> rows = new ArrayList<>();
    for (String line : page.substring(start, page.indexOf("\n## ", start)).lines().toList()) {
      if (line.startsWith("| `")) {
        String[] cells = line.split("\\|");
        rows.add(new Row(codes(cells[1]), codes(cells[2])));
      }
    }
    return rows;
  }

  private static Set<String> codes(String cell) {
    return CODE.matcher(cell)
        .results()
        .map((MatchResult code) -> code.group(1))
        .collect(Collectors.toCollection(TreeSet::new));
  }

  private static List<Setting> settings() {
    return Catalog.settings(new Host(Place.MENU_BAR, OperatingSystem.MACOS));
  }

  /** {@code todo.keyword.<name>.key} is {@code todo.keyword.key} there. */
  private static String plain(Setting setting) {
    return setting.key().replace("[]", "").replace(".<name>", "");
  }

  @Test
  void everyVariableOfTheWindowIsThereWithItsKey() throws IOException {
    List<Row> rows = rows();
    Set<String> missing = new TreeSet<>();
    for (Setting setting : settings()) {
      for (String variable : setting.org()) {
        if (rows.stream()
            .noneMatch(row -> row.variables().contains(variable) && row.has(plain(setting)))) {
          missing.add(variable + ": " + setting.key());
        }
      }
    }
    assertEquals(Set.of(), missing, "in the window, but not in docs/configuration.md");
  }

  @Test
  void everyVariableThereIsInTheWindow() throws IOException {
    Set<String> known =
        settings().stream()
            .flatMap(setting -> setting.org().stream())
            .collect(Collectors.toCollection(TreeSet::new));
    Set<String> unknown = new TreeSet<>();
    for (Row row : rows()) {
      row.variables().stream()
          .filter(name -> NAME.matcher(name).matches() && !known.contains(name))
          .forEach(unknown::add);
    }
    assertEquals(Set.of(), unknown, "in docs/configuration.md, but not in the window");
  }
}
