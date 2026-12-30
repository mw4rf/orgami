package orgami.engine.editing.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import orgami.engine.editing.structure.EditResult.Edits;
import orgami.engine.editing.structure.EditResult.NothingToDo;
import orgami.engine.editing.structure.EditResult.Refused;
import orgami.engine.editing.structure.KeywordResult.Answered;
import orgami.engine.editing.structure.Obstacle.OfEditor;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.StructureEditCase;
import orgami.engine.operations.When;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;

/** Compares every command with what Emacs did, caret included, also in a text with CRLF. */
final class StructureOracleTest {
  private static final Pattern DATE =
      Pattern.compile(
          "(\\d{4})-(\\d\\d)-(\\d\\d)(?: SPC (\\d+):(\\d\\d)(?:-(\\d+):(\\d\\d))?)? RET");

  /**
   * The cases in which orgami refuses what Emacs does: it breaks the text, or no rule could be told
   * from the case.
   */
  private static final Map<String, Obstacle> NOT_FOLLOWED =
      Map.ofEntries(
          Map.entry("toggle-text-in-block", OfEditor.CUTS_STRUCTURE),
          Map.entry("toggle-item-in-block", OfEditor.CUTS_STRUCTURE),
          Map.entry("toggle-planning", OfEditor.CUTS_STRUCTURE),
          Map.entry("toggle-region-items-body", OfEditor.UNUSUAL_ITEM),
          Map.entry("toggle-region-items-line-start", OfEditor.UNUSUAL_ITEM),
          Map.entry("toggle-region-items-two-lists", OfEditor.UNUSUAL_ITEM),
          Map.entry("toggle-item-markup", OfEditor.ITEM_TEXT_REWRITTEN),
          Map.entry("toggle-item-text-timestamp", OfEditor.ITEM_TEXT_REWRITTEN),
          Map.entry("toggle-item-text-diary", OfEditor.ITEM_TEXT_REWRITTEN),
          Map.entry("toggle-item-text-snippet", OfEditor.ITEM_TEXT_REWRITTEN),
          Map.entry("toggle-item-text-call", OfEditor.ITEM_TEXT_REWRITTEN),
          Map.entry("toggle-item-text-macrospaces", OfEditor.ITEM_TEXT_REWRITTEN),
          Map.entry("toggle-item-text-dateonly", OfEditor.ITEM_TEXT_REWRITTEN),
          Map.entry("promote-region-top-level", new Obstacle.OfOperation(Refusal.FIRST_LEVEL)),
          Map.entry("move-paragraph-up-over-properties", OfEditor.NO_ELEMENT_TO_PASS),
          Map.entry("move-paragraph-up-over-planning", OfEditor.NO_ELEMENT_TO_PASS),
          Map.entry("drawer-region-mid-line", OfEditor.PART_OF_LINE),
          Map.entry("drawer-region-indented", OfEditor.INDENTED_DRAWER),
          Map.entry("drawer-region-indented-first", OfEditor.INDENTED_DRAWER),
          Map.entry("drawer-region-after-indented", OfEditor.INDENTED_DRAWER),
          Map.entry("drawer-region-adapt-indentation", OfEditor.INDENTED_DRAWER));

  /** Where Emacs only gives a message, or an error, and the key can have its other meaning. */
  private static final List<String> NOTHING =
      List.of(
          "toggle-blank",
          "toggle-comment",
          "properties-exists",
          "demote-region-one-line",
          "promote-before-headlines",
          "todo-before-headlines",
          "todo-type-two-done");

  static List<StructureEditCase> cases() {
    return StructureEditCase.all();
  }

  private static String name(StructureEditCase one) {
    return one.name().substring(0, one.name().indexOf(' '));
  }

  @ParameterizedTest
  @MethodSource("cases")
  void doesWhatEmacsDoes(StructureEditCase one) {
    compare(one, one.input(), one.expected());
  }

  @ParameterizedTest
  @MethodSource("cases")
  void keepsCarriageReturns(StructureEditCase one) {
    if (one.input().contains("\n")) {
      compare(one, one.input().replace("\n", "\r\n"), one.expected().replace("\n", "\r\n"));
    }
  }

