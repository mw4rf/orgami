package orgami.engine.editing.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.engine.editing.structure.EditResult.Edits;
import orgami.engine.editing.structure.EditResult.NothingToDo;
import orgami.engine.editing.structure.EditResult.Refused;
import orgami.engine.editing.structure.Obstacle.OfEditor;
import orgami.engine.editing.structure.Obstacle.OfOperation;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.Repetition;
import orgami.engine.operations.When;
import orgami.engine.preferences.Preferences;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.timestamp.ClockTime;
import orgami.orgcore.timestamp.OrgDate;

/** What the commands refuse, and what the rest of the file changes. */
final class StructureCommandsTest {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);
  private static final When DAY = When.day(new OrgDate(2024, 3, 5));

  private interface Command extends BiFunction<EditorText, Selection, EditResult> {}

  private static EditResult cycle(EditorText text, Selection at) {
    return assertInstanceOf(KeywordResult.Answered.class, ask(text, at)).result();
  }

  private static KeywordResult ask(EditorText text, Selection at) {
    return StructureCommands.cycleKeyword(
        text, at, false, NOW, new NoteInput.Unasked(), Repetition.CONTINUE);
  }

  private static EditorText text(String before, MarkedText text, String after, Extent extent) {
    return new EditorText(
        before,
        text.text(),
        after,
        extent,
        MarkedText.settings(before + text.text() + after, Preferences.DEFAULTS),
        Preferences.DEFAULTS);
  }

  private static void gives(String expected, String input, Command command) {
    gives(expected, "", input, "", Extent.FILE, command);
  }

  private static void gives(
      String expected, String before, String input, String after, Extent extent, Command command) {
    MarkedText marked = MarkedText.of(input);
    EditResult result = command.apply(text(before, marked, after, extent), marked.selection());
    Edits edits = assertInstanceOf(Edits.class, result);
    assertEquals(expected, MarkedText.write(edits.apply(marked.text()), edits.selection()));
  }

  private static void nothing(String input, Command command) {
    MarkedText marked = MarkedText.of(input);
    assertInstanceOf(
        NothingToDo.class, command.apply(text("", marked, "", Extent.FILE), marked.selection()));
  }

  private static void refuses(Obstacle reason, String input, Command command) {
    refuses(reason, "", input, "", Extent.FILE, command);
  }

  private static void refuses(
      Obstacle reason, String before, String input, String after, Extent extent, Command command) {
    MarkedText marked = MarkedText.of(input);
    EditResult result = command.apply(text(before, marked, after, extent), marked.selection());
    assertEquals(reason, assertInstanceOf(Refused.class, result).reason());
  }

  private static Command stamp(When when) {
    return (text, at) -> StructureCommands.timestamp(text, at, true, when);
  }

  private static Command drawer(String name) {
    return (text, at) -> StructureCommands.insertDrawer(text, at, name);
  }

  @Test
  void theEntryOfTheEditorKeepsItsLevel() {
    String before = "* Garden\n";
    String entry = "** Wat<!>er\n*** Can\n";
    refuses(OfEditor.LEAVES_ENTRY, before, entry, "", Extent.SUBTREE, StructureCommands::promote);
    refuses(OfEditor.LEAVES_ENTRY, before, entry, "", Extent.SUBTREE, StructureCommands::demote);
    refuses(
        OfEditor.LEAVES_ENTRY,
        before,
        entry,
        "",
        Extent.SUBTREE,
        StructureCommands::promoteSubtree);
    refuses(
        OfEditor.LEAVES_ENTRY, before, entry, "", Extent.SUBTREE, StructureCommands::toggleHeading);
  }

  @Test
  void anEntryDoesNotLeaveTheOneOfTheEditor() {
    String before = "* Garden\n";
    refuses(
        OfEditor.LEAVES_ENTRY,
        before,
        "** Water\n*** C<!>an\n",
        "",
        Extent.SUBTREE,
        StructureCommands::promote);
    gives(
        "** Water\n**** C<!>an\n",
        before,
        "** Water\n*** C<!>an\n",
        "",
        Extent.SUBTREE,
        StructureCommands::demote);
  }

  @Test
  void anEntryThatLeavesBeyondTheOldEndIsSeen() {
    // The tags of the first one go to their column: the second starts after the old end.
    refuses(
        OfEditor.LEAVES_ENTRY,
        "* Garden\n",
        "** Water\n<@>**** Can :a:\n*** B<!>ed\n",
        "* Shed\n",
        Extent.SUBTREE,
        StructureCommands::promote);
  }

  /** No command does this to a section, so the edits are given to the guard itself. */
  @ParameterizedTest
  @EnumSource(names = {"SUBTREE", "SECTION"})
  void aHeadlineInTheAddedTextLeavesTheEntry(Extent extent) {
    String before = "* Garden\n";
    MarkedText marked = MarkedText.of(extent == Extent.SUBTREE ? "** Wa<!>ter\n" : "Wa<!>ter\n");
    Frame frame = Frame.of(text(before, marked, "* Shed\n", extent), marked.selection());
    int end = before.length() + marked.text().length();
    assertInstanceOf(
        Edits.class, frame.edits(List.of(TextEdit.insert(end, "Mow\nDig\n")), end, _ -> true));
    EditResult result = frame.edits(List.of(TextEdit.insert(end, "Mow\n** Dig\n")), end, _ -> true);
    assertEquals(OfEditor.LEAVES_ENTRY, assertInstanceOf(Refused.class, result).reason());
  }

  @Test
  void aSiblingAfterAShorterSubtreeIsNotInIt() {
    gives(
        "** Water\nC<!>an\n",
        "* Garden\n",
        "** Water\n*** C<!>an\n",
        "** Mow\n",
        Extent.SUBTREE,
        StructureCommands::toggleHeading);
  }

  @Test
  void aHeadlineAfterAShorterSectionIsNotInIt() {
    gives(
        "<2024-03-05 Tue><!>\n",
        "* Garden\n",
        "<2024-02-29<!> Thu 10:00>\n",
        "* Shed\n",
        Extent.SECTION,
        stamp(DAY));
  }

  @Test
  void aSiblingOutsideTheEditorDoesNotMove() {
    String entry = "** Wat<!>er\n";
    refuses(
        OfEditor.OUTSIDE_TEXT,
        "* Garden\n** Mow\n",
        entry,
        "",
        Extent.SUBTREE,
        StructureCommands::moveUp);
    refuses(
        OfEditor.OUTSIDE_TEXT,
        "* Garden\n",
        entry,
        "** Mow\n",
        Extent.SUBTREE,
        StructureCommands::moveDown);
    refuses(
        OfEditor.OUTSIDE_TEXT,
        "* Garden\n** Water\n",
        "*** C<!>an\n",
        "*** Bed\n",
        Extent.SUBTREE,
        StructureCommands::moveDown);
  }

  @Test
  void aSectionHasNoHeadline() {
    String before = "* Garden\n";
    refuses(
        OfEditor.LEAVES_ENTRY,
        before,
        "Wa<!>ter\n",
        "",
        Extent.SECTION,
        StructureCommands::toggleHeading);
    refuses(
        OfEditor.OUTSIDE_TEXT,
        before,
        "Wa<!>ter\n",
        "",
        Extent.SECTION,
        StructureCommandsTest::cycle);
    // It would become a part of the entry that the editor does not show.
    refuses(
        OfEditor.LEAVES_ENTRY,
        before,
        "Wa<!>ter\n",
        "",
        Extent.SECTION,
        StructureCommands::insertPropertyDrawer);
    gives(
        "Mow<!>\n\nWater\n",
        before,
        "Water\n\nMow<!>\n",
        "* Shed\n",
        Extent.SECTION,
        StructureCommands::moveUp);
  }

  @Test
  void theCookieOfAParentOutsideTheEditorIsNotLeftWrong() {
    refuses(
        OfEditor.OUTSIDE_TEXT,
        "* Garden [0/1]\n",
        "** TODO Wa<!>ter\n",
        "",
        Extent.SUBTREE,
        StructureCommandsTest::cycle);
    gives(
        "** DONE Wa<!>ter\n",
        "* Garden\n",
        "** TODO Wa<!>ter\n",
        "",
        Extent.SUBTREE,
        StructureCommandsTest::cycle);
  }

  @Test
  void theRestOfTheFileCounts() {
    gives(
        "***** Wa<!>ter\n",
        "#+STARTUP: odd\n* Garden\n*** Bed\n",
        "*** Wa<!>ter\n",
        "",
        Extent.FILE,
        StructureCommands::demote);
    // The rest has other line endings than the text of the editor.
    gives(
        "*** Mow\n*** Wa<!>ter\n",
        "* Garden\r\n** Bed\r\n",
        "*** Wa<!>ter\n*** Mow\n",
        "** Shed\r\n",
        Extent.FILE,
        StructureCommands::moveDown);
  }

  @Test
  void theTextOfTheEditorDecidesTheLineEndings() {
    gives(
        "** Wa<!>ter\r\n:PROPERTIES:\r\n:END:\r\n",
        "* Garden\n",
        "** Wa<!>ter\r\n",
        "",
        Extent.SUBTREE,
        StructureCommands::insertPropertyDrawer);
  }

  @Test
  void twoHalvesDoNotBecomeABlock() {
    refuses(OfEditor.CUTS_STRUCTURE, "#+end_src\n\n#+begin_src sh<!>\n", StructureCommands::moveUp);
  }

  @Test
  void aNoteIsAskedFor() {
    MarkedText marked = MarkedText.of("#+TODO: ONE | TWO(@)\n* ONE Wa<!>ter\n");
    KeywordResult result = ask(text("", marked, "", Extent.FILE), marked.selection());
    assertEquals(
        Outcome.Question.STATE_NOTE, assertInstanceOf(KeywordResult.Asks.class, result).question());
  }

  @Test
  void whatTheParentSaysCountsWhateverItsLineEndings() {
    MarkedText marked = MarkedText.of("** TODO Wa<!>ter\n");
    String before = "* Garden\r\n:PROPERTIES:\r\n:LOGGING: DONE(@)\r\n:END:\r\n";
    KeywordResult result = ask(text(before, marked, "", Extent.SUBTREE), marked.selection());
    assertEquals(
        Outcome.Question.STATE_NOTE, assertInstanceOf(KeywordResult.Asks.class, result).question());
  }

  @Test
  void aCaretInTheTextDoesNotChangeALevel() {
    nothing("* Garden\nWa<!>ter\n", StructureCommands::promote);
    nothing("* Garden\nWa<!>ter\n", StructureCommands::demote);
    nothing("<@>Text\n* Garden<!>\n", StructureCommands::demote);
  }

  @Test
  void listsAndTablesHaveOtherCommands() {
    nothing("- a\n- b<!>\n", StructureCommands::moveUp);
    nothing("- a\n\n  b<!>\n", StructureCommands::moveUp);
    nothing("| a |\n| b<!> |\n", StructureCommands::moveUp);
    nothing("Text\n<@>- a\n- b<!>\n", StructureCommands::moveUp);
  }

  @Test
  void noElementMovesWhereOrgSeesAnother() {
    refuses(
        OfEditor.UNCLEAR_ELEMENT,
        "Text\n\n\\begin{a}\nb<!>\n\\end{a}\n",
        StructureCommands::moveUp);
    refuses(OfEditor.UNCLEAR_ELEMENT, "%%(a)\n\nText<!>\n", StructureCommands::moveUp);
    refuses(OfEditor.UNCLEAR_ELEMENT, "#+name: a\n# b\n\nText<!>\n", StructureCommands::moveUp);
    refuses(OfEditor.UNCLEAR_ELEMENT, "Text\n\n<!>", StructureCommands::moveUp);
  }

  @Test
  void selectedLinesDoNotPassAHeadline() {
    refuses(OfEditor.HEADLINE_IN_LINES, "* Garden\n<@>One\nTwo<!>\n", StructureCommands::moveUp);
    refuses(OfEditor.HEADLINE_IN_LINES, "<@>One\nTwo<!>\n* Garden\n", StructureCommands::moveDown);
    refuses(OfEditor.HEADLINE_IN_LINES, "One\n<@>Two\n* Garden<!>\n", StructureCommands::moveUp);
    refuses(OfEditor.NO_ELEMENT_TO_PASS, "<@>One\nTwo<!>\n", StructureCommands::moveUp);
    refuses(OfEditor.NO_ELEMENT_TO_PASS, "<@>One\nTwo<!>\n", StructureCommands::moveDown);
    refuses(
        OfEditor.CUTS_STRUCTURE,
        "#+begin_example\n<@>a\n#+end_example<!>\nText\n",
        StructureCommands::moveUp);
  }

  @Test
  void selectedEntriesDoNotPassTheirParent() {
    refuses(
        new OfOperation(Refusal.NO_SIBLING_TO_PASS),
        "** Garden\n** <@>Water\n* Mow<!>\n",
        StructureCommands::moveUp);
  }

  @Test
  void aDrawerCutsNothing() {
    refuses(OfEditor.CUTS_STRUCTURE, "* Gar<!>den\n", drawer("NOTES"));
    refuses(OfEditor.CUTS_STRUCTURE, "* Garden\n<!>SCHEDULED: <2024-03-01 Fri>\n", drawer("NOTES"));
    refuses(OfEditor.CUTS_STRUCTURE, ":A:\nb<!>\n:END:\n", drawer("NOTES"));
    refuses(OfEditor.CUTS_STRUCTURE, "#+begin_example\na<!>\n#+end_example\n", drawer("NOTES"));
    refuses(OfEditor.CUTS_STRUCTURE, "Text\n<@>:A:\nb<!>\n:END:\n", drawer("NOTES"));
    refuses(OfEditor.NOTHING_SELECTED, "Text\n<@>\n\n<!>Text\n", drawer("NOTES"));
    refuses(OfEditor.PART_OF_LINE, "<@>Text  <!>\n", drawer("NOTES"));
  }

  @Test
  void aDrawerHasAName() {
    OfOperation reason = new OfOperation(Refusal.INVALID_DRAWER_NAME);
    for (String name : new String[] {"", "end", "Properties", "a:b", "a b", "a\n"}) {
      refuses(reason, "Te<!>xt\n", drawer(name));
    }
  }

  @Test
  void aTimestampIsOneOfTheCalendar() {
    refuses(
        new OfOperation(Refusal.INVALID_DATE),
        "Te<!>xt\n",
        stamp(When.day(new OrgDate(2023, 2, 29))));
    refuses(
        new OfOperation(Refusal.INVALID_TIME),
        "Te<!>xt\n",
        stamp(
            new When(
                new OrgDate(2024, 3, 5), Optional.of(new ClockTime(25, 0)), Optional.empty())));
  }

  @Test
  void noPartOfATimestampIsLost() {
    OfOperation reason = new OfOperation(Refusal.UNUSUAL_TIMESTAMP);
    refuses(reason, "<2024-02-30<!> Fri>\n", stamp(DAY));
    refuses(reason, "<2024-02-29<!> Thu  +1w>\n", stamp(DAY));
    refuses(reason, "<2024-02-29<!> Thu foo]\n", stamp(DAY));
    refuses(OfEditor.UNCLEAR_ELEMENT, "<%%(a<!> b)>\n", stamp(DAY));
  }

  @Test
  void aTimestampBreaksNothing() {
    refuses(OfEditor.CUTS_STRUCTURE, "*<!>* Garden\n", stamp(DAY));
    refuses(OfEditor.CUTS_STRUCTURE, ":NO<!>TES:\nText\n:END:\n", stamp(DAY));
  }

  @Test
  void aCaretIsNeverInsideALineEndingOrACharacter() {
    EditorText lines =
        EditorText.file(
            "a\r\nb\r\n", MarkedText.settings("", Preferences.DEFAULTS), Preferences.DEFAULTS);
    Edits edits =
        assertInstanceOf(
            Edits.class, StructureCommands.timestamp(lines, Selection.at(2), true, DAY));
    assertEquals("a<2024-03-05 Tue>\r\nb\r\n", edits.apply(lines.text()));
    EditorText face =
        EditorText.file(
            "\uD83D\uDE00\n", MarkedText.settings("", Preferences.DEFAULTS), Preferences.DEFAULTS);
    edits =
        assertInstanceOf(
            Edits.class, StructureCommands.timestamp(face, Selection.at(1), true, DAY));
    assertEquals("<2024-03-05 Tue>\uD83D\uDE00\n", edits.apply(face.text()));
  }

  @Test
  void aByteOrderMarkStaysFirst() {
    gives("\uFEFF** Gar<!>den\n", "\uFEFF* Gar<!>den\n", StructureCommands::demote);
    gives("\uFEFFGar<!>den\n", "\uFEFF* Gar<!>den\n", StructureCommands::toggleHeading);
    gives(
        "\uFEFF:PROPERTIES:\n:END:\nTe<!>xt\n",
        "\uFEFFTe<!>xt\n",
        StructureCommands::insertPropertyDrawer);
  }

  @Test
  void theAnswersDescribeNoText() {
    MarkedText marked = MarkedText.of("* Gar<!>den\n");
    EditorText text = text("* Before\n", marked, "* After\n", Extent.FILE);
    EditResult result = StructureCommands.demote(text, marked.selection());
    for (String description : new String[] {text.toString(), result.toString()}) {
      assertFalse(description.contains("Garden") || description.contains("Before"));
    }
  }

  /** What the oracle says of the others is in {@code edit-structure-todo-schedule-*}. */
  @ParameterizedTest
  @CsvSource({
    "'* a|\nSCHEDULED: <2024-03-01 Fri>\n', '* TODO a|\nSCHEDULED: <2024-03-01 Fri>\n'",
    "'* a|\nDEADLINE: <2024-03-01 Fri>\n', '* TODO a|\nDEADLINE: <2024-03-01 Fri>\n'",
    "'* TODO a|\n', '* DONE a|\n'",
    "'* DONE a|\n', '* a|\n'",
    "'* a|\n', '* TODO a|\nSCHEDULED: <2024-02-20 Tue>\n'"
  })
  void onlyANewTaskWithoutDateIsScheduled(String input, String expected) {
    MarkedText marked = MarkedText.of(input.replace("|", "<!>"));
    EditorText text = text("", marked, "", Extent.FILE);
    KeywordResult result =
        StructureCommands.cycleKeyword(
            text,
            marked.selection(),
            false,
            NOW,
            new NoteInput.Unasked(),
            Repetition.CONTINUE,
            (_, _) -> Optional.of(LocalDate.of(2024, 2, 20)));
    EditResult.Edits edits =
        assertInstanceOf(
            EditResult.Edits.class,
            assertInstanceOf(KeywordResult.Answered.class, result).result());
    assertEquals(
        expected.replace("|", "<!>"),
        MarkedText.write(edits.apply(marked.text()), edits.selection()));
  }

  /** The place of the entry is that in the whole file, which has other text around the editor. */
  @Test
  void theDayIsAskedForTheEntryOfTheFile() {
    MarkedText marked = MarkedText.of("** b<!>\n");
    List<Integer> asked = new ArrayList<>();
    StructureCommands.cycleKeyword(
        text("* a\n", marked, "* c\n", Extent.SUBTREE),
        marked.selection(),
        false,
        NOW,
        new NoteInput.Unasked(),
        Repetition.CONTINUE,
        (file, entry) -> {
          asked.add(entry);
          asked.add(file.allEntries().size());
          return Optional.empty();
        });
    assertEquals(List.of(1, 3), asked);
  }
}
