package orgami.app.editor.keys;

import static orgami.app.editor.KeyStroke.Modifier.CONTROL;
import static orgami.app.editor.KeyStroke.Modifier.SHIFT;
import static orgami.app.editor.KeyStroke.Modifier.SHORTCUT;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import javafx.scene.input.KeyCode;
import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorAction.Command;
import orgami.app.editor.EditorAction.Delete;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.keys.Search.Match;
import orgami.app.editor.keys.VimMotion.Target;
import orgami.app.editor.keys.VimMotion.Use;
import orgami.app.editor.text.Boundaries;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextPoint;

/**
 * Modes in the manner of Vim. Commands are told by the character that they type, not by the key, so
 * that {@code $} or a dead {@code ^} is where the keyboard has it. In the insert mode the keys are
 * those of macOS.
 *
 * <p>The cursor of the normal mode is on a character, before which the caret of the editor is. In
 * the visual modes the caret of the editor is at the end of what is selected, the character under
 * the cursor included; the cursor is kept here.
 */
final class VimProfile extends Profile {
  static final int MAX_COUNT = 9_999;

  private static final Set<KeyStroke> ESCAPES =
      Set.of(
          KeyStroke.of(KeyCode.ESCAPE),
          KeyStroke.of(KeyCode.OPEN_BRACKET, CONTROL),
          KeyStroke.of(KeyCode.G, CONTROL));

  /** Changes the text from the cursor; false if it could not. */
  private interface Edit {
    boolean at(TextPoint cursor, int count);
  }

  /** What {@code .} does again. */
  private sealed interface Change {
    int count();
  }

  private record Simple(Edit edit, int count) implements Change {}

  /**
   * A change that leaves the caret where text is typed.
   *
   * @param again what is done before the text for each repetition by the count, or null if the
   *     count is not for the text
   * @param typed what was typed
   */
  private record Insertion(Edit opening, int count, Edit again, String typed) implements Change {}

  private final VimText text;
  private final VimEdits edits;
  private final Map<KeyStroke, EditorAction> insertKeys;
  private final Map<KeyStroke, EditorAction> normalKeys;
  private final Map<KeyStroke, EditorAction> visualKeys;

  private KeyMode mode = KeyMode.NORMAL;

  // The command that is not complete

  private final StringBuilder keys = new StringBuilder();
  private int count;
  private int operatorCount;

  /** {@code d}, {@code c} or {@code y} that waits for a motion, or empty. */
  private String operator = "";

  /** A key that waits for a character, or empty. */
  private String waiting = "";

  /** {@code /}, {@code ?} or {@code :} while its line is typed, or empty. */
  private String prompt = "";

  private String line = "";

  // The cursor

  /** In the visual modes, the character where the selection began and the one it goes to. */
  private TextPoint anchor = TextPoint.START;

  private TextPoint cursor = TextPoint.START;

  /** The column that {@code j} and {@code k} look for, as long as the cursor is there. */
  private int wantedColumn;

  private TextPoint wantedAt;

  // What is repeated

  private Change last;
  private String searched = "";
  private boolean searchedForward = true;

  /** While text is typed: how that began, and where the text begins that was typed last. */
  private Insertion insertion;

  private TextPoint typedFrom = TextPoint.START;

  /** Where that text ends: after the caret where a closing bracket came with an opening one. */
  private TextPoint typedTo = TextPoint.START;

  private boolean movedWhileTyping;
  private long revision;

  VimProfile(KeyLayer layer) {
    super(layer);
    text = new VimText(document, editor::lineNumbered);
    edits = new VimEdits(editor, text, layer.ring());

    insertKeys = MacProfile.keys(layer, new Kills(editor, new KillRing(false)));

    Map<KeyStroke, EditorAction> normal = new HashMap<>();
    MacProfile.base(layer)
        .forEach((stroke, action) -> {
          boolean controlKey = stroke.modifiers().contains(CONTROL) && stroke.key() != KeyCode.TAB;
          if (action instanceof Delete || action == Command.NEW_LINE) {
            if (!controlKey) {
              normal.put(stroke, layer.action("nothing", () -> {}));
            }
          } else if (action != Command.TAB && !controlKey) {
            normal.put(stroke, action);
          }
        });
    normal.put(KeyStroke.of(KeyCode.R, CONTROL), layer.action("redo", () -> command(this::redo)));
    normal.put(
        KeyStroke.of(KeyCode.Z, SHORTCUT), layer.action("undo", () -> command(() -> undo(1))));
    normal.put(
        KeyStroke.of(KeyCode.Z, SHORTCUT, SHIFT), layer.action("redo", () -> command(this::redo)));
    normalKeys = Map.copyOf(normal);

    Map<KeyStroke, EditorAction> visual = new HashMap<>(normal);
    visual.put(KeyStroke.of(KeyCode.C, SHORTCUT), layer.action("copy", () -> typed("y")));
    visual.put(KeyStroke.of(KeyCode.X, SHORTCUT), layer.action("cut", () -> typed("d")));
    visualKeys = Map.copyOf(visual);
  }

