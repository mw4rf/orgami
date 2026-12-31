package orgami.app.editor.keys;

import static orgami.app.editor.KeyStroke.Modifier.ALT;
import static orgami.app.editor.KeyStroke.Modifier.CONTROL;
import static orgami.app.editor.KeyStroke.Modifier.SHIFT;
import static orgami.app.editor.KeyStroke.Modifier.SHORTCUT;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javafx.scene.input.KeyCode;
import orgami.app.editor.EditorAction;
import orgami.app.editor.EditorAction.Move;
import orgami.app.editor.KeyStroke;
import orgami.app.editor.KeyTable;
import orgami.app.editor.Motion;
import orgami.app.editor.text.Mark;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextPoint;

/**
 * Keys in the manner of Emacs, over those of the system. Meta is Option, or Alt: with a key that
 * the profile binds it is a command, with any other it writes its character.
 */
final class EmacsProfile extends Profile {
  private final Kills kills;
  private final Map<KeyStroke, EditorAction> keys;

  /** The other end of the region, or null before the first one. */
  private Mark mark;

  /** Whether the region is shown, and grows with the motions. */
  private boolean marking;

  /** After C-x. */
  private boolean prefix;

  /** The keys of a command added by {@link KeyLayer#bind} that is not complete, C-c first. */
  private final List<String> sequence = new ArrayList<>();

  /** While something is searched, else null. */
  private IncrementalSearch search;

  private String lastSearched = "";

  EmacsProfile(KeyLayer layer) {
    super(layer);
    kills = new Kills(editor, layer.ring());
    keys = Map.copyOf(table());
  }

  private Map<KeyStroke, EditorAction> table() {
    Map<KeyStroke, EditorAction> all = new HashMap<>(MacProfile.base(layer));
    // Those that macOS has from Emacs.
    KeyTable.macos()
        .actions()
        .forEach((stroke, action) -> {
          if (stroke.modifiers().contains(CONTROL)) {
            all.put(stroke, action);
          }
        });
    all.putAll(MacProfile.added(layer, kills));
    if (!layer.system().hasCommandKey()) {
      // Emacs has no key with Shift of its own here: those stay the shortcuts of the window.
      all.keySet()
          .removeIf(stroke ->
              stroke.key().isLetterKey() && stroke.modifiers().containsAll(Set.of(CONTROL, SHIFT)));
    }
    all.replaceAll((stroke, action) ->
        action instanceof Move(Motion motion, boolean extend) && !extend ? move(motion) : action);

    all.put(KeyStroke.of(KeyCode.F, ALT), move(Motion.WORD_FORWARD));
    all.put(KeyStroke.of(KeyCode.B, ALT), move(Motion.WORD_BACK));
    all.put(KeyStroke.of(KeyCode.V, ALT), move(Motion.PAGE_UP));
    // On a Mac the system has these; Emacs has them everywhere.
    all.put(KeyStroke.of(KeyCode.RIGHT, ALT), move(Motion.WORD_FORWARD));
    all.put(KeyStroke.of(KeyCode.LEFT, ALT), move(Motion.WORD_BACK));
    all.put(KeyStroke.of(KeyCode.RIGHT, ALT, SHIFT), new Move(Motion.WORD_FORWARD, true));
    all.put(KeyStroke.of(KeyCode.LEFT, ALT, SHIFT), new Move(Motion.WORD_BACK, true));
    EditorAction start = far("beginning-of-buffer", Motion.DOCUMENT_START);
    EditorAction end = far("end-of-buffer", Motion.DOCUMENT_END);
    all.put(KeyStroke.of(KeyCode.COMMA, ALT, SHIFT), start);
    all.put(KeyStroke.of(KeyCode.PERIOD, ALT, SHIFT), end);
    // Where < and > are on a key of their own, as on most European keyboards.
    all.put(KeyStroke.of(KeyCode.LESS, ALT), start);
    all.put(KeyStroke.of(KeyCode.LESS, ALT, SHIFT), end);
    EditorAction back = layer.action("backward-paragraph", () -> moveByParagraph(false));
    EditorAction forward = layer.action("forward-paragraph", () -> moveByParagraph(true));
    all.put(KeyStroke.of(KeyCode.OPEN_BRACKET, ALT, SHIFT), back);
    all.put(KeyStroke.of(KeyCode.CLOSE_BRACKET, ALT, SHIFT), forward);
    all.put(KeyStroke.of(KeyCode.UP, CONTROL), back);
    all.put(KeyStroke.of(KeyCode.DOWN, CONTROL), forward);

    all.put(KeyStroke.of(KeyCode.D, ALT), layer.action("kill-word", () -> kills.killWord(false)));
    all.put(
        KeyStroke.of(KeyCode.BACK_SPACE, ALT),
        layer.action("backward-kill-word", () -> kills.killWord(true)));
    all.put(KeyStroke.of(KeyCode.W, CONTROL), layer.action("kill-region", this::killRegion));
    all.put(KeyStroke.of(KeyCode.W, ALT), layer.action("copy-region", this::copyRegion));
    all.put(KeyStroke.of(KeyCode.Y, CONTROL), layer.action("yank", this::yank));
    all.put(KeyStroke.of(KeyCode.Y, ALT), layer.action("yank-pop", kills::yankOlder));
    all.put(KeyStroke.of(KeyCode.T, ALT), layer.action("transpose-words", kills::transposeWords));

    all.put(KeyStroke.of(KeyCode.SPACE, CONTROL), layer.action("set-mark", this::setMark));
    all.put(KeyStroke.of(KeyCode.G, CONTROL), layer.action("quit", this::quit));
    all.put(KeyStroke.of(KeyCode.X, CONTROL), layer.action("prefix", () -> prefix = true));
    all.put(KeyStroke.of(KeyCode.S, CONTROL), layer.action("search", () -> search(true)));
    all.put(KeyStroke.of(KeyCode.R, CONTROL), layer.action("search-back", () -> search(false)));

    EditorAction undo = layer.action("undo", this::undo);
    all.put(KeyStroke.of(KeyCode.SLASH, CONTROL), undo);
    all.put(KeyStroke.of(KeyCode.MINUS, CONTROL, SHIFT), undo);
    all.put(KeyStroke.of(KeyCode.UNDERSCORE, CONTROL), undo);
    all.put(KeyStroke.of(KeyCode.UNDERSCORE, CONTROL, SHIFT), undo);
    return all;
  }

