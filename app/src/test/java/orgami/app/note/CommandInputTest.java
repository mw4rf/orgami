package orgami.app.note;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.app.write.SelectedEntry;
import orgami.engine.editing.structure.EditResult;
import orgami.engine.editing.structure.Selection;
import orgami.engine.editing.structure.StructureCommands;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Repetition;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.text.SourceText;

/** What of a change belongs to the text that is shown, where a part of the entry is hidden. */
class CommandInputTest {
  private static final Answer OUTSIDE = new Answer.Refused("edit.outside-text");
  private static final Answer METADATA = new Answer.Refused("operation.body-read-as-metadata");

  private static CommandInput input(String head, String text, int caret) {
    FileOutline outline =
        FileOutline.of(
            new SettingsReader(Preferences.DEFAULTS)
                .read(Path.of("/a.org").toAbsolutePath(), SourceText.of("* z\n" + head + text)));
    Passage passage = Passage.subtree(new SelectedEntry(outline.entries().get(1)));
    assertEquals(head, passage.surroundings().head());
    assertEquals(text, passage.text());
    return new CommandInput(passage, text, Selection.at(caret), Preferences.DEFAULTS);
  }

  /** The place counts from the start of the text that is shown. */
  @ParameterizedTest
  @CsvSource({
    "-3, -2, false",
    "-3, 0, false",
    "-3, 2, false",
    "-3, -3, false",
    "-1, 0, false",
    "0, 0, true",
    "0, 2, true",
    "1, 1, true",
  })
  void anEditBelongsToThePartWhereItStarts(int start, int end, boolean shown) {
    String head = "* TODO a\nSCHEDULED: <2026-01-01 Thu>\n";
    int hidden = head.length();
    TextEdit edit = new TextEdit(hidden + start, hidden + end, "z");
    Answer answer =
        input(head, "text\n", 1)
            .structure((_, selection) -> new EditResult.Edits(List.of(edit), selection));
    assertEquals(
        shown ? new Answer.Edits(List.of(new TextEdit(start, end, "z")), Selection.at(1)) : OUTSIDE,
        answer);
  }

  /** Commands of the engine that would change the headline, its dates or its drawers. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "* TODO a\n",
        "* TODO a\nSCHEDULED: <2026-01-01 Thu +1w>\n",
        "* TODO a\n:LOGBOOK:\n- Note x\n:END:\n",
      })
  void aChangeOfWhatIsHiddenIsRefused(String head) {
    CommandInput input = input(head, "one\n\ntwo\n", 0);
    assertEquals(
        OUTSIDE,
        input.keyword((text, selection) ->
            StructureCommands.cycleKeyword(
                text,
                selection,
                false,
                LocalDateTime.of(2026, 1, 1, 9, 0),
                new NoteInput.Unasked(),
                Repetition.CONTINUE)));
    boolean drawer = head.contains("LOGBOOK");
    // Up is past the drawer, which is hidden; the drawer of properties goes above it.
    if (drawer) {
      assertEquals(OUTSIDE, input.structure(StructureCommands::moveUp));
    }
    assertEquals(
        drawer ? OUTSIDE : METADATA, input.structure(StructureCommands::insertPropertyDrawer));
  }

  @Test
  void anInsertionAtTheStartIsOneInTheText() {
    CommandInput input = input("* a\n", "one\n\ntwo\n", 0);
    assertTrue(input.structure(StructureCommands::toggleHeading) instanceof Answer.Edits);
    assertTrue(
        input.structure((text, at) -> StructureCommands.insertDrawer(text, at, "NOTES"))
            instanceof Answer.Edits);
    assertEquals(
        METADATA,
        input.structure((text, at) -> StructureCommands.insertDrawer(text, at, "LOGBOOK")));
    // Elsewhere the same drawer is no part of the headline.
    assertTrue(
        input("* a\n", "one\n\ntwo\n", 5)
                .structure((text, at) -> StructureCommands.insertDrawer(text, at, "LOGBOOK"))
            instanceof Answer.Edits);
  }
}