  // State

  @Override
  Map<KeyStroke, EditorAction> keys() {
    return mode == KeyMode.INSERT ? insertKeys : mode.isVisual() ? visualKeys : normalKeys;
  }

  @Override
  KeyMode mode() {
    return mode;
  }

  @Override
  String pending() {
    return prompt.isEmpty() ? keys.toString() : prompt + line;
  }

  @Override
  boolean takesText() {
    return mode != KeyMode.INSERT;
  }

  @Override
  void start() {
    enter(KeyMode.NORMAL);
    selected(editor.selection());
  }

  @Override
  void stop() {
    cancel();
    layer.showCaret();
  }

  @Override
  void cancel() {
    endPrompt();
    forgetKeys();
    if (mode == KeyMode.INSERT) {
      endInsertion();
    } else if (mode.isVisual()) {
      leaveVisual(cursor);
    }
  }

  @Override
  void mousePressed() {
    endPrompt();
    forgetKeys();
  }

  private void enter(KeyMode next) {
    mode = next;
    editor.setBlockCaret(next == KeyMode.NORMAL);
  }

  /** The selection was changed by something else than a command of this class. */
  @Override
  void selected(Selection selection) {
    if (mode == KeyMode.INSERT) {
      if (editor.isSteppingOver()) {
        typedTo = typedTo.compareTo(selection.caret()) < 0 ? selection.caret() : typedTo;
      } else if (document.revision() == revision) {
        typedFrom = selection.caret();
        typedTo = typedFrom;
        movedWhileTyping = true;
      }
    } else if (selection.isEmpty()) {
      if (mode.isVisual()) {
        enter(KeyMode.NORMAL);
      }
    } else {
      forgetKeys();
      boolean forward = selection.anchor().compareTo(selection.caret()) < 0;
      anchor = forward ? selection.anchor() : text.before(selection.anchor());
      cursor = forward ? text.before(selection.caret()) : selection.caret();
      // A fold that closes over a selection of lines leaves a shorter one, still of lines.
      boolean lines =
          mode == KeyMode.VISUAL_LINE
              && selection.start().column() == 0
              && selection.end().equals(document.endOf(selection.end().line()));
      enter(lines ? KeyMode.VISUAL_LINE : KeyMode.VISUAL);
    }
  }

  @Override
  void changed(TextChange change) {
    revision = document.revision();
    if (mode == KeyMode.INSERT) {
      boolean around =
          change.start().compareTo(typedFrom) < 0 && change.oldEnd().compareTo(typedFrom) >= 0;
      typedFrom = around ? change.start() : change.moved(typedFrom, false);
      typedTo = change.moved(typedTo, true);
    }
  }

  private void forgetKeys() {
    keys.setLength(0);
    count = 0;
    operatorCount = 0;
    operator = "";
    waiting = "";
  }

  // Keys

  /** The few keys with Control that it has; the others stay those of the window. */
  @Override
  boolean takesControl(KeyStroke stroke) {
    return ESCAPES.contains(stroke) || keys().containsKey(stroke);
  }