  @Override
  Map<KeyStroke, EditorAction> keys() {
    return keys;
  }

  @Override
  String pending() {
    return prefix ? "C-x" : String.join(" ", sequence);
  }

  @Override
  boolean takesText() {
    return prefix || search != null || !sequence.isEmpty();
  }

  @Override
  void stop() {
    cancel();
    if (mark != null) {
      document.release(mark);
      mark = null;
    }
  }

  @Override
  void cancel() {
    prefix = false;
    sequence.clear();
    marking = false;
    if (search != null) {
      endSearch();
    }
    kills.forget();
  }

  @Override
  void mousePressed() {
    cancel();
  }

  /** The region stays where it is in the text, but is no longer shown after an edit. */
  @Override
  void changed(TextChange change) {
    marking = false;
  }

  // Keys that depend on those before

  @Override
  boolean takesControl(KeyStroke stroke) {
    return stroke.modifiers().contains(CONTROL);
  }

  @Override
  boolean pressed(KeyStroke stroke) {
    kills.nextCommand();
    if (search != null && pressedInSearch(stroke)) {
      return true;
    }
    if (!sequence.isEmpty()) {
      return pressedInSequence(stroke);
    }
    if (prefix) {
      prefix = false;
      if (stroke.modifiers().contains(SHORTCUT)) {
        return false;
      }
      if (stroke.equals(KeyStroke.of(KeyCode.X, CONTROL))) {
        exchangePointAndMark();
      } else if (stroke.equals(KeyStroke.of(KeyCode.U))) {
        undo();
      } else if (stroke.equals(KeyStroke.of(KeyCode.S, CONTROL))) {
        layer.save();
      }
      return true;
    }
    if (stroke.equals(KeyStroke.of(KeyCode.ESCAPE)) && marking) {
      quit();
      return true;
    }
    return stroke.modifiers().contains(CONTROL)
        && layer.begins(List.of(name(stroke)))
        && goOn(name(stroke));
  }

  private boolean pressedInSequence(KeyStroke stroke) {
    if (stroke.modifiers().contains(SHORTCUT)) {
      sequence.clear();
      return false;
    }
    String name = name(stroke);
    // Any other key is told by the character that it types, wherever the keyboard has it.
    return !name.isEmpty() && goOn(name);
  }

  /** The name of a key that writes nothing; empty for the others. */
  private String name(KeyStroke stroke) {
    if (stroke.modifiers().contains(CONTROL) && !stroke.modifiers().contains(ALT)) {
      return "C-" + stroke.key().getName().toLowerCase(Locale.ROOT);
    }
    if (stroke.key() == KeyCode.ENTER) {
      return "RET";
    }
    boolean writes = !keys.containsKey(stroke) && stroke.key() != KeyCode.ESCAPE;
    return writes ? "" : stroke.key().getName();
  }

  /** Runs the command that a key completes, waits for the next key, or forgets them all. */
  private boolean goOn(String key) {
    sequence.add(key);
    List<String> typed = List.copyOf(sequence);
    if (!layer.begins(typed)) {
      sequence.clear();
      layer.bound(typed).ifPresent(action -> action.perform(editor));
    }
    return true;
  }

