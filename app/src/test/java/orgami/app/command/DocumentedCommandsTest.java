package orgami.app.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import orgami.app.i18n.Messages;
import orgami.app.platform.OperatingSystem;

/** The page for the user, {@code docs/keyboard.md}, has every command as it is in the code. */
class DocumentedCommandsTest {
  private static final Path PAGE = Path.of("../docs/keyboard.md");

  /** {@code | Title | `Cmd-N` | `name` |}, with {@code none} for no shortcut. */
  private static final Pattern ROW =
      Pattern.compile("\\| (.+) \\| (none|`[^`]+`) \\| `([a-z-]+)` \\|");

  /** {@code | Title | Windows, Linux: `F9` |}. */
  private static final Pattern ELSEWHERE =
      Pattern.compile("\\| (.+) \\| Windows, Linux: `([^`]+)` \\|");

  @Test
  void everyCommandIsThereWithItsTitleAndItsShortcut() throws IOException {
    Messages english = Messages.load(Messages.Language.ENGLISH);
    Map<String, String> expected = new TreeMap<>();
    for (CommandId id : CommandId.values()) {
      expected.put(
          id.action(),
          describe(english.text(id.messageKey()), id.defaultShortcut(OperatingSystem.MACOS)));
    }

    Map<String, String> documented = new TreeMap<>();
    for (String line : Files.readAllLines(PAGE)) {
      Matcher row = ROW.matcher(line);
      if (row.matches()) {
        String shortcut = row.group(2).equals("none") ? "" : row.group(2).replace("`", "");
        String text = describe(row.group(1), shortcut);
        documented.merge(row.group(3), text, (first, second) -> first + " and " + second);
      }
    }

    assertEquals(lines(expected), lines(documented));
  }

  /** The page has them once with {@code Cmd}, then those that are others on Windows and Linux. */
  @Test
  void theShortcutsThatAreOthersElsewhereAreThere() throws IOException {
    Messages english = Messages.load(Messages.Language.ENGLISH);
    Map<String, String> expected = new TreeMap<>();
    for (CommandId id : CommandId.values()) {
      String linux = id.defaultShortcut(OperatingSystem.LINUX);
      assertEquals(linux, id.defaultShortcut(OperatingSystem.WINDOWS));
      if (!linux.equals(id.defaultShortcut(OperatingSystem.MACOS))) {
        expected.put(english.text(id.messageKey()), linux.replace("Cmd-", "Ctrl-"));
      }
    }
    Map<String, String> documented = new TreeMap<>();
    for (String line : Files.readAllLines(PAGE)) {
      Matcher row = ELSEWHERE.matcher(line);
      if (row.matches()) {
        documented.put(row.group(1), row.group(2));
      }
    }
    assertEquals(lines(expected), lines(documented));
  }

  private static String describe(String title, String shortcut) {
    return title + ": " + (shortcut.isEmpty() ? "none" : shortcut);
  }

  /** One command on each line, so that a difference is easy to see. */
  private static String lines(Map<String, String> commands) {
    StringBuilder text = new StringBuilder();
    commands.forEach((name, about) -> text.append(name).append(" = ").append(about).append('\n'));
    return text.toString();
  }
}
