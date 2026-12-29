package orgami.engine.editing.tables;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A case {@code edit-table-*} of the oracle: a text before and after a command of Emacs, each with
 * {@link #CARET} where the cursor is.
 *
 * @param fails whether Emacs ended with a message
 */
record TableCase(String name, TableCommand command, String before, String after, boolean fails) {
  static final String CARET = "<!>";

  private static final String PREFIX = "edit-table-";
  private static final Pattern CALL = Pattern.compile("\\(quote (org-[a-z-]+)\\)");

  /** The commands of the cases, with the keys of Org that call them in a table. */
  private static final Map<String, TableCommand> COMMANDS =
      Map.ofEntries(
          Map.entry("org-table-align", TableCommand.ALIGN),
          Map.entry("org-table-next-field", TableCommand.NEXT_CELL),
          Map.entry("org-cycle", TableCommand.NEXT_CELL),
          Map.entry("org-table-previous-field", TableCommand.PREVIOUS_CELL),
          Map.entry("org-table-next-row", TableCommand.NEXT_ROW),
          Map.entry("org-return", TableCommand.NEXT_ROW),
          Map.entry("org-table-insert-row", TableCommand.INSERT_ROW),
          Map.entry("org-table-kill-row", TableCommand.DELETE_ROW),
          Map.entry("org-table-move-row-up", TableCommand.MOVE_ROW_UP),
          Map.entry("org-table-move-row-down", TableCommand.MOVE_ROW_DOWN),
          Map.entry("org-table-insert-hline", TableCommand.INSERT_RULE),
          Map.entry("org-ctrl-c-minus", TableCommand.INSERT_RULE),
          Map.entry("org-table-hline-and-move", TableCommand.INSERT_RULE_AND_MOVE),
          Map.entry("org-ctrl-c-ret", TableCommand.INSERT_RULE_AND_MOVE),
          Map.entry("org-table-insert-column", TableCommand.INSERT_COLUMN),
          Map.entry("org-table-delete-column", TableCommand.DELETE_COLUMN),
          Map.entry("org-table-move-column-left", TableCommand.MOVE_COLUMN_LEFT),
          Map.entry("org-table-move-column-right", TableCommand.MOVE_COLUMN_RIGHT));

  static List<TableCase> all() {
    Path cases = Path.of(System.getProperty("orgami.oracle.directory")).resolve("cases");
    try (var directories = Files.list(cases)) {
      return directories
          .filter(directory -> directory.getFileName().toString().startsWith(PREFIX))
          .sorted()
          .map(TableCase::read)
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static TableCase read(Path directory) {
    try {
      String form = Files.readString(directory.resolve("case.el"));
      Matcher call = CALL.matcher(form);
      if (!call.find()) {
        throw new AssertionError(directory.getFileName() + ": no command");
      }
      return new TableCase(
          directory.getFileName().toString().substring(PREFIX.length()),
          COMMANDS.get(call.group(1)),
          Files.readString(directory.resolve("input.org")),
          Files.readString(directory.resolve("expected.org")),
          form.contains("user-error"));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public String toString() {
    return name;
  }
}