  @Test
  void theListsNameCases() {
    TreeSet<String> names = new TreeSet<>(cases().stream().map(StructureOracleTest::name).toList());
    assertTrue(names.containsAll(NOT_FOLLOWED.keySet()), () -> missing(names));
    assertTrue(names.containsAll(NOTHING));
  }

  private static String missing(TreeSet<String> names) {
    TreeSet<String> missing = new TreeSet<>(NOT_FOLLOWED.keySet());
    missing.removeAll(names);
    return missing.toString();
  }

  private static void compare(StructureEditCase one, String input, String expected) {
    MarkedText marked = MarkedText.of(input);
    EditorText text = marked.file(one.preferences());
    EditResult result = run(one, text, marked.selection());
    String name = name(one);
    if (NOT_FOLLOWED.containsKey(name)) {
      assertEquals(NOT_FOLLOWED.get(name), assertInstanceOf(Refused.class, result).reason());
    } else if (NOTHING.contains(name)) {
      assertInstanceOf(NothingToDo.class, result);
    } else if (one.fails()) {
      assertInstanceOf(Refused.class, result);
    } else {
      Edits edits = assertInstanceOf(Edits.class, result);
      String after = edits.apply(marked.text());
      String ending = input.contains("\r\n") ? "\r\n" : "\n";
      // Emacs adds the final newline when it saves.
      String saved = MarkedText.write(after, edits.selection());
      assertEquals(expected, after.endsWith("\n") ? saved : saved + ending);
    }
  }

  private static EditResult run(StructureEditCase one, EditorText text, Selection at) {
    return switch (one.command()) {
      case "org-toggle-heading" -> StructureCommands.toggleHeading(text, at);
      case "org-todo" -> cycle(one, text, at);
      case "org-timestamp" -> StructureCommands.timestamp(text, at, true, when(one.keys()));
      case "org-timestamp-inactive" ->
          StructureCommands.timestamp(text, at, false, when(one.keys()));
      case "org-do-promote" -> StructureCommands.promote(text, at);
      case "org-do-demote" -> StructureCommands.demote(text, at);
      case "org-promote-subtree" -> StructureCommands.promoteSubtree(text, at);
      case "org-demote-subtree" -> StructureCommands.demoteSubtree(text, at);
      case "org-metaup", "org-drag-element-backward" -> StructureCommands.moveUp(text, at);
      case "org-metadown" -> StructureCommands.moveDown(text, at);
      case "org-insert-drawer" ->
          StructureCommands.insertDrawer(
              text, at, one.keys().replace(" RET", "").replace(" SPC ", " "));
      case "org-insert-property-drawer" -> StructureCommands.insertPropertyDrawer(text, at);
      default -> throw new IllegalArgumentException("command of " + one.name());
    };
  }

  /** A note is given only after the command has asked for it. */
  private static EditResult cycle(StructureEditCase one, EditorText text, Selection at) {
    KeywordResult first =
        StructureCommands.cycleKeyword(
            text,
            at,
            one.again(),
            one.time(),
            new NoteInput.Unasked(),
            Repetition.CONTINUE,
            (_, _) -> one.scheduled());
    if (one.note() instanceof NoteInput.Unasked) {
      return assertInstanceOf(Answered.class, first).result();
    }
    Outcome.Question question = assertInstanceOf(KeywordResult.Asks.class, first).question();
    assertEquals(
        one.name().startsWith("todo-closing")
            ? Outcome.Question.CLOSING_NOTE
            : Outcome.Question.STATE_NOTE,
        question);
    KeywordResult second =
        StructureCommands.cycleKeyword(
            text, at, one.again(), one.time(), one.note(), Repetition.CONTINUE);
    return assertInstanceOf(Answered.class, second).result();
  }

  private static When when(String keys) {
    Matcher typed = DATE.matcher(keys);
    assertTrue(typed.find());
    return new When(
        new OrgDate(number(typed, 1), number(typed, 2), number(typed, 3)),
        time(typed, 4),
        time(typed, 6));
  }

  private static Optional<ClockTime> time(Matcher typed, int group) {
    return typed.group(group) == null
        ? Optional.empty()
        : Optional.of(new ClockTime(number(typed, group), number(typed, group + 1)));
  }

  private static int number(Matcher typed, int group) {
    return Integer.parseInt(typed.group(group));
  }
}