  @Override
  boolean pressed(KeyStroke stroke) {
    if (!prompt.isEmpty()) {
      return pressedInPrompt(stroke);
    }
    layer.show("");
    boolean escape = ESCAPES.contains(stroke);
    if (mode == KeyMode.INSERT) {
      if (escape) {
        endInsertion();
      }
      return escape;
    }
    if (escape) {
      cancel();
      return true;
    }
    if (stroke.modifiers().contains(SHORTCUT)) {
      forgetKeys();
      return false;
    }
    if (stroke.modifiers().isEmpty()) {
      String key =
          switch (stroke.key()) {
            case LEFT -> "h";
            case RIGHT -> "l";
            case UP -> "k";
            case DOWN -> "j";
            case HOME -> "0";
            case END -> "$";
            default -> "";
          };
      if (!key.isEmpty()) {
        waiting = "";
        run(key);
        return true;
      }
      if (stroke.key() == KeyCode.ENTER && waiting.equals("r")) {
        run("\n");
        return true;
      }
    }
    if (editor.keys().action(stroke).isPresent()
        && !stroke.equals(KeyStroke.of(KeyCode.R, CONTROL))) {
      forgetKeys();
    }
    return false;
  }

  @Override
  void typed(String character) {
    if (prompt.isEmpty()) {
      run(character);
    } else {
      line += character;
      layer.show(prompt + line);
    }
  }

  /** Runs what is typed: the end of a command, or one more key of it. */
  private void run(String key) {
    keys.append(key);
    if (!goesOn(key)) {
      forgetKeys();
    }
  }

  /** Runs a command that is a key by itself, with the count typed before it. */
  private void command(Runnable command) {
    command.run();
    forgetKeys();
  }

  /** The counts before and after an operator multiply; 0 if there is none. */
  private int total() {
    return count == 0 && operatorCount == 0
        ? 0
        : (int) Math.min(MAX_COUNT, (long) times(count) * times(operatorCount));
  }

  private static int times(int count) {
    return VimText.times(count);
  }

  /** Takes a key; true if the command needs another one. */
  private boolean goesOn(String key) {
    if (!waiting.isEmpty()) {
      return answers(key);
    }
    char first = key.charAt(0);
    if (key.length() == 1 && (first == '0' ? count > 0 : first > '0' && first <= '9')) {
      count = Math.min(MAX_COUNT, count * 10 + first - '0');
      return true;
    }
    switch (key) {
      case "g", "f", "t" -> {
        waiting = key;
        return true;
      }
      case "i", "a" -> {
        if (!operator.isEmpty() || mode.isVisual()) {
          waiting = key;
          return true;
        }
      }
      case "d", "c", "y" -> {
        return operator(key);
      }
      default -> {}
    }
    VimMotion motion = text.motion(key, wanted());
    if (motion != null) {
      move(motion);
      return false;
    }
    return operator.isEmpty() && (mode.isVisual() ? visualCommand(key) : normalCommand(key));
  }

  private boolean answers(String key) {
    String before = waiting;
    waiting = "";
    switch (before) {
      case "g" -> {
        if (key.equals("g")) {
          move(text.motion("gg", wanted()));
        } else if (operator.isEmpty()) {
          layer.bound(List.of(before, key)).ifPresent(action -> action.perform(editor));
        }
      }
      case "f", "t" -> move(text.find(key, before.equals("t")));
      case "r" -> {
        if (mode.isVisual()) {
          if (!key.equals("\n")) {
            changeSelection((range, n) -> edits.replaceAll(range, key));
          }
        } else {
          change((from, n) -> edits.replaceCharacters(from, times(n), key));
        }
      }
      case "<", ">" ->
          layer.bound(List.of(before, key)).ifPresent(action -> action.perform(editor));
      default -> object(key, before.equals("a"));
    }
    return false;
  }

  private boolean operator(String key) {
    if (mode.isVisual()) {
      if (key.equals("y")) {
        VimRange range = selectedRange();
        edits.copy(range);
        leaveVisual(range.lines() ? new TextPoint(range.start().line(), 0) : range.start());
      } else if (key.equals("d")) {
        changeSelection((range, n) -> edits.delete(range));
      } else if (editor.isEditable()) {
        Function<TextPoint, VimRange> shape = shapeOfSelection();
        insert((from, n) -> clear(shape.apply(from)), null);
      }
      return false;
    }
    if (operator.isEmpty()) {
      operator = key;
      operatorCount = count;
      count = 0;
      return true;
    }
    if (operator.equals(key)) {
      operate((from, n) -> {
        int last = Lines.beside(document, from.line(), times(n) - 1);
        return VimRange.lines(from.line(), last);
      });
    }
    return false;
  }

