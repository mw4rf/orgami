package orgami.engine.editing.lists;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import orgami.engine.editing.lists.ListCommands.Direction;
import orgami.engine.operations.ToggleCheckbox.Change;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;

/** What the tests of the commands share. */
final class ListEditing {
  /** Every command, by name. */
  static final Map<String, Function<ListInput, ListResult>> COMMANDS = commands();

  private ListEditing() {}

  private static Map<String, Function<ListInput, ListResult>> commands() {
    Map<String, Function<ListInput, ListResult>> commands = new LinkedHashMap<>();
    commands.put("continue", ListCommands::continueList);
    commands.put("insert", input -> ListCommands.insertItem(input, false));
    commands.put("insert box", input -> ListCommands.insertItem(input, true));
    commands.put("indent", ListCommands::indentItem);
    commands.put("outdent", ListCommands::outdentItem);
    commands.put("indent tree", ListCommands::indentItemTree);
    commands.put("outdent tree", ListCommands::outdentItemTree);
    commands.put("up", ListCommands::moveItemUp);
    commands.put("down", ListCommands::moveItemDown);
    commands.put("repair", ListCommands::repair);
    commands.put("cycle", input -> ListCommands.cycleBullet(input, Direction.NEXT));
    commands.put("cycle back", input -> ListCommands.cycleBullet(input, Direction.PREVIOUS));
    commands.put("toggle", input -> ListCommands.toggleCheckbox(input, Change.TOGGLE));
    commands.put("presence", input -> ListCommands.toggleCheckbox(input, Change.PRESENCE));
    commands.put("partial", input -> ListCommands.toggleCheckbox(input, Change.PARTIAL));
    return commands;
  }

  static ListInput input(String text, int caret, Preferences preferences) {
    return new ListInput(
        text,
        caret,
        new SettingsReader(preferences).read(Path.of("list.org"), SourceText.of(text)).settings(),
        preferences);
  }

  /** Returns an input whose caret is a bar in the text, under the defaults. */
  static ListInput input(String marked) {
    int caret = marked.indexOf('|');
    return input(
        marked.substring(0, caret) + marked.substring(caret + 1), caret, Preferences.DEFAULTS);
  }

  /** Returns the text after a result; it checks that the edits are in order and in the text. */
  static String after(ListInput input, ListResult result) {
    if (!(result instanceof ListResult.Edits(var edits, int caret))) {
      return input.text();
    }
    StringBuilder text = new StringBuilder();
    int at = 0;
    for (TextEdit edit : edits) {
      assertTrue(edit.start() >= at && edit.end() <= input.text().length(), "place of an edit");
      assertTrue(at == 0 || edit.start() > at, "edits that touch");
      text.append(input.text(), at, edit.start()).append(edit.replacement());
      at = edit.end();
    }
    text.append(input.text().substring(at));
    assertTrue(caret <= text.length(), "caret after the text");
    return text.toString();
  }

  static int caret(ListInput input, ListResult result) {
    return result instanceof ListResult.Edits edits ? edits.caret() : input.caret();
  }

  static String marked(String text, int caret) {
    return text.substring(0, caret) + "|" + text.substring(caret);
  }

  /** Runs a command; both texts have a bar for the caret. */
  static void check(String command, String marked, String expected) {
    ListInput input = input(marked);
    ListResult result = COMMANDS.get(command).apply(input);
    assertEquals(expected, marked(after(input, result), caret(input, result)));
  }
}
