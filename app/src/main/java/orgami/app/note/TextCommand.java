package orgami.app.note;

import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import orgami.engine.editing.lists.ListCommands;
import orgami.engine.editing.lists.ListCommands.Direction;
import orgami.engine.editing.lists.ListInput;
import orgami.engine.editing.lists.ListResult;
import orgami.engine.editing.structure.EditResult;
import orgami.engine.editing.structure.EditorText;
import orgami.engine.editing.structure.Selection;
import orgami.engine.editing.structure.StructureCommands;
import orgami.engine.editing.tables.TableCommand;
import orgami.engine.editing.tables.TableRefusal;
import orgami.engine.operations.ToggleCheckbox.Change;

/**
 * What a key or a menu item does in the text, where nothing has to be asked: for each, the commands
 * of the engine to try, one after the other until one applies.
 */
public enum TextCommand {
  // Keys that do something else where these do not apply

  /** Enter: the row below, or the next item of a list. */
  CONTINUE(input ->
      input
          .table(TableCommand.NEXT_ROW)
          .or(() ->
              onlyIf(
                  input.preferences().editor().continueLists(),
                  () -> input.list(ListCommands::continueList)))),
  /** Tab: the next cell, or the item goes to the right with its children. */
  FORWARD(input ->
      input
          .atCaret()
          .table(TableCommand.NEXT_CELL)
          .or(() -> byTab(input, ListCommands::indentItemTree))),
  /** Shift-Tab: the reverse. */
  BACK(input ->
      input
          .atCaret()
          .table(TableCommand.PREVIOUS_CELL)
          .or(() -> byTab(input, ListCommands::outdentItemTree))),
  NEXT_CELL(input -> input.atCaret().table(TableCommand.NEXT_CELL)),
  PREVIOUS_CELL(input -> input.atCaret().table(TableCommand.PREVIOUS_CELL)),
  /** {@code M-RET} in a list. */
  NEW_ITEM(input -> input.list(list -> ListCommands.insertItem(list, false))),
  /** {@code M-S-RET} in a list. */
  NEW_CHECKBOX(input -> input.list(list -> ListCommands.insertItem(list, true))),
  /** {@code M-left}. */
  LEFT(input ->
      input
          .table(TableCommand.MOVE_COLUMN_LEFT)
          .or(() -> input.structure(StructureCommands::promote))
          .or(() -> input.list(ListCommands::outdentItem))),
  /** {@code M-right}. */
  RIGHT(input ->
      input
          .table(TableCommand.MOVE_COLUMN_RIGHT)
          .or(() -> input.structure(StructureCommands::demote))
          .or(() -> input.list(ListCommands::indentItem))),
  /** {@code M-up}. */
  UP(input ->
      input
          .table(TableCommand.MOVE_ROW_UP)
          .or(() -> input.list(ListCommands::moveItemUp))
          .or(() -> input.structure(StructureCommands::moveUp))),
  /** {@code M-down}. */
  DOWN(input ->
      input
          .table(TableCommand.MOVE_ROW_DOWN)
          .or(() -> input.list(ListCommands::moveItemDown))
          .or(() -> input.structure(StructureCommands::moveDown))),
  /** {@code M-S-left}. */
  FAR_LEFT(input ->
      input
          .table(TableCommand.DELETE_COLUMN)
          .or(() -> subtree(input, StructureCommands::promoteSubtree))
          .or(() -> input.list(ListCommands::outdentItemTree))),
  /** {@code M-S-right}. */
  FAR_RIGHT(input ->
      input
          .table(TableCommand.INSERT_COLUMN)
          .or(() -> subtree(input, StructureCommands::demoteSubtree))
          .or(() -> input.list(ListCommands::indentItemTree))),
  /** {@code M-S-up}. */
  FAR_UP(input -> input.table(TableCommand.DELETE_ROW)),
  /** {@code M-S-down}. */
  FAR_DOWN(input -> input.table(TableCommand.INSERT_ROW)),

  // Keys and menu items with one meaning

