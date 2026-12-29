package orgami.engine.editing.lists;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static orgami.engine.editing.lists.ListEditing.after;
import static orgami.engine.editing.lists.ListEditing.caret;
import static orgami.engine.editing.lists.ListEditing.marked;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.editing.lists.ListCommands.Direction;
import orgami.engine.editing.lists.ListRefusal.ByCommand;
import orgami.engine.editing.lists.ListRefusal.ByOperation;
import orgami.engine.operations.ListEditorCase;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.ToggleCheckbox.Change;

/** The commands do what Emacs did in the oracle cases {@code edit-list-*}, the caret included. */
class ListCasesTest {
  private static final List<ListEditorCase> CASES = ListEditorCase.all();

  /** What orgami refuses: where Emacs fails, and where it breaks the text. */
  private static final Map<String, ListRefusal> REFUSED =
      Map.ofEntries(
          Map.entry("indent-first", ByCommand.FIRST_ITEM_INDENTED),
          Map.entry("indent-first-child", ByCommand.FIRST_ITEM_INDENTED),
          Map.entry("indent-tree-first-child", ByCommand.FIRST_ITEM_INDENTED),
          Map.entry("outdent-tree-top-margin", ByCommand.LIST_AT_MARGIN),
          Map.entry("outdent-tree-top-margin-odd", ByCommand.LIST_AT_MARGIN),
          Map.entry("outdent-top", ByCommand.TOP_ITEM_OUTDENTED),
          Map.entry("outdent-tree-top-level", ByCommand.TOP_ITEM_OUTDENTED),
          Map.entry("outdent-children", ByCommand.CHILDREN_LEFT_BEHIND),
          Map.entry("move-down-last", ByCommand.NO_ITEM_BELOW),
          Map.entry("move-up-first", ByCommand.NO_ITEM_ABOVE),
          Map.entry("move-up-first-child", ByCommand.NO_ITEM_ABOVE),
          Map.entry("toggle-ordered", new ByOperation(Refusal.EARLIER_BOX_UNCHECKED)),
          // Emacs writes these.
          Map.entry("insert-drawer-end", new ByOperation(Refusal.UNUSUAL_LIST)),
          Map.entry("insert-drawer-end-last", new ByOperation(Refusal.UNUSUAL_LIST)),
          Map.entry("insert-box-children-shift", ByCommand.CHILDREN_MISPLACED),
          Map.entry("outdent-tree-stars", ByCommand.TEXT_READ_DIFFERENTLY));

  private static final Set<String> WRITTEN_BY_EMACS =
      Set.of(
          "insert-box-children-shift",
          "insert-drawer-end",
          "insert-drawer-end-last",
          "outdent-tree-stars");

  /**
   * Where the operation F18 does not write what Emacs does: it leaves the text after the children
   * where it is. The command is that operation.
   */
  private static final Map<String, String> AS_THE_OPERATION =
      Map.of("toggle-text-after", "* Walk\n- [X] O|ne\n     - Child\n   after\n");

  /** Forms of a case that must not change what a command does. */
  private enum Form {
    AS_RECORDED,
    CARRIAGE_RETURNS,
    /** The text of the section alone, as the editor of an entry has it. */
    WITHOUT_HEADLINE
  }

  private record Run(ListEditorCase one, Form form) {}

  static Stream<Run> runs() {
    return CASES.stream()
        .filter(one -> !one.command().equals("org-return"))
        .flatMap(one -> Stream.of(Form.values()).map(form -> new Run(one, form)))
        .filter(run ->
            run.form() != Form.WITHOUT_HEADLINE
                || run.one().input().startsWith("* Walk\n")
                    // A drawer without its headline sets no property.
                    && !name(run.one()).equals("toggle-ordered"));
  }

  @ParameterizedTest
  @MethodSource("runs")
  void doesWhatEmacsDoes(Run run) {
    ListEditorCase one = run.one();
    ListInput input = input(run);
    ListResult result = run(one, input);
    ListRefusal refusal = REFUSED.get(name(one));
    if (refusal != null) {
      assertEquals(new ListResult.Refused(refusal), result);
      return;
    }
    UnaryOperator<String> form = form(run.form());
    int headline = run.form() == Form.WITHOUT_HEADLINE ? "* Walk\n".length() : 0;
    String emacs = marked(asInBuffer(one), one.expectedCaret());
    String expected =
        form.apply(AS_THE_OPERATION.getOrDefault(name(one), emacs).substring(headline));
    assertEquals(expected, marked(after(input, result), caret(input, result)));
  }