  private boolean normalCommand(String key) {
    switch (key) {
      case "i" -> insert((from, n) -> place(caret()), (from, n) -> true);
      case "a" -> insert((from, n) -> place(text.after(caret())), (from, n) -> true);
      case "I" -> insert((from, n) -> place(startOfText(from)), (from, n) -> true);
      case "A" -> insert((from, n) -> place(document.endOf(from.line())), (from, n) -> true);
      case "o" -> insert((from, n) -> open(from, true), (from, n) -> open(from, true));
      case "O" -> insert((from, n) -> open(from, false), (from, n) -> open(from, true));
      case "x" ->
          change((from, n) -> {
            VimRange range = VimRange.characters(from, text.after(from, times(n)));
            return edits.delete(range);
          });
      case "p" -> change((from, n) -> edits.put(from, times(n), true));
      case "P" -> change((from, n) -> edits.put(from, times(n), false));
      case "J" -> change((from, n) -> edits.join(from, Math.max(2, n)));
      case "r" -> {
        waiting = "r";
        return true;
      }
      case "<", ">" -> {
        waiting = layer.begins(List.of(key)) ? key : "";
        return !waiting.isEmpty();
      }
      case "u" -> undo(times(total()));
      case "." -> repeat();
      case "v" -> beginVisual(KeyMode.VISUAL);
      case "V" -> beginVisual(KeyMode.VISUAL_LINE);
      default -> searchCommand(key);
    }
    return false;
  }

  private boolean visualCommand(String key) {
    switch (key) {
      case "x" -> operator("d");
      case "p", "P" -> changeSelection((range, n) -> edits.exchange(range, times(n)));
      case "J" -> {
        int lines = selectedRange().end().line() - selectedRange().start().line() + 1;
        changeSelection((range, n) -> edits.join(range.start(), Math.max(2, lines)));
      }
      case "r" -> {
        waiting = "r";
        return true;
      }
      case "v", "V" -> {
        KeyMode wanted = key.equals("v") ? KeyMode.VISUAL : KeyMode.VISUAL_LINE;
        if (mode == wanted) {
          leaveVisual(cursor);
        } else {
          enter(wanted);
          showSelection();
        }
      }
      default -> searchCommand(key);
    }
    return false;
  }

  // Movement

  /** The caret of the editor, which the mouse can put after the last character of a line. */
  private TextPoint caret() {
    return editor.selection().caret();
  }

  /** The character that commands begin at. */
  private TextPoint cursor() {
    return text.onCharacter(mode.isVisual() ? cursor : caret());
  }

  private int wanted() {
    TextPoint at = cursor();
    return at.equals(wantedAt) ? wantedColumn : at.column();
  }

  /** Moves, or gives what is moved over to the operator that waits. */
  private void move(VimMotion motion) {
    if (!operator.isEmpty()) {
      Use use = operator.equals("c") ? Use.CHANGE : Use.OPERATOR;
      operate((from, n) -> text.range(motion, from, n, use));
      return;
    }
    Target target = motion.from(cursor(), total(), Use.MOVE);
    if (target != null) {
      moveTo(text.onCharacter(target.to()));
      wantedAt = cursor();
      wantedColumn = target.wanted() < 0 ? wantedAt.column() : target.wanted();
    }
  }

  private void moveTo(TextPoint to) {
    if (mode.isVisual()) {
      cursor = to;
      showSelection();
    } else {
      editor.moveTo(to);
    }
  }

  // Visual modes

  private void beginVisual(KeyMode visual) {
    anchor = cursor();
    cursor = anchor;
    enter(visual);
    showSelection();
  }

  private void leaveVisual(TextPoint to) {
    enter(KeyMode.NORMAL);
    editor.moveTo(text.onCharacter(to));
  }

  private void showSelection() {
    boolean back = cursor.compareTo(anchor) < 0;
    TextPoint start = back ? cursor : anchor;
    TextPoint end = back ? anchor : cursor;
    if (mode == KeyMode.VISUAL_LINE) {
      start = new TextPoint(start.line(), 0);
      end = document.endOf(end.line());
    } else {
      end = text.after(end);
    }
    editor.select(back ? end : start, back ? start : end);
  }

  private VimRange selectedRange() {
    TextPoint start = editor.selection().start();
    TextPoint end = editor.selection().end();
    return mode == KeyMode.VISUAL_LINE
        ? VimRange.lines(start.line(), end.line())
        : VimRange.characters(start, end);
  }