  TOGGLE_CHECKBOX(
      input -> input.atCaret().list(list -> ListCommands.toggleCheckbox(list, Change.TOGGLE))),
  TOGGLE_HEADING(input -> input.structure(StructureCommands::toggleHeading)),
  /** The first half of a new task: a headline of the line of the caret, a blank one too. */
  MAKE_HEADING(input -> input.atCaret().heading()),
  /** {@code C-c -} on text, and the reverse. */
  TOGGLE_ITEM(input -> input.atCaret().list(ItemToggle::of)),
  /** An item with a box, whatever the line was; where it has a box, that is checked or emptied. */
  MAKE_CHECKBOX(input -> input.atCaret().list(ItemToggle::box)),
  INSERT_PROPERTY_DRAWER(input -> input.structure(StructureCommands::insertPropertyDrawer)),
  INSERT_ROW(input -> input.atCaret().table(TableCommand.INSERT_ROW)),
  DELETE_ROW(input -> input.atCaret().table(TableCommand.DELETE_ROW)),
  INSERT_COLUMN(input -> input.atCaret().table(TableCommand.INSERT_COLUMN)),
  DELETE_COLUMN(input -> input.atCaret().table(TableCommand.DELETE_COLUMN)),
  INSERT_RULE(input -> input.atCaret().table(TableCommand.INSERT_RULE)),
  /** {@code C-c RET}. */
  INSERT_RULE_AND_MOVE(input -> input.atCaret().table(TableCommand.INSERT_RULE_AND_MOVE)),
  /** {@code C-c -}: a rule in a table, the next bullet in a list. */
  RULE_OR_BULLET(input ->
      INSERT_RULE
          .on(input)
          .or(() -> input.atCaret().list(list -> ListCommands.cycleBullet(list, Direction.NEXT)))),
  /**
   * {@code C-c C-c}, for what orgami has of it: a table is aligned, a box checked. On a headline,
   * Org has the key for the tags.
   */
  ALIGN_OR_CHECK(input ->
      input
          .atCaret()
          .table(TableCommand.ALIGN)
          .or(() ->
              isOnHeadline(input.text(), input.selection().caret())
                  ? new Answer.NothingToDo()
                  : TOGGLE_CHECKBOX.on(input))),
  /** {@code < <} in Vim: the headline alone, or the item with its children. */
  SHIFT_LEFT(input ->
      input
          .atCaret()
          .structure(StructureCommands::promote)
          .or(() -> input.atCaret().list(ListCommands::outdentItemTree))),
  /** {@code > >} in Vim. */
  SHIFT_RIGHT(input ->
      input
          .atCaret()
          .structure(StructureCommands::demote)
          .or(() -> input.atCaret().list(ListCommands::indentItemTree)));

  private final Function<CommandInput, Answer> command;

  TextCommand(Function<CommandInput, Answer> command) {
    this.command = command;
  }

  Answer on(CommandInput input) {
    return command.apply(input);
  }

  /** Moves an item, if the preferences let Tab do it. In a table Tab always goes on. */
  private static Answer byTab(CommandInput input, Function<ListInput, ListResult> command) {
    return onlyIf(input.preferences().editor().tabIndentsLists(), () -> input.list(command));
  }

  private static Answer onlyIf(boolean wanted, Supplier<Answer> command) {
    return wanted ? command.get() : new Answer.NothingToDo();
  }

  /** The key of what the user is told of a refusal in a table, such as {@code editor.table…}. */
  static String message(TableRefusal reason) {
    return "editor.table." + reason.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** Moves a headline with what is below it. Elsewhere, these keys leave its entry alone. */
  private static Answer subtree(
      CommandInput input, BiFunction<EditorText, Selection, EditResult> command) {
    Selection selection = input.selection();
    int start = Math.min(selection.anchor(), selection.caret());
    return isOnHeadline(input.text(), selection.caret()) || isOnHeadline(input.text(), start)
        ? input.structure(command)
        : new Answer.NothingToDo();
  }

  private static boolean isOnHeadline(String text, int offset) {
    int start = text.lastIndexOf('\n', offset - 1) + 1;
    int at = start;
    while (at < text.length() && text.charAt(at) == '*') {
      at++;
    }
    return at > start && at < text.length() && text.charAt(at) == ' ';
  }
}