  /** Emacs adds a final newline when it saves a text without one; the command does not. */
  private static String asInBuffer(ListEditorCase one) {
    String saved = one.expected();
    return one.input().endsWith("\n") ? saved : saved.substring(0, saved.length() - 1);
  }

  private static ListInput input(Run run) {
    ListEditorCase one = run.one();
    int headline = run.form() == Form.WITHOUT_HEADLINE ? "* Walk\n".length() : 0;
    String marked = form(run.form()).apply(marked(one.input(), one.caret()).substring(headline));
    int caret = marked.indexOf('|');
    return ListEditing.input(
        marked.substring(0, caret) + marked.substring(caret + 1), caret, one.preferences());
  }

  private static UnaryOperator<String> form(Form form) {
    return form == Form.CARRIAGE_RETURNS
        ? text -> text.replace("\n", "\r\n")
        : UnaryOperator.identity();
  }

  private static String name(ListEditorCase one) {
    return one.name().substring("edit-list-".length());
  }

  private static ListResult run(ListEditorCase one, ListInput input) {
    return switch (one.command()) {
      // Where Emacs fails after it has written, the case catches the error of M-RET.
      case "org-meta-return", "eval-expression" -> ListCommands.insertItem(input, false);
      case "org-insert-todo-heading" -> ListCommands.insertItem(input, true);
      case "org-indent-item" -> ListCommands.indentItem(input);
      case "org-outdent-item" -> ListCommands.outdentItem(input);
      case "org-indent-item-tree" -> ListCommands.indentItemTree(input);
      case "org-outdent-item-tree" -> ListCommands.outdentItemTree(input);
      case "org-move-item-up" -> ListCommands.moveItemUp(input);
      case "org-move-item-down" -> ListCommands.moveItemDown(input);
      case "org-list-repair" -> ListCommands.repair(input);
      case "org-cycle-list-bullet" ->
          ListCommands.cycleBullet(input, one.arguments() ? Direction.PREVIOUS : Direction.NEXT);
      case "org-toggle-checkbox" -> ListCommands.toggleCheckbox(input, change(one.prefix()));
      default -> throw new IllegalArgumentException(one.command());
    };
  }

  private static Change change(long prefix) {
    return prefix == 0 ? Change.TOGGLE : prefix == 4 ? Change.PRESENCE : Change.PARTIAL;
  }

  /** Every error of Emacs is a refusal here, and nothing else is but what this test names. */
  @Test
  void refusalsAreErrorsOfEmacs() {
    assertEquals(
        REFUSED.keySet().stream()
            .filter(name -> !WRITTEN_BY_EMACS.contains(name))
            .sorted()
            .toList(),
        CASES.stream()
            .filter(ListEditorCase::fails)
            .map(ListCasesTest::name)
            .distinct()
            .sorted()
            .toList());
  }

  /** Enter does what M-RET does, or M-S-RET where the item has a box. */
  @Test
  void enterMakesAnItem() {
    for (ListEditorCase one : CASES) {
      ListInput input = input(new Run(one, Form.AS_RECORDED));
      boolean empty =
          Set.of("insert-empty", "insert-empty-no-space", "insert-empty-box").contains(name(one));
      if (name(one).startsWith("insert-blank-line-") || empty) {
        assertEquals(new ListResult.NothingToDo(), ListCommands.continueList(input), one.name());
      } else if (one.command().equals("org-meta-return") && !one.input().contains("[")) {
        assertEquals(run(one, input), ListCommands.continueList(input), one.name());
      }
    }
  }

  /** RET in an item without text makes a line, so the key does here what it does elsewhere. */
  @Test
  void enterDoesNotEndAList() {
    List<ListEditorCase> empty =
        CASES.stream().filter(one -> name(one).startsWith("return-empty")).toList();
    assertEquals(4, empty.size());
    for (ListEditorCase one : empty) {
      ListInput input = input(new Run(one, Form.AS_RECORDED));
      assertEquals(new ListResult.NothingToDo(), ListCommands.continueList(input), one.name());
    }
  }
}