  /** What an operator takes from another place, for as much text as is selected now. */
  private Function<TextPoint, VimRange> shapeOfSelection() {
    VimRange range = selectedRange();
    int lines = range.end().line() - range.start().line();
    int column = range.end().column();
    int characters = lines == 0 ? text.countBetween(range.start(), range.end()) : 0;
    leaveVisual(range.start());
    return from -> {
      int last = Math.min(from.line() + lines, document.lineCount() - 1);
      if (range.lines()) {
        return VimRange.lines(from.line(), last);
      }
      TextPoint end =
          lines == 0 ? text.after(from, characters) : document.clamp(new TextPoint(last, column));
      return VimRange.characters(from, end.compareTo(from) < 0 ? from : end);
    };
  }

  private interface RangeEdit {
    boolean of(VimRange range, int count);
  }

  private void changeSelection(RangeEdit edit) {
    if (editor.isEditable()) {
      Function<TextPoint, VimRange> shape = shapeOfSelection();
      change((from, n) -> edit.of(shape.apply(from), n));
    }
  }

  // Operators

  private interface Ranger {
    /** What the operator takes, or null for nothing. */
    VimRange from(TextPoint cursor, int count);
  }

  private void object(String key, boolean around) {
    if (operator.isEmpty()) {
      VimRange range = text.object(key, around, cursor(), total());
      if (range != null && !range.isEmpty()) {
        selectObject(range);
      }
    } else {
      operate((from, n) -> text.object(key, around, from, n));
    }
  }

  /** Selects a text object, or makes a selection of more than a character reach over it too. */
  private void selectObject(VimRange range) {
    if (range.lines()) {
      enter(KeyMode.VISUAL_LINE);
    }
    TextPoint start = editor.selection().start();
    boolean one = anchor.equals(cursor);
    anchor = one || range.start().compareTo(start) < 0 ? range.start() : start;
    cursor = range.lines() ? range.end() : text.before(range.end());
    showSelection();
  }

  private void operate(Ranger ranger) {
    switch (operator) {
      case "y" -> {
        TextPoint from = cursor();
        VimRange range = ranger.from(from, total());
        if (range != null) {
          edits.copy(range);
          TextPoint start = range.start();
          if (!range.lines()) {
            editor.moveTo(text.onCharacter(start));
          } else if (start.line() < from.line()) {
            editor.moveTo(text.onCharacter(new TextPoint(start.line(), from.column())));
          }
        }
      }
      case "d" ->
          change((from, n) -> {
            VimRange range = ranger.from(from, n);
            return range != null && edits.delete(range);
          });
      default -> insert((from, n) -> clear(ranger.from(from, n)), null);
    }
  }

  private boolean clear(VimRange range) {
    return range != null && edits.clear(range);
  }

  // Changes

  private void change(Edit edit) {
    if (editor.isEditable()) {
      Simple change = new Simple(edit, total());
      if (perform(change)) {
        last = change;
      }
    }
  }

  private boolean perform(Change change) {
    boolean[] done = {false};
    document.asOneStep(() -> {
      switch (change) {
        case Simple simple -> done[0] = simple.edit().at(cursor(), simple.count());
        case Insertion typing -> {
          done[0] = typing.opening().at(cursor(), typing.count());
          if (done[0]) {
            insertText(typing.typed());
            repeatTyped(typing);
            backOnCharacter();
          }
        }
      }
    });
    return done[0];
  }

  private void repeat() {
    if (last == null || !editor.isEditable()) {
      return;
    }
    int again = total();
    Change change =
        again == 0
            ? last
            : switch (last) {
              case Simple simple -> new Simple(simple.edit(), again);
              case Insertion typing ->
                  new Insertion(typing.opening(), again, typing.again(), typing.typed());
            };
    if (perform(change)) {
      last = change;
    }
  }

  private void undo(int steps) {
    travel(steps, editor::undo);
  }

  private void redo() {
    travel(times(total()), editor::redo);
  }

  private void travel(int steps, BooleanSupplier step) {
    boolean moved = false;
    for (int i = 0; i < steps && step.getAsBoolean(); i++) {
      moved = true;
    }
    if (moved) {
      leaveVisual(editor.selection().start());
    }
  }

  // Typing

  private void insert(Edit opening, Edit again) {
    if (!editor.isEditable()) {
      return;
    }
    document.beginStep();
    int times = total();
    if (!opening.at(cursor(), times)) {
      document.endStep();
      return;
    }
    insertion = new Insertion(opening, times, again, "");
    typedFrom = caret();
    typedTo = typedFrom;
    movedWhileTyping = false;
    revision = document.revision();
    enter(KeyMode.INSERT);
  }

