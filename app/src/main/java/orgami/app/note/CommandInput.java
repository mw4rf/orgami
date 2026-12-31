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
import orgami.engine.editing.structure.StructureCommands;
import orgami.engine.editing.tables.TableCommand;
import orgami.engine.editing.tables.TableResult;
import orgami.engine.operations.Refusal;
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
      case TableResult.Edits(List<TextEdit> edits, int caret) -> edits(edits, Selection.at(caret));
      case TableResult.NothingToDo _ -> new Answer.NothingToDo();
      case TableResult.Refused(var reason, _) -> new Answer.Refused(TextCommand.message(reason));
    };
  }

  Answer list(Function<ListInput, ListResult> command) {
    if (!selection.isEmpty()) {
      return new Answer.NothingToDo();
    }
    return switch (command.apply(new ListInput(text, selection.caret(), settings(), preferences))) {
      case ListResult.Edits(List<TextEdit> edits, int caret) -> edits(edits, Selection.at(caret));
      case ListResult.NothingToDo _ -> new Answer.NothingToDo();
      case ListResult.Refused(var reason) -> new Answer.Refused(reason.key());
    };
  }

  /**
   * Makes a headline of the line of the caret, which stays at its place in the words, or goes
   * before them if it was in what they had before. On a blank line, where the command of the engine
   * has nothing to do, the headline is the one that a line with a word there would become, without
   * the word.
   */
  Answer heading() {
    int end = endOfLine(text, selection.caret());
    String line = text.substring(text.lastIndexOf('\n', selection.caret() - 1) + 1, end);
    // Of something else than a blank line, the words go on to its end.
    String word = line.isBlank() ? "x" : "";
    CommandInput worded =
        new CommandInput(
            passage, text.substring(0, end) + word + text.substring(end), selection, preferences);
    Answer answer = worded.structure(StructureCommands::toggleHeading);
    if (!(answer instanceof Answer.Edits(List<TextEdit> edits, Selection after))
        || edits.isEmpty()) {
      return answer;
    }
    String result = new EditResult.Edits(edits, after).apply(worded.text());
    int start = result.lastIndexOf('\n', after.caret() - 1) + 1;
    int title = result.indexOf(' ', start) + 1;
    int same = endOfLine(result, start) - word.length() - Math.max(0, end - selection.caret());
    return new Answer.Edits(edits, Selection.at(Math.max(title, same)));
  }

  /** Without its line break, of either kind. */
  private static int endOfLine(String text, int offset) {
    int lineFeed = text.indexOf('\n', offset);
    int end = lineFeed < 0 ? text.length() : lineFeed;
    return end > offset && text.charAt(end - 1) == '\r' ? end - 1 : end;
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
          inText(edits, after, head);
    };
  }

  /**
   * Counts from the start of the text that is shown. What begins before it is refused, wherever it
   * ends: the hidden part would change unseen, and a save would not write it. An insertion between
   * the two is one in the text, as a character typed at its start is.
   */
  private Answer inText(List<TextEdit> edits, Selection after, int head) {
    if (edits.stream().anyMatch(edit -> edit.start() < head)) {
      return new Answer.Refused(Obstacle.OfEditor.OUTSIDE_TEXT.key());
    }
    List<TextEdit> own =
        edits.stream()
            .map(edit -> new TextEdit(edit.start() - head, edit.end() - head, edit.replacement()))
            .toList();
    return becomesMetadata(own)
        ? new Answer.Refused(Refusal.BODY_READ_AS_METADATA.key())
        : edits(
            own,
            new Selection(Math.max(0, after.anchor() - head), Math.max(0, after.caret() - head)));
  }

  /**
   * Gives the new lines the ends of those of the file. A text of one line has none that would tell
   * the commands on lists and tables that they are {@code \r\n}.
   */
  private Answer edits(List<TextEdit> edits, Selection after) {
    if (passage.newLine().equals("\n") || text.indexOf('\n') >= 0) {
      return new Answer.Edits(edits, after);
    }
    List<TextEdit> own =
        edits.stream()
            .map(edit ->
                new TextEdit(edit.start(), edit.end(), withCarriageReturns(edit.replacement())))
            .toList();
    return new Answer.Edits(
        own,
        new Selection(
            after.anchor() + carriageReturns(edits, after.anchor()),
            after.caret() + carriageReturns(edits, after.caret())));
  }

  private static String withCarriageReturns(String lines) {
    return lines.replace("\r\n", "\n").replace("\n", "\r\n");
  }

  /** The number of characters that {@link #withCarriageReturns} adds before a place. */
  private static int carriageReturns(List<TextEdit> edits, int place) {
    int moved = 0;
    int added = 0;
    for (TextEdit edit : edits) {
      String replacement = edit.replacement();
      int before = Math.clamp(place - (long) edit.start() - moved, 0, replacement.length());
      String part = replacement.substring(0, before);
      added += withCarriageReturns(part).length() - part.length();
      moved += replacement.length() - (edit.end() - edit.start());
    }
    return added;
  }

  /**
   * Whether the start of the text would belong to the hidden part, such as a drawer of properties
   * right below the headline: it could not be saved.
   */
  private boolean becomesMetadata(List<TextEdit> edits) {
    return passage.entry().isPresent()
        && !edits.isEmpty()
        && edits.getFirst().start() == 0
        && isMetadata(new EditResult.Edits(edits, Selection.at(0)).apply(text))
        && !isMetadata(text);
  }

  private boolean isMetadata(String body) {
    return passage
        .problem(body, preferences)
        .filter(problem -> problem.reason() == Refusal.BODY_READ_AS_METADATA)
        .isPresent();
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "CommandInput[" + passage + ", length=" + text.length() + "]";
  }
}
