package orgami.app.note;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Function;
import orgami.app.note.Passage.Surroundings;
import orgami.engine.editing.lists.ListInput;
import orgami.engine.editing.lists.ListResult;
import orgami.engine.editing.structure.EditResult;
import orgami.engine.editing.structure.EditorText;
import orgami.engine.editing.structure.Extent;
import orgami.engine.editing.structure.KeywordResult;
import orgami.engine.editing.structure.Obstacle;
import orgami.engine.editing.structure.Selection;
import orgami.engine.editing.tables.TableCommand;
import orgami.engine.editing.tables.TableResult;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.Settings;
import orgami.orgcore.edit.TextEdit;

/**
 * What the commands of the engine work on: the text as it is typed, in its passage. The settings
 * are those of the file as it was read: a keyword line that is typed counts once it is saved.
 *
 * <p>The commands on lists and tables take the text as it is, and know the caret only: with
 * something selected they do not apply. Those of the structure also get the rest of the file, and
 * the part of the entry that is not shown.
 */
record CommandInput(Passage passage, String text, Selection selection, Preferences preferences) {

  /** The same with nothing selected, for a command that is meant for the place of the caret. */
  CommandInput atCaret() {
    return new CommandInput(passage, text, Selection.at(selection.caret()), preferences);
  }

  private Settings settings() {
    return passage.file().settings();
  }

  Answer table(TableCommand command) {
    if (!selection.isEmpty()) {
      return new Answer.NothingToDo();
    }
    return switch (command.run(text, selection.caret(), settings())) {
      case TableResult.Edits(List<TextEdit> edits, int caret) ->
          new Answer.Edits(edits, Selection.at(caret));
      case TableResult.NothingToDo _ -> new Answer.NothingToDo();
      case TableResult.Refused(var reason, _) -> new Answer.Refused(TextCommand.message(reason));
    };
  }

  Answer list(Function<ListInput, ListResult> command) {
    if (!selection.isEmpty()) {
      return new Answer.NothingToDo();
    }
    return switch (command.apply(new ListInput(text, selection.caret(), settings(), preferences))) {
      case ListResult.Edits(List<TextEdit> edits, int caret) ->
          new Answer.Edits(edits, Selection.at(caret));
      case ListResult.NothingToDo _ -> new Answer.NothingToDo();
      case ListResult.Refused(var reason) -> new Answer.Refused(reason.key());
    };
  }

  Answer structure(BiFunction<EditorText, Selection, EditResult> command) {
    return keyword((text, selection) -> new KeywordResult.Answered(command.apply(text, selection)));
  }

  /** The same for the change of a keyword, which may have to ask. */
  Answer keyword(BiFunction<EditorText, Selection, KeywordResult> command) {
    Surroundings around = passage.surroundings();
    int head = around.head().length();
    Extent extent =
        switch (passage.extent()) {
          case WHOLE_FILE -> Extent.FILE;
          case SUBTREE -> Extent.SUBTREE;
          case SECTION, BEFORE_FIRST_HEADLINE -> Extent.SECTION;
        };
    EditorText whole =
        new EditorText(
            around.before(), around.head() + text, around.after(), extent, settings(), preferences);
    Selection shifted = new Selection(selection.anchor() + head, selection.caret() + head);
    return switch (command.apply(whole, shifted)) {
      case KeywordResult.Asks(var question) -> new Answer.Asks(question);
      case KeywordResult.Answered(EditResult.NothingToDo _) -> new Answer.NothingToDo();
      case KeywordResult.Answered(EditResult.Refused(Obstacle reason, _)) ->
          new Answer.Refused(reason.key());
      case KeywordResult.Answered(EditResult.Edits(List<TextEdit> edits, Selection after)) ->
          edits.stream().anyMatch(edit -> edit.start() < head)
              ? new Answer.Refused(Obstacle.OfEditor.OUTSIDE_TEXT.key())
              : new Answer.Edits(
                  edits.stream()
                      .map(edit ->
                          new TextEdit(edit.start() - head, edit.end() - head, edit.replacement()))
                      .toList(),
                  new Selection(
                      Math.max(0, after.anchor() - head), Math.max(0, after.caret() - head)));
    };
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "CommandInput[" + passage + ", length=" + text.length() + "]";
  }
}