  private void endInsertion() {
    TextPoint caret = caret();
    TextPoint end = document.clamp(typedTo.compareTo(caret) < 0 ? caret : typedTo);
    String typed = typedFrom.compareTo(end) < 0 ? document.text(typedFrom, end) : "";
    Insertion done =
        new Insertion(insertion.opening(), insertion.count(), insertion.again(), typed);
    enter(KeyMode.NORMAL);
    if (editor.isEditable() && !movedWhileTyping) {
      if (done.count() > 1 && done.again() != null) {
        editor.moveTo(end);
      }
      repeatTyped(done);
    }
    document.endStep();
    insertion = null;
    last = done;
    backOnCharacter();
  }

  private void repeatTyped(Insertion typing) {
    if (typing.again() != null && !typing.typed().isEmpty()) {
      for (int i = 1; i < typing.count(); i++) {
        if (!typing.again().at(caret(), 0)) {
          return;
        }
        insertText(typing.typed());
      }
    }
  }

  private void insertText(String typed) {
    TextPoint at = caret();
    if (editor.replace(at, at, typed)) {
      editor.moveTo(at.after(typed));
    }
  }

  /** The cursor goes back on the last character that was typed. */
  private void backOnCharacter() {
    TextPoint caret = caret();
    editor.moveTo(caret.column() > 0 ? text.before(caret) : caret);
  }

  private boolean place(TextPoint at) {
    editor.moveTo(at);
    return true;
  }

  private TextPoint startOfText(TextPoint at) {
    return new TextPoint(at.line(), Lines.indentation(document.line(at.line())));
  }

  private boolean open(TextPoint at, boolean below) {
    return edits.open(at, below);
  }

  // Search and the line of commands

  private void searchCommand(String key) {
    switch (key) {
      case "/", "?", ":" -> {
        prompt = key;
        line = "";
        layer.show(key);
      }
      case "n" -> search(searchedForward);
      case "N" -> search(!searchedForward);
      default -> {}
    }
  }

  private boolean pressedInPrompt(KeyStroke stroke) {
    if (ESCAPES.contains(stroke)) {
      endPrompt();
    } else if (stroke.equals(KeyStroke.of(KeyCode.V, SHORTCUT))) {
      typed(Prompts.clipboardLine());
    } else if (stroke.modifiers().contains(SHORTCUT)) {
      endPrompt();
      return false;
    } else if (stroke.key() == KeyCode.ENTER) {
      accept();
    } else if (stroke.key() == KeyCode.BACK_SPACE) {
      if (line.isEmpty()) {
        endPrompt();
      } else {
        line = line.substring(0, Boundaries.previousCluster(line, line.length()));
        layer.show(prompt + line);
      }
    } else {
      // Nothing else moves the caret behind the line; a key without a command writes in it, or is
      // the window's.
      return editor.keys().action(stroke).isPresent();
    }
    return true;
  }

  private void endPrompt() {
    prompt = "";
    line = "";
    layer.show("");
  }

  private void accept() {
    String asked = prompt;
    String typed = line;
    endPrompt();
    if (asked.equals(":")) {
      if (typed.strip().equals("w")) {
        layer.save();
      } else if (!typed.isBlank()) {
        layer.show(layer.messages().text("editor.command.unknown", typed));
      }
      return;
    }
    if (!typed.isEmpty()) {
      searched = typed;
    }
    searchedForward = asked.equals("/");
    search(searchedForward);
  }

  private void search(boolean forward) {
    if (searched.isEmpty()) {
      return;
    }
    TextPoint at = cursor();
    boolean wrapped = false;
    for (int i = 0; i < times(total()); i++) {
      Optional<Match> match =
          forward
              ? Search.forward(
                  document, searched, new TextPoint(at.line(), at.column() + 1), layer.searchCase())
              : Search.back(document, searched, at, layer.searchCase());
      if (match.isEmpty()) {
        layer.show(layer.messages().text("editor.search.none", searched));
        return;
      }
      at = match.get().start();
      wrapped |= match.get().wrapped();
    }
    moveTo(at);
    if (wrapped) {
      layer.show(layer.messages().text("editor.search.wrapped", searched));
    }
  }
}
