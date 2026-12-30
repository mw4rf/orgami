package orgami.engine.editing.structure;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import orgami.engine.editing.structure.Obstacle.OfEditor;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.Situation;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * The file that a command works on: the text of the editor between the rest of the file, parsed.
 * The commands count from the start of the file; {@link #edits} goes back to the text of the editor
 * and checks that the change stays in it.
 */
final class Frame {
  /** An operation needs the name of a file, and none of those used here reads it. */
  private static final Path NAME = Path.of("editor.org");

  private final EditorText editor;
  private final Document document;
  private final Lines lines;
  private final List<Entry> entries;
  private final int start;
  private final int end;
  private final Selection selection;

  private Frame(EditorText editor, String file, int start, Selection selection) {
    this.editor = editor;
    this.start = start;
    this.end = start + editor.text().length();
    this.document = parse(file);
    this.lines = new Lines(document.source());
    this.entries = document.allEntries();
    this.selection = selection;
  }

  static Frame of(EditorText editor, Selection selection) {
    String text = editor.text();
    if (selection.end() > text.length()) {
      throw new IllegalArgumentException(
          "a selection to " + selection.end() + " of " + text.length());
    }
    LineEndings.Style style = SourceText.of(text).lineEndings().style();
    String before = alike(editor.before(), style);
    if (!before.isEmpty() && !before.endsWith("\n")) {
      before += style == LineEndings.Style.CRLF ? "\r\n" : "\n";
    }
    // Without a newline between them the last line would go on in what comes after.
    boolean joined = !text.isEmpty() && !text.endsWith("\n");
    String file = before + text + (joined ? "" : alike(editor.after(), style));
    int start = before.length();
    int anchor = start + whole(text, selection.anchor());
    int caret = start + whole(text, selection.caret());
    return new Frame(editor, file, start, new Selection(anchor, caret));
  }

  /** The rest of a file has the line endings that the text has in the editor. */
  private static String alike(String rest, LineEndings.Style style) {
    if (style == LineEndings.Style.MIXED) {
      return rest;
    }
    String plain = rest.replace("\r\n", "\n");
    return style == LineEndings.Style.CRLF ? plain.replace("\n", "\r\n") : plain;
  }

  /** Moves a place out of a line ending, of a character, and past a byte order mark. */
  private static int whole(String text, int offset) {
    if (offset == 0) {
      return text.startsWith("\uFEFF") ? 1 : 0;
    }
    if (offset == text.length()) {
      return offset;
    }
    char left = text.charAt(offset - 1);
    char right = text.charAt(offset);
    boolean inside = left == '\r' && right == '\n' || Character.isSurrogatePair(left, right);
    return inside ? offset - 1 : offset;
  }

  private Document parse(String text) {
    return OrgParser.parse(SourceText.of(text), editor.settings().syntax());
  }

  EditorText editor() {
    return editor;
  }

  Document document() {
    return document;
  }

  Lines lines() {
    return lines;
  }

  List<Entry> entries() {
    return entries;
  }

  Selection selection() {
    return selection;
  }

  int caret() {
    return selection.caret();
  }

  /** Returns the entry whose text has an offset, or -1 before the first headline. */
  int entryOf(int offset) {
    int found = -1;
    int after = entries.size();
    while (found + 1 < after) {
      int middle = (found + after) / 2;
      if (entries.get(middle).span().start() <= offset) {
        found = middle;
      } else {
        after = middle;
      }
    }
    return found;
  }

  /** Returns the entry whose headline is on the line of an offset, or -1. */
  int headlineAt(int offset) {
    int entry = entryOf(offset);
    return entry >= 0 && entries.get(entry).headline().span().start() == lines.start(offset)
        ? entry
        : -1;
  }

  /** Runs an operation on an entry. Those used here look at the time only if a state changes. */
  Outcome run(Operation operation, int entry, LocalDateTime now) {
    return operation.plan(
        new Situation(
            new OrgFile(NAME, document, editor.settings()),
            OptionalInt.of(entry),
            editor.preferences(),
            now));
  }

  /** Runs an operation on what a plan makes of the file. */
  Outcome runAfter(EditPlan plan, Operation operation, int entry, LocalDateTime now) {
    Document after = parse(plan.apply(document.source()).text().text());
    return operation.plan(
        new Situation(
            new OrgFile(NAME, after, editor.settings()),
            OptionalInt.of(entry),
            editor.preferences(),
            now));
  }

  Outcome run(Operation operation, int entry) {
    return run(operation, entry, LocalDateTime.MIN);
  }

  /**
   * Returns the edits of a plan without the final newline that every operation adds to a file: the
   * operation that saves does it.
   */
  List<TextEdit> edits(EditPlan plan) {
    List<TextEdit> edits = plan.edits();
    boolean added =
        plan.expectedDelta().finalNewline() == FinalNewline.ADDED
            && edits.getLast().equals(TextEdit.insert(document.source().length(), lines.ending()));
    if (!added) {
      return edits;
    }
    List<TextEdit> others = edits.subList(0, edits.size() - 1);
    // A blank line that comes last would be lost without it.
    boolean blankLast =
        new EditResult.Edits(others, Selection.at(0)).apply(document.text()).endsWith("\n");
    return blankLast ? edits : others;
  }

  Document after(List<TextEdit> edits) {
    return parse(new EditResult.Edits(edits, Selection.at(0)).apply(document.text()));
  }

  EditResult refused(Obstacle reason, int offset) {
    return new EditResult.Refused(reason, Math.clamp(offset - start, 0, editor.text().length()));
  }

  EditResult refused(Refusal reason, int offset) {
    return refused(new Obstacle.OfOperation(reason), offset);
  }

  /** Returns the answer to an outcome that is no plan. */
  EditResult without(Outcome outcome) {
    return switch (outcome) {
      case Outcome.Refused(Refusal reason, int offset) -> refused(reason, offset);
      case Outcome.NoChange() -> new EditResult.NothingToDo();
      case Outcome.NeedsInput _, Outcome.Planned _ ->
          throw new IllegalArgumentException("an outcome to use");
    };
  }

  /** Returns a change after which nothing is selected. */
  EditResult edits(List<TextEdit> edits, int caret, Predicate<Document> expected) {
    return edits(edits, caret, caret, expected);
  }

  /**
   * Returns the answer for a change of the file.
   *
   * @param edits in any order; those that change nothing are left out
   * @param anchor in the file after the edits, as {@code caret}
   * @param expected what must be true of the file after them
   */
  EditResult edits(List<TextEdit> edits, int anchor, int caret, Predicate<Document> expected) {
    List<TextEdit> ordered =
        edits.stream()
            .filter(edit -> !edit.replacement().equals(document.source().text(edit.span())))
            .sorted(Comparator.comparingInt(TextEdit::start).thenComparingInt(TextEdit::end))
            .toList();
    if (ordered.isEmpty() && new Selection(anchor, caret).equals(selection)) {
      return new EditResult.NothingToDo();
    }
    for (TextEdit edit : ordered) {
      if (edit.start() < start || edit.end() > end) {
        return refused(OfEditor.OUTSIDE_TEXT, edit.start());
      }
    }
    EditPlan plan =
        new EditPlan(
            ordered,
            List.of(),
            new StructuralDelta(Optional.empty(), List.of(), FinalNewline.KEPT));
    if (plan.defectIn(document.source()).isPresent()) {
      return refused(Refusal.CARRIAGE_RETURN, ordered.getFirst().start());
    }
    Document after = after(ordered);
    int growth = ordered.stream().mapToInt(TextEdit::growth).sum();
    if (!ordered.isEmpty()) {
      if (!expected.test(after)) {
        return refused(OfEditor.CUTS_STRUCTURE, ordered.getFirst().start());
      }
      if (staysInside(document, end) && !staysInside(after, end + growth)) {
        return refused(OfEditor.LEAVES_ENTRY, ordered.getFirst().start());
      }
    }
    List<TextEdit> own = new ArrayList<>();
    for (TextEdit edit : ordered) {
      own.add(new TextEdit(edit.start() - start, edit.end() - start, edit.replacement()));
    }
    int limit = editor.text().length() + growth;
    ToIntFunction<Integer> place = offset -> Math.clamp(offset - start, 0, limit);
    return new EditResult.Edits(
        own, new Selection(place.applyAsInt(anchor), place.applyAsInt(caret)));
  }

  /** Returns whether the text of the editor is still what it stands for in its file. */
  private boolean staysInside(Document file, int limit) {
    List<Entry> all = file.allEntries();
    List<Entry> inside =
        all.stream()
            .filter(entry -> start <= entry.span().start() && entry.span().start() < limit)
            .toList();
    return switch (editor.extent()) {
      case FILE -> true;
      case SUBTREE -> {
        int level =
            entries.stream()
                .filter(entry -> entry.span().start() == start)
                .mapToInt(Entry::level)
                .findFirst()
                .orElse(0);
        yield !inside.isEmpty()
            && inside.getFirst().span().start() == start
            && inside.getFirst().level() == level
            && inside.stream().skip(1).allMatch(entry -> entry.level() > level);
      }
      case SECTION -> {
        Optional<Entry> owner =
            all.stream().filter(entry -> entry.span().start() < start).reduce((_, last) -> last);
        yield inside.isEmpty() && owner.map(Frame::bodyStart).filter(at -> at > start).isEmpty();
      }
    };
  }

  /** Returns the offset after the headline, the planning line and the property drawer. */
  static int bodyStart(Entry entry) {
    return entry.propertyDrawer().map(drawer -> drawer.span().end()).orElse(propertiesStart(entry));
  }

  /** Returns the offset after the headline and the planning line. */
  static int propertiesStart(Entry entry) {
    return entry.planning().map(line -> line.span().end()).orElse(entry.headline().span().end());
  }
}