  /** A character of a sequence or of a search, or a dead key after C-x. */
  @Override
  void typed(String character) {
    if (search != null) {
      search.type(character);
      showSearch();
    } else if (!sequence.isEmpty()) {
      goOn(character);
    } else {
      prefix = false;
    }
  }

  // Movement

  private EditorAction move(Motion motion) {
    return layer.action(new Move(motion, false).id(), () -> editor.move(motion, marking));
  }

  /** A long way, from which C-x C-x comes back. */
  private EditorAction far(String id, Motion motion) {
    return layer.action(
        id,
        () -> {
          if (!marking) {
            putMark(editor.selection().caret());
          }
          editor.move(motion, marking);
        });
  }

  private void moveByParagraph(boolean forward) {
    TextPoint caret = editor.selection().caret();
    TextPoint to = Lines.paragraph(document, caret, forward, document.lineCount() - 1, true);
    editor.select(marking ? editor.selection().anchor() : to, to);
  }

  // Region

  private void putMark(TextPoint point) {
    if (mark != null) {
      document.release(mark);
    }
    mark = document.mark(point, false);
  }

  private void setMark() {
    TextPoint caret = editor.selection().caret();
    putMark(caret);
    editor.moveTo(caret);
    marking = true;
  }

  private void hideRegion() {
    marking = false;
    editor.moveTo(editor.selection().caret());
  }

  private void quit() {
    prefix = false;
    sequence.clear();
    hideRegion();
  }

  /** What is selected, by whatever means, else from the mark to the caret. */
  private Selection region() {
    Selection selection = editor.selection();
    return selection.isEmpty() && mark != null
        ? new Selection(document.pointOf(mark), selection.caret())
        : selection;
  }

  private void killRegion() {
    Selection region = region();
    kills.killRange(region.start(), region.end(), region.caret().equals(region.start()));
  }

  private void copyRegion() {
    Selection region = region();
    kills.copy(region.start(), region.end());
    hideRegion();
  }

  private void exchangePointAndMark() {
    Selection region = region();
    if (mark != null || !region.isEmpty()) {
      putMark(region.caret());
      editor.select(region.caret(), region.anchor());
      marking = true;
    }
  }

  // Editing

  private void yank() {
    kills.yank().ifPresent(this::putMark);
  }

  private void undo() {
    editor.undo();
    editor.moveTo(editor.selection().caret());
  }

  // Search

  private void search(boolean forward) {
    search =
        new IncrementalSearch(
            document, editor.selection().caret(), forward, lastSearched, layer.searchCase());
    showSearch();
  }

  private boolean pressedInSearch(KeyStroke stroke) {
    if (stroke.equals(KeyStroke.of(KeyCode.S, CONTROL))) {
      search.again(true);
    } else if (stroke.equals(KeyStroke.of(KeyCode.R, CONTROL))) {
      search.again(false);
    } else if (stroke.key() == KeyCode.BACK_SPACE && !stroke.modifiers().contains(SHORTCUT)) {
      search.shorten();
    } else if (stroke.equals(KeyStroke.of(KeyCode.V, SHORTCUT))) {
      search.type(Prompts.clipboardLine());
    } else if (stroke.equals(KeyStroke.of(KeyCode.G, CONTROL))) {
      search.giveUp();
      endSearch();
      return true;
    } else if (stroke.equals(KeyStroke.of(KeyCode.ENTER))
        || stroke.equals(KeyStroke.of(KeyCode.ESCAPE))) {
      endSearch();
      return true;
    } else {
      boolean command =
          keys.containsKey(stroke)
              || layer.isBound(stroke)
              || stroke.modifiers().contains(SHORTCUT)
              // With Alt, it writes a character on some keyboards.
              || (stroke.modifiers().contains(CONTROL) && !stroke.modifiers().contains(ALT));
      if (command) {
        endSearch();
      }
      return false;
    }
    showSearch();
    return true;
  }

  private void showSearch() {
    TextPoint from = search.origin();
    if (search.found()) {
      editor.select(search.otherEnd(), search.point());
    } else {
      select(from);
    }
    String key =
        search.failed()
            ? "editor.search.none"
            : search.wrapped()
                ? "editor.search.wrapped"
                : search.isForward() ? "editor.search.forward" : "editor.search.back";
    layer.show(layer.messages().text(key, search.text()));
  }

  private void select(TextPoint caret) {
    editor.select(marking && mark != null ? document.pointOf(mark) : caret, caret);
  }

  /** Leaves the caret at the match, and the mark where the search began. */
  private void endSearch() {
    TextPoint point = search.found() ? search.point() : search.origin();
    if (!search.text().isEmpty()) {
      lastSearched = search.text();
    }
    if (!marking && !point.equals(search.origin())) {
      putMark(search.origin());
    }
    search = null;
    select(point);
    layer.show("");
  }
}
