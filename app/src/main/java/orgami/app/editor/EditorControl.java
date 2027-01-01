package orgami.app.editor;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodHighlight;
import javafx.scene.input.InputMethodRequests;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;
import orgami.app.editor.EditorAction.Command;
import orgami.app.editor.LineStyler.StyledRange;
import orgami.app.editor.LineStyler.Touch;
import orgami.app.editor.Viewport.Place;
import orgami.app.editor.text.Boundaries;
import orgami.app.editor.text.EditKind;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextChange;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;
import orgami.app.i18n.Messages;
import orgami.app.platform.OperatingSystem;
import orgami.engine.preferences.EditorPreferences.LineNumbers;
import orgami.orgcore.tree.CheckboxState;

/**
 * A text editor for a {@link TextDocument}, without any knowledge of Org: what styles the lines,
 * what the keys do and which lines are folded is given from outside. To be used on the JavaFX
 * Application Thread.
 *
 * <p>The accessible text is the document; the name of the control for a screen reader goes in a
 * label or in {@code accessibleHelp}.
 */
public final class EditorControl extends Region {
  /**
   * Steps that are not of the text, and that an undo or a redo in it takes before its own: what
   * gave the text of the file to this node, and is undone where it was done.
   */
  public interface OuterSteps {
    OuterSteps NONE =
        new OuterSteps() {
          @Override
          public boolean canUndo() {
            return false;
          }

          @Override
          public boolean canRedo() {
            return false;
          }

          @Override
          public boolean undo() {
            return false;
          }

          @Override
          public boolean redo() {
            return false;
          }
        };

    boolean canUndo();

    boolean canRedo();

    /** Returns whether there was a step to undo; if so, the text keeps its own. */
    boolean undo();

    /** The same for a step to make again. */
    boolean redo();
  }

  private static final String STYLESHEET = "/orgami/app/editor/editor.css";
  private static final long BLINK_PERIOD = 530;
  private static final PseudoClass FIXED_WIDTH = PseudoClass.getPseudoClass("fixed-width");

  /** As in Emacs. */
  private static final int TAB_STOP = 8;

  private final Messages messages;
  private final TextDocument document = new TextDocument();
  private final ReadOnlyObjectWrapper<Selection> selection =
      new ReadOnlyObjectWrapper<>(this, "selection", Selection.START);
  private final BooleanProperty editable = new SimpleBooleanProperty(this, "editable", true);
  private final BooleanProperty wrapping = new SimpleBooleanProperty(this, "wrapping", true);
  private final Viewport viewport = new Viewport(document, new Displayed());
  private final MouseSelection mouse = new MouseSelection(this, viewport, document);
  private final EditorAccessibility accessibility =
      new EditorAccessibility(this, document, viewport);
  private final Ticker blink = new Ticker(BLINK_PERIOD, this::blink);

  /** What is told to a screen reader; replaced by the tests. */
  Consumer<AccessibleAttribute> announcer = this::notifyAccessibleAttributeChanged;

  private KeyTable keys = KeyTable.of(OperatingSystem.current());
  private Composition composition = Composition.NONE;

  private Runnable onComposed = () -> {};

  /** Whether an input method has committed the start of what it still composes. */
  private boolean clauseCommitted;

  /** Whether the caret stands after the character before it: see {@link Viewport.Place}. */
  private boolean upstream;

  /** Where the caret goes back to when it moves over a shorter line, or NaN. */
  private double wantedX = Double.NaN;

  private boolean blockCaret;
  private boolean caretBlinks = true;
  private boolean tabWritesSpaces;
  private boolean pairs;

  /** Whether the caret goes over a closing character that was typed: see {@link Pairs}. */
  private boolean steppingOver;

  /** Where the caret goes with the change that is made, if not after it; else null. */
  private TextPoint caretAfterChange;

  /** What the help of the control says of the line of the caret: see {@link #tellFold}. */
  private String foldAtCaret = "";

  /** Asked where a click of the primary button goes; it may take the click. */
  private Predicate<TextPoint> clickTaker = _ -> false;

  private Consumer<TextPoint> onClicked = _ -> {};

  private Predicate<TextPoint> commandClickTaker = _ -> false;

  /** Told of a click on the box or on the triangle of a line. */
  private IntConsumer signTaker = _ -> {};

  /** Told of a click on the state of a title. */
  private IntConsumer markTaker = _ -> {};

  /**
   * The selection that the lines have their marks shown for: the one there is, but the former one
   * while the button of the mouse is held, so that nothing moves under the pointer.
   */
  private Selection touching = Selection.START;

  private boolean held;

  /** Whether the text is written as on a page. */
  private boolean page;

  private UnaryOperator<String> pasteAs = text -> text;

  /** After a key that did something: the character that it types must not go in the text. */
  private boolean swallowTyped;

  /** Told of hidden lines that went with those that were selected: see {@link #tellHidden}. */
  private ObjIntConsumer<Boolean> onHidden = (_, _) -> {};

  /** Runs when an edit was not made: see {@link #refuses}. */
  private Runnable onRefused = () -> {};

  /** Runs after an undo or a redo over a text that came from the file. */
  private Runnable onReloadCrossed = () -> {};

  private ContextMenu menu;
  private Function<Optional<Point2D>, List<MenuItem>> menuItems = _ -> List.of();
  private OuterSteps outer = OuterSteps.NONE;

  private Supplier<List<MenuItem>> lastMenuItems = List::of;

  /** Shown under the text, or null. */
  private Region footer;

  public EditorControl(Messages messages) {
    this.messages = messages;
    getStyleClass().add("org-editor");
    pseudoClassStateChanged(FIXED_WIDTH, true);
    setFocusTraversable(true);
    setAccessibleRole(AccessibleRole.TEXT_AREA);
    setCursor(Cursor.TEXT);
    Rectangle clip = new Rectangle();
    clip.widthProperty().bind(widthProperty());
    clip.heightProperty().bind(heightProperty());
    setClip(clip);
    getChildren().add(viewport);

    document.addListener(this::follow);
    wrapping.subscribe(viewport::setWrapping);
    editable.addListener((property, old, now) -> {
      forgetComposition();
      viewport.invalidate();
      announcer.accept(AccessibleAttribute.EDITABLE);
    });
    focusedProperty().subscribe(this::showOrHideCaret);
    focusedProperty().addListener((_, _, _) -> viewport.invalidate());

    addEventHandler(KeyEvent.KEY_PRESSED, this::keyPressed);
    addEventHandler(KeyEvent.KEY_TYPED, this::keyTyped);
    addEventHandler(ScrollEvent.SCROLL, this::scrolled);
    addEventHandler(MouseEvent.MOUSE_PRESSED, mouse::pressed);
    addEventHandler(MouseEvent.MOUSE_DRAGGED, mouse::dragged);
    addEventHandler(MouseEvent.MOUSE_RELEASED, event -> mouse.released());
    addEventHandler(ContextMenuEvent.CONTEXT_MENU_REQUESTED, this::menuRequested);
    setOnInputMethodTextChanged(this::composed);
    setInputMethodRequests(new Requests());
  }

  /** The ages in sight, for the tests. */
  List<AgeLines.AgeNode> agesShown() {
    return viewport.agesShown();
  }

  /** What the viewport draws. */
  private final class Displayed implements Viewport.Model {
    @Override
    public Selection selection() {
      return selection.get();
    }

    @Override
    public boolean caretUpstream() {
      return upstream;
    }

    @Override
    public boolean blockCaret() {
      return blockCaret;
    }

    @Override
    public Composition composition() {
      return composition;
    }

    @Override
    public boolean focused() {
      return isFocused();
    }

    @Override
    public String describe(int line) {
      return foldText(line);
    }

    @Override
    public Touch touch(int line) {
      TextPoint start = touching.start();
      TextPoint end = touching.end();
      return line < start.line() || line > end.line()
          ? Touch.NONE
          : new Touch(true, columnOn(line, touching.anchor()), columnOn(line, touching.caret()));
    }

    private int columnOn(int line, TextPoint point) {
      return point.line() == line ? point.column() : -1;
    }

    @Override
    public String describe(int line, LineFrame.Sign sign) {
      return signText(line, sign);
    }

    @Override
    public void press(int line) {
      signTaker.accept(line);
    }

    @Override
    public void mark(int line) {
      markTaker.accept(line);
    }

    @Override
    public void open(int line) {
      unfold(line);
    }

    @Override
    public void showGap(int header) {
      unfold(header);
    }

    @Override
    public String text(String key, Object... arguments) {
      return messages.text(key, arguments);
    }

    @Override
    public String count(String key, long number) {
      return messages.count(key, number);
    }
  }

  // The document

  /** Shows a text from its start, and forgets the folds and the undo history. */
  public void load(String text) {
    load(text, null);
  }

  /**
   * Does the same for a part of a file.
   *
   * @param newLine what ends new lines, or null to take it from the text
   */
  public void load(String text, String newLine) {
    forgetComposition();
    viewport.setMarks(LineMarks.NONE);
    viewport.setAges(null);
    document.load(text, newLine);
    choose(Selection.START, false);
    viewport.scrollToTop();
  }

  /** The text as it is to be saved, without what is being composed. */
  public String text() {
    return document.text();
  }

  /**
   * The document that is shown. Its changes are displayed whoever makes them, except those of the
   * folds: use {@link #fold} and {@link #unfold}.
   */
  public TextDocument document() {
    return document;
  }

  private void follow(TextChange change) {
    // Whoever changes the text at the caret then says where it goes.
    Selection old = selection.get();
    setSelection(
        caretAfterChange != null
            ? Selection.at(caretAfterChange)
            : new Selection(
                document.clamp(change.moved(old.anchor(), true)),
                document.clamp(change.moved(old.caret(), true))));
    upstream = false;
    announcer.accept(AccessibleAttribute.TEXT);
  }

  /**
   * Replaces a range as one step of the undo history; the selection follows the text.
   *
   * @return false if nothing was done, because the text cannot be changed or because of a carriage
   *     return beside it
   */
  public boolean replace(TextPoint start, TextPoint end, String replacement) {
    if (!isEditable()) {
      return false;
    }
    TextPoint from = document.clamp(start);
    TextPoint to = document.clamp(end);
    if (refuses(from, to, replacement)) {
      return false;
    }
    document.replace(from, to, replacement, selection.get());
    return true;
  }

  /** What a sign before a line is, in words. */
  private String signText(int line, LineFrame.Sign sign) {
    String text = document.line(line).strip();
    return switch (sign) {
      case LineFrame.Box(CheckboxState state, _) ->
          messages.text(
              switch (state) {
                case EMPTY -> "page.box.empty";
                case CHECKED -> "page.box.checked";
                case PARTIAL -> "page.box.partial";
              },
              text.substring(text.indexOf(']') + 1).strip());
      case LineFrame.Triangle(int level) ->
          messages.text(
              document.foldOf(line).isPresent() ? "page.heading.folded" : "page.heading.unfolded",
              text.substring(text.indexOf(' ') + 1).strip(),
              level);
      case LineFrame.Task(boolean done, _, _) ->
          messages.text(
              done ? "page.task.unmark" : "page.task.mark",
              // After the stars and the keyword.
              text.replaceFirst("^\\S+\\s+\\S+\\s*", ""));
      default -> "";
    };
  }

  /** Hides the lines after {@code header} up to {@code last}. */
  public void fold(int header, int last) {
    document.fold(header, last);
    Selection old = selection.get();
    if (document.isHidden(old.anchor().line()) || document.isHidden(old.caret().line())) {
      setSelection(new Selection(outOfFolds(old.anchor()), outOfFolds(old.caret())));
      upstream = false;
    }
    viewport.invalidate();
    tellFold();
  }

  private TextPoint outOfFolds(TextPoint point) {
    return document.isHidden(point.line())
        ? document.endOf(document.lineOfRow(document.rowOfLine(point.line())))
        : point;
  }

  public void unfold(int header) {
    if (document.unfold(header)) {
      viewport.invalidate();
      tellFold();
    }
  }

  /** What the fold of a line hides, in words; empty if it has none. */
  private String foldText(int line) {
    OptionalInt last = document.foldOf(line);
    return last.isEmpty() ? "" : messages.count("editor.fold", last.getAsInt() - line);
  }

  /** Tells a screen reader that the line of the caret is folded, or no longer is. */
  private void tellFold() {
    String text = foldText(selection.get().caret().line());
    if (!text.equals(foldAtCaret)) {
      foldAtCaret = text;
      announcer.accept(AccessibleAttribute.HELP);
    }
  }

  // The marks of changes

  /**
   * Shows what changed in the text, or nothing with {@link LineMarks#NONE}. The marks follow the
   * lines while the text is written, until others are given; another text has none.
   *
   * @param marks made for the text as it is now
   */
  public void setMarks(LineMarks marks) {
    viewport.setMarks(marks);
  }

  public LineMarks marks() {
    return viewport.marks();
  }

  /**
   * Remembers the lines as they are now: the ages that {@link #setAges} shows next are those of
   * these lines, whatever is typed until then.
   */
  public void awaitAges() {
    viewport.awaitAges();
  }

  /**
   * Shows beside the text how old its lines are. They follow the lines while the text is written: a
   * line that is no more as it was has the age of what is typed at once, and nothing is asked for.
   * Another text has none.
   *
   * @param ages of the lines that {@link #awaitAges} has seen, which must have been called since
   *     the last ones
   */
  public void setAges(LineAges ages) {
    viewport.setAges(Objects.requireNonNull(ages));
  }

  /** Shows no ages any more, and waits for none. */
  public void clearAges() {
    viewport.setAges(null);
  }

  /** How old a line is said to be; empty while that is not shown. */
  public Optional<LineAges.Age> ageOf(int line) {
    return viewport.ageOf(line);
  }

  /**
   * Sets what the context menu has besides what every text has, after it.
   *
   * @param items is asked whenever the menu opens
   */
  public void setLastMenuItems(Supplier<List<MenuItem>> items) {
    lastMenuItems = Objects.requireNonNull(items);
  }

  /**
   * Hides long stretches of lines without change, with a few words in their place.
   *
   * @param stretches the last hidden line by the header, the line before the first hidden one
   * @param words says how many lines are hidden
   */
  public void foldUnchanged(NavigableMap<Integer, Integer> stretches, IntFunction<String> words) {
    TreeMap<Integer, LineMarks.Gap> gaps = new TreeMap<>();
    stretches.forEach((header, last) -> {
      document.fold(header, last);
      gaps.put(header, new LineMarks.Gap(last, words.apply(last - header)));
    });
    viewport.setMarks(viewport.marks().with(gaps));
    Selection old = selection.get();
    if (document.isHidden(old.anchor().line()) || document.isHidden(old.caret().line())) {
      setSelection(new Selection(outOfFolds(old.anchor()), outOfFolds(old.caret())));
      upstream = false;
    }
    viewport.followCaret();
    tellFold();
  }

  /** Shows the stretches again that {@link #foldUnchanged} has hidden. */
  public void unfoldUnchanged() {
    if (viewport.marks().gapHeaders().isEmpty()) {
      return;
    }
    for (int header : viewport.marks().gapHeaders()) {
      document.unfold(header);
    }
    viewport.setMarks(viewport.marks().with(new TreeMap<>()));
    viewport.followCaret();
    tellFold();
  }

  /** Has the caret at the start of a changed line, in sight with what was removed before it. */
  public void goToChange(int line) {
    choose(Selection.at(new TextPoint(line, 0)), false);
    viewport.showChange(line);
  }

  /** The passage that is displayed at a point of this node, if there is one. */
  public Optional<LineMarks.Removed> removedAt(double x, double y) {
    return viewport.removedAt(x, y);
  }

  /** The passages that are displayed before the line of the caret, or after the last one. */
  public List<LineMarks.Removed> removedAtCaret() {
    int line = selection.get().caret().line();
    List<LineMarks.Removed> before = viewport.marks().at(line).removed();
    return before.isEmpty() && line == document.lineCount() - 1
        ? viewport.marks().at(line + 1).removed()
        : before;
  }

  /** Opens the passages at the line of the caret, or closes them; false if none of them opens. */
  public boolean openRemovedAtCaret() {
    int line = selection.get().caret().line();
    return viewport.pressRemovedAt(line)
        || line == document.lineCount() - 1 && viewport.pressRemovedAt(line + 1);
  }

  /**
   * A range as it is displayed: with the lines that were removed inside it, each with its sign, and
   * for the whole text also those before its first line and after its last one. The lines of the
   * text that a fold hides are in it, but not what was removed among them. Without marks it is the
   * text of the range.
   */
  public String textAsShown(TextPoint start, TextPoint end) {
    if (!viewport.marks().isBetween()) {
      return document.text(start, end);
    }
    boolean whole = start.equals(TextPoint.START) && end.equals(document.end());
    StringBuilder text = new StringBuilder();
    TextPoint from = start;
    for (int line = start.line() + (whole ? 0 : 1); line <= end.line(); line++) {
      // A line whose first character is not in the range is not on the other side of them.
      boolean inside = whole || line < end.line() || end.column() > 0;
      List<String> removed = inside ? viewport.removedLinesBefore(line) : List.of();
      if (!removed.isEmpty()) {
        TextPoint here = new TextPoint(line, 0);
        text.append(document.text(from, here));
        removed.forEach(one -> text.append(one).append('\n'));
        from = here;
      }
    }
    text.append(document.text(from, end));
    List<String> after = whole ? viewport.removedLinesBefore(document.lineCount()) : List.of();
    for (String one : after) {
      if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') {
        text.append('\n');
      }
      text.append(one).append('\n');
    }
    return text.toString();
  }

  // Appearance and behaviour

  public BooleanProperty editableProperty() {
    return editable;
  }

  public boolean isEditable() {
    return editable.get();
  }

  /** Whether long lines go on below; otherwise the text scrolls sideways. */
  public BooleanProperty wrappingProperty() {
    return wrapping;
  }

  public void setStyler(LineStyler styler) {
    viewport.setStyler(styler);
  }

  /**
   * Has the text written as on a page: the styler says where its lines stand, and the control is as
   * high as they are, if there is room.
   *
   * @param head what is above the first line and is scrolled with it; null for nothing
   */
  public void setPage(boolean value, Region head) {
    if (page != value) {
      page = value;
      pseudoClassStateChanged(FIXED_WIDTH, !value);
    }
    viewport.setPage(value, head);
    requestLayout();
  }

  /**
   * Has the text of a page in a column in the middle.
   *
   * @param wide in units of the size of the text; 0 for all the width there is
   */
  public void setPageTextWidth(int wide) {
    viewport.setPageColumns(wide);
  }

  /** Sets what is told of a click on the box or on the triangle of a line, by its number. */
  public void setSignTaker(IntConsumer taker) {
    signTaker = taker;
  }

  void takeSign(int line) {
    signTaker.accept(line);
  }

  /** Sets what is told of a click on the state of a title, by the number of its line. */
  public void setMarkTaker(IntConsumer taker) {
    markTaker = taker;
  }

  void takeMark(int line) {
    markTaker.accept(line);
  }

  /** Has the line of the caret at a height of this node, as far as the text can be scrolled. */
  public void showCaretAt(double y) {
    viewport.showCaretAt(y);
  }

  /** Where the line of the caret is in this node, in sight or not. */
  public double caretY() {
    return viewport.caretY();
  }

  /** Has the lines keep their look while the button of the mouse is held. */
  void hold(boolean value) {
    held = value && page;
    if (!held && !touching.equals(selection.get())) {
      touching = selection.get();
      viewport.invalidate();
    }
  }

  /** Sets what gives the pictures below the lines; none at first. */
  public void setPictures(LinePictures pictures) {
    viewport.setPictures(pictures);
  }

  /** To be called when the styler or the pictures would be others for the same text. */
  public void restyle() {
    viewport.invalidate();
  }

  public KeyTable keys() {
    return keys;
  }

  /** Changes what the keys do, at once. */
  public void setKeys(KeyTable table) {
    keys = table;
    if (!table.typing()) {
      forgetComposition();
      viewport.invalidate();
    }
  }

  /** Shows the caret as a block over the next character instead of a bar. */
  public void setBlockCaret(boolean block) {
    blockCaret = block;
    viewport.invalidate();
  }

  /** Lets the caret blink or not. It never does where the system asks for less motion. */
  public void setCaretBlinks(boolean blinks) {
    caretBlinks = blinks;
    showOrHideCaret();
  }

  /** Has the key Tab write spaces up to the next tab stop, instead of a tab. */
  public void setTabWritesSpaces(boolean spaces) {
    tabWritesSpaces = spaces;
  }

  /** Has an opening bracket or quotation mark bring the closing one: see {@link Pairs}. */
  public void setPairs(boolean value) {
    pairs = value;
  }

  /**
   * Whether the caret moves now because a closing character was typed that was there already: it is
   * typing, and no motion.
   */
  public boolean isSteppingOver() {
    return steppingOver;
  }

  /**
   * Lays the text out in the middle, in lines of at most so many characters; 0 for the whole width.
   * It has no effect while long lines do not go on below.
   */
  public void setTextWidth(int characters) {
    viewport.setColumns(characters);
  }

  /** Numbers the lines beside the text. The numbers are no part of it. */
  public void setLineNumbers(LineNumbers shown) {
    viewport.setNumbers(shown);
  }

  /** Sets how many lines of the file are before the text, which their numbers count. */
  public void setLinesBefore(int lines) {
    viewport.setFirstNumber(lines);
  }

  /** The line that has a number, from 1: as it is shown, or else in the text. */
  public int lineNumbered(int number) {
    return number - 1 - (viewport.numbers() == LineNumbers.OFF ? 0 : viewport.firstNumber());
  }

  /** The number of a line, from 1: the inverse of {@link #lineNumbered}. */
  public int numberOf(int line) {
    return line + 1 - lineNumbered(1);
  }

  /** Gives the line of the caret another background, while the keyboard writes here. */
  public void setHighlightsCurrentLine(boolean highlights) {
    viewport.setCurrentLineHighlighted(highlights);
  }

  /** Shows a node under the text, which gets less room; null for none. */
  public void setFooter(Region node) {
    if (footer != node) {
      getChildren().remove(footer);
      footer = node;
      if (node != null) {
        getChildren().add(node);
      }
      requestLayout();
    }
  }

  /**
   * Sets what gets a click of the primary button without modifiers before the caret does, such as a
   * box to check. It answers whether it has used it; the caret then stays.
   */
  public void setClickTaker(Predicate<TextPoint> taker) {
    clickTaker = taker;
  }

  /**
   * Sets what is told how many hidden lines were copied, or removed if the first argument is true,
   * because the selection reached over a fold.
   */
  public void setOnHidden(ObjIntConsumer<Boolean> listener) {
    onHidden = listener;
  }

  /** To be called by whoever copies or removes a range that the user chose. */
  public void tellHidden(TextPoint start, TextPoint end, boolean removed) {
    int rows = document.rowOfLine(end.line()) - document.rowOfLine(start.line());
    int hidden = end.line() - start.line() - rows;
    if (hidden > 0) {
      onHidden.accept(removed, hidden);
    }
  }

  /** Sets what runs when an edit is not made because of a carriage return in the text. */
  public void setOnRefused(Runnable action) {
    onRefused = action;
  }

  /**
   * A carriage return that is a character of its line goes when the user deletes it, and never
   * unseen: no edit makes it a part of a line break.
   */
  private boolean refuses(TextPoint start, TextPoint end, String text) {
    boolean refused = document.endsLineWithReturn(start, end, text);
    if (refused) {
      onRefused.run();
    }
    return refused;
  }

  /**
   * Sets what runs after an undo or a redo that went over a text taken from the file: what is there
   * now is older than the file, or no longer.
   */
  public void setOnReloadCrossed(Runnable action) {
    onReloadCrossed = action;
  }

  boolean takesClick(TextPoint point) {
    return clickTaker.test(point);
  }

  /**
   * Sets what is told of a click without modifiers that placed the caret, once the button is up:
   * not if something was selected meanwhile.
   */
  public void setOnClicked(Consumer<TextPoint> action) {
    onClicked = action;
  }

  void clicked(TextPoint point) {
    onClicked.accept(point);
  }

  /**
   * Sets what gets a click with the shortcut key before the caret does, such as a link to follow.
   * It answers whether it has used it; the caret then stays.
   */
  public void setCommandClickTaker(Predicate<TextPoint> taker) {
    commandClickTaker = taker;
  }

  boolean takesCommandClick(TextPoint point) {
    return commandClickTaker.test(point);
  }

  /** Sets what a text of the clipboard becomes where it is pasted. */
  public void setPasteAs(UnaryOperator<String> becomes) {
    pasteAs = becomes;
  }

  /** Brings the caret in view, and returns what is drawn there, to open something beside it. */
  public Node caretPlace() {
    viewport.followCaret();
    viewport.refresh();
    return viewport.caretNode();
  }

  // Selection

  public Selection selection() {
    return selection.get();
  }

  public ReadOnlyObjectProperty<Selection> selectionProperty() {
    return selection.getReadOnlyProperty();
  }

  /** Selects a range and shows its caret, opening the folds that hide one of its ends. */
  public void select(TextPoint anchor, TextPoint caret) {
    choose(new Selection(anchor, caret), false);
  }

  public void moveTo(TextPoint point) {
    select(point, point);
  }

  public void selectAll() {
    choose(new Selection(TextPoint.START, document.end()), false);
  }

  /** Selects, and ends the step of the undo history that typing would continue. */
  void choose(Selection wanted, boolean caretUpstream) {
    document.seal();
    show(wanted, caretUpstream);
    viewport.followCaret();
  }

  /** Does the same without bringing the caret in view: it is under the pointer. */
  void chooseWhileScrolling(Selection wanted, boolean caretUpstream) {
    document.seal();
    show(wanted, caretUpstream);
    viewport.invalidate();
  }

  private void show(Selection wanted, boolean caretUpstream) {
    Selection inside = onClusters(wanted);
    document.reveal(inside.anchor().line());
    document.reveal(inside.caret().line());
    upstream = caretUpstream;
    wantedX = Double.NaN;
    setSelection(inside);
    tellFold();
    showOrHideCaret();
  }

  /** The selection in the document, and over whole clusters: the caret is never inside of one. */
  private Selection onClusters(Selection wanted) {
    TextPoint anchor = document.clamp(wanted.anchor());
    TextPoint caret = document.clamp(wanted.caret());
    boolean anchorFirst = anchor.compareTo(caret) < 0;
    return new Selection(
        onCluster(anchor, !anchorFirst), onCluster(caret, anchorFirst || anchor.equals(caret)));
  }

  private TextPoint onCluster(TextPoint point, boolean forward) {
    String line = document.line(point.line());
    int column = point.column();
    return new TextPoint(
        point.line(),
        forward ? Boundaries.snapForward(line, column) : Boundaries.snap(line, column));
  }

  private void setSelection(Selection value) {
    if (!value.equals(selection.get())) {
      selection.set(value);
      if (!held) {
        touching = value;
      }
      announcer.accept(AccessibleAttribute.SELECTION_START);
      announcer.accept(AccessibleAttribute.SELECTION_END);
      announcer.accept(AccessibleAttribute.CARET_OFFSET);
    }
  }

  /** Moves the caret, or only the end of the selection that it is at. */
  public void move(Motion motion, boolean extend) {
    Selection old = selection.get();
    if (!extend && !old.isEmpty()) {
      // The arrows go to the end of the selection they point to, not past it.
      if (motion == Motion.CHARACTER_BACK || motion == Motion.CHARACTER_FORWARD) {
        boolean back = motion == Motion.CHARACTER_BACK;
        choose(Selection.at(back ? old.start() : old.end()), false);
        return;
      }
    }
    double x = Double.NaN;
    if (isVertical(motion)) {
      x = Double.isNaN(wantedX) ? viewport.caretX() : wantedX;
    }
    Place place = placeOf(motion, x);
    if (motion == Motion.PAGE_UP || motion == Motion.PAGE_DOWN) {
      scrollByPages(motion == Motion.PAGE_UP ? -1 : 1);
    }
    choose(new Selection(extend ? old.anchor() : place.point(), place.point()), place.upstream());
    wantedX = x;
  }

  private static boolean isVertical(Motion motion) {
    return switch (motion) {
      case UP, DOWN, PAGE_UP, PAGE_DOWN -> true;
      default -> false;
    };
  }

  /** Where a motion goes from the caret. */
  public TextPoint target(Motion motion) {
    return placeOf(motion, isVertical(motion) ? viewport.caretX() : Double.NaN).point();
  }

  private Place placeOf(Motion motion, double x) {
    TextPoint caret = selection.get().caret();
    int line = caret.line();
    TextPoint point =
        switch (motion) {
          case CHARACTER_BACK -> characterBack(caret);
          case CHARACTER_FORWARD -> characterForward(caret);
          case WORD_BACK -> wordBack(caret);
          case WORD_FORWARD -> wordForward(caret);
          case LINE_START -> new TextPoint(line, 0);
          case LINE_END -> document.endOf(line);
          case LINE_BACK -> new TextPoint(caret.column() > 0 ? line : lineBeside(line, -1), 0);
          case LINE_FORWARD ->
              document.endOf(
                  caret.column() < document.line(line).length() ? line : lineBeside(line, 1));
          case DOCUMENT_START -> TextPoint.START;
          case DOCUMENT_END -> document.endOf(document.lineOfRow(document.rowCount() - 1));
          case UP, DOWN, PAGE_UP, PAGE_DOWN, VISUAL_LINE_START, VISUAL_LINE_END -> null;
        };
    if (point != null) {
      return new Place(point, false);
    }
    return switch (motion) {
      case UP -> viewport.vertically(caret, upstream, x, -1);
      case DOWN -> viewport.vertically(caret, upstream, x, 1);
      case PAGE_UP -> viewport.vertically(caret, upstream, x, -linesOfPage());
      case PAGE_DOWN -> viewport.vertically(caret, upstream, x, linesOfPage());
      case VISUAL_LINE_START -> viewport.edgeOfVisualLine(caret, upstream, false);
      default -> viewport.edgeOfVisualLine(caret, upstream, true);
    };
  }

  /** The lines of the screen that a page scrolls: all but one, to keep the thread. */
  private int linesOfPage() {
    return Math.max(1, (int) (viewport.textHeight() / viewport.lineHeight()) - 1);
  }

  /** The visible line before or after a visible one, or the same at the ends of the document. */
  private int lineBeside(int line, int rows) {
    int row = document.rowOfLine(line) + rows;
    return document.lineOfRow(Math.clamp(row, 0, document.rowCount() - 1));
  }

  private TextPoint characterBack(TextPoint from) {
    int line = from.line();
    if (from.column() > 0) {
      return new TextPoint(line, Boundaries.previousCluster(document.line(line), from.column()));
    }
    int before = lineBeside(line, -1);
    return before == line ? from : document.endOf(before);
  }

  private TextPoint characterForward(TextPoint from) {
    int line = from.line();
    if (from.column() < document.line(line).length()) {
      return new TextPoint(line, Boundaries.nextCluster(document.line(line), from.column()));
    }
    int after = lineBeside(line, 1);
    return after == line ? from : new TextPoint(after, 0);
  }

  private TextPoint wordBack(TextPoint from) {
    int line = from.line();
    int column = Boundaries.wordStart(document.line(line), from.column());
    while (column < 0) {
      int before = lineBeside(line, -1);
      if (before == line) {
        return TextPoint.START;
      }
      line = before;
      column = Boundaries.wordStart(document.line(line), document.line(line).length());
    }
    return new TextPoint(line, column);
  }

  private TextPoint wordForward(TextPoint from) {
    int line = from.line();
    int column = Boundaries.wordEnd(document.line(line), from.column());
    while (column < 0) {
      int after = lineBeside(line, 1);
      if (after == line) {
        return document.endOf(line);
      }
      line = after;
      column = Boundaries.wordEnd(document.line(line), 0);
    }
    return new TextPoint(line, column);
  }

  // Scrolling

  /** Scrolls down, or up for a negative number; the caret stays where it is in the text. */
  public void scrollByPixels(double pixels) {
    viewport.scrollBy(pixels);
  }

  public void scrollByLines(int lines) {
    viewport.scrollBy(lines * viewport.lineHeight());
  }

  public void scrollByPages(int pages) {
    scrollByLines(pages * linesOfPage());
  }

  private void scrolled(ScrollEvent event) {
    viewport.scrollBy(-event.getDeltaY());
    if (event.getDeltaX() != 0) {
      viewport.scrollByX(-event.getDeltaX());
    }
    event.consume();
  }

  // Editing: false when there is nothing to do or the editor is read-only

  /** Replaces the selection with characters typed; those that follow are undone together. */
  public boolean type(String text) {
    return pairs && isEditable() && typePaired(text) || edit(text, EditKind.TYPING);
  }

  /** Types a bracket or a quotation mark with its other one; false if it is typed alone. */
  private boolean typePaired(String text) {
    Selection old = selection.get();
    TextPoint start = old.start();
    TextPoint end = old.end();
    if (!old.isEmpty()) {
      String closing = Pairs.closing(text);
      if (closing.isEmpty()) {
        return false;
      }
      document.asOneStep(() -> {
        document.replace(end, end, closing, old);
        document.replace(start, start, text, old);
      });
      TextPoint from = start.after(text);
      TextPoint to = start.line() == end.line() ? end.after(text) : end;
      boolean forward = old.anchor().compareTo(old.caret()) < 0;
      choose(new Selection(forward ? from : to, forward ? to : from), false);
      return true;
    }
    String line = document.line(start.line());
    if (Pairs.stepsOver(text, line, start.column())) {
      steppingOver = true;
      try {
        choose(Selection.at(start.after(text)), false);
      } finally {
        steppingOver = false;
      }
      return true;
    }
    if (!Pairs.opens(text, line, start.column())) {
      return false;
    }
    document.seal();
    caretAfterChange = start.after(text);
    try {
      document.replace(start, start, text + Pairs.closing(text), old);
    } finally {
      caretAfterChange = null;
    }
    place(start.after(text));
    return true;
  }

  /** Writes what the key Tab writes, in place of the selection. */
  boolean typeTab() {
    if (!tabWritesSpaces) {
      return type("\t");
    }
    TextPoint start = selection.get().start();
    String before = document.line(start.line()).substring(0, start.column());
    int column = 0;
    for (int at = 0; at < before.length(); at = Boundaries.nextCluster(before, at)) {
      column += before.charAt(at) == '\t' ? TAB_STOP - column % TAB_STOP : 1;
    }
    return type(" ".repeat(TAB_STOP - column % TAB_STOP));
  }

  /** Begins a new line, which ends as the line that it is made from. */
  public boolean breakLine() {
    int line = selection.get().start().line();
    return edit(document.newLineAt(line), EditKind.OTHER);
  }

  private boolean edit(String text, EditKind kind) {
    if (!isEditable()) {
      return false;
    }
    Selection old = selection.get();
    if (refuses(old.start(), old.end(), text)) {
      return true;
    }
    if (!old.isEmpty()) {
      document.seal();
      tellHidden(old.start(), old.end(), true);
    }
    place(document.replace(old.start(), old.end(), text, old, kind));
    return true;
  }

  /** Puts the caret after an edit, without ending the step of the undo history. */
  private void place(TextPoint caret) {
    show(Selection.at(caret), false);
    viewport.followCaret();
  }

  /**
   * Deletes the selection, or up to where a motion goes. Hidden lines that are not selected are
   * never deleted: their fold opens instead.
   */
  public boolean delete(Motion motion) {
    if (!isEditable()) {
      return false;
    }
    Selection old = selection.get();
    if (!old.isEmpty()) {
      return edit("", EditKind.OTHER);
    }
    TextPoint caret = old.caret();
    if (pairs
        && motion == Motion.CHARACTER_BACK
        && Pairs.isBetween(document.line(caret.line()), caret.column())) {
      TextPoint before = new TextPoint(caret.line(), caret.column() - 1);
      TextPoint after = new TextPoint(caret.line(), caret.column() + 1);
      if (!refuses(before, after, "")) {
        document.seal();
        place(document.replace(before, after, "", old));
        return true;
      }
    }
    Selection range = new Selection(caret, target(motion));
    if (revealBetween(range.start().line(), range.end().line())) {
      viewport.followCaret();
      return true;
    }
    EditKind kind =
        switch (motion) {
          case CHARACTER_BACK -> EditKind.ERASING_BACK;
          case CHARACTER_FORWARD -> EditKind.ERASING_FORWARD;
          default -> EditKind.OTHER;
        };
    if (!range.isEmpty() && !refuses(range.start(), range.end(), "")) {
      place(document.replace(range.start(), range.end(), "", old, kind));
    }
    return true;
  }

  private boolean revealBetween(int first, int last) {
    boolean found = false;
    for (int line = first + 1; line < last; line++) {
      found |= document.reveal(line);
    }
    return found;
  }

  /** Copies the selection, with the plain line breaks that other applications expect. */
  public boolean copy() {
    Selection selected = selection.get();
    if (selected.isEmpty()) {
      return false;
    }
    tellHidden(selected.start(), selected.end(), false);
    return TextClipboard.put(textAsShown(selected.start(), selected.end()));
  }

  /** Does nothing if the text could not be copied. */
  public boolean cut() {
    return isEditable() && copy() && edit("", EditKind.OTHER);
  }

  /** Inserts the text of the clipboard; its lines end as the one that they go in. */
  public boolean paste() {
    Optional<String> text = isEditable() ? TextClipboard.text() : Optional.empty();
    return text.isPresent()
        && edit(withOwnLineBreaks(pasteAs.apply(TextClipboard.lines(text.get()))), EditKind.OTHER);
  }

  private String withOwnLineBreaks(String text) {
    return document.withOwnLineBreaks(text, selection.get().start().line());
  }

  public boolean undo() {
    return outer.undo() || undoText();
  }

  /** Undoes the last step of the text, whatever comes before those. */
  public boolean undoText() {
    return isEditable() && show(document.undo());
  }

  public boolean redo() {
    return outer.redo() || isEditable() && show(document.redo());
  }

  public boolean canUndo() {
    return outer.canUndo() || document.canUndo();
  }

  public boolean canRedo() {
    return outer.canRedo() || document.canRedo();
  }

  /** Sets the steps that come before those of the text. */
  public void setOuterSteps(OuterSteps steps) {
    outer = steps;
  }

  private boolean show(Optional<Selection> restored) {
    restored.ifPresent(value -> choose(value, false));
    if (restored.isPresent() && document.hasCrossedReload()) {
      onReloadCrossed.run();
    }
    return restored.isPresent();
  }

  // Keys

  private void keyPressed(KeyEvent event) {
    if (event.getTarget() != this) {
      // For a button in the head of a page.
      return;
    }
    if (isComposing() && event.getCode() == KeyCode.ESCAPE) {
      // The input method takes it as a rule. If it did not, the key is still for what it composes.
      forgetComposition();
      viewport.followCaret();
      swallowTyped = true;
      event.consume();
      return;
    }
    swallowTyped =
        keys.action(KeyStroke.of(event)).map(action -> action.perform(this)).orElse(false);
    if (swallowTyped) {
      event.consume();
    }
  }

  private void keyTyped(KeyEvent event) {
    if (event.getTarget() != this) {
      return;
    }
    String text = event.getCharacter();
    // Control and Alt together write a character on some keyboards; Alt alone does on macOS.
    boolean command = event.isMetaDown() || (event.isControlDown() && !event.isAltDown());
    boolean printable = !text.isEmpty() && text.charAt(0) >= ' ' && text.charAt(0) != 0x7f;
    if (swallowTyped || (printable && !command && keys.typing() && type(text))) {
      event.consume();
    }
  }

  // Menu

  /**
   * Has other commands first in the context menu.
   *
   * @param items makes them for the point of this node where the menu was asked for, or for the
   *     caret if there is none
   */
  public void setMenuItems(Function<Optional<Point2D>, List<MenuItem>> items) {
    menuItems = items;
  }

  /** The place of the text under a point of this node, or the nearest one. */
  public TextPoint textAt(double x, double y) {
    return viewport.placeAt(x, y).point();
  }

  private void menuRequested(ContextMenuEvent event) {
    if (menu == null) {
      menu = new ContextMenu();
    }
    menu.getItems()
        .setAll(
            item("command.undo", Command.UNDO, isEditable() && canUndo()),
            item("command.redo", Command.REDO, isEditable() && canRedo()),
            new SeparatorMenuItem(),
            item("menu.edit.cut", Command.CUT, isEditable() && !selection.get().isEmpty()),
            item("menu.edit.copy", Command.COPY, !selection.get().isEmpty()),
            item(
                "menu.edit.paste",
                Command.PASTE,
                isEditable() && Clipboard.getSystemClipboard().hasString()),
            new SeparatorMenuItem(),
            item("menu.edit.select-all", Command.SELECT_ALL, true));
    List<MenuItem> more = lastMenuItems.get();
    if (!more.isEmpty()) {
      menu.getItems().add(new SeparatorMenuItem());
      menu.getItems().addAll(more);
    }
    List<MenuItem> first =
        menuItems.apply(
            event.isKeyboardTrigger()
                ? Optional.empty()
                : Optional.of(new Point2D(event.getX(), event.getY())));
    if (!first.isEmpty()) {
      menu.getItems().add(0, new SeparatorMenuItem());
      menu.getItems().addAll(0, first);
    }
    double x = event.getScreenX();
    double y = event.getScreenY();
    if (event.isKeyboardTrigger()) {
      Rectangle2D bar = viewport.caretBounds();
      Point2D caret = localToScreen(bar.getMinX(), bar.getMaxY());
      x = caret.getX();
      y = caret.getY();
    }
    menu.show(this, x, y);
    event.consume();
  }

  private MenuItem item(String key, EditorAction action, boolean enabled) {
    MenuItem item = new MenuItem(messages.text(key));
    item.setId(action.id());
    item.setDisable(!enabled);
    item.setOnAction(event -> action.perform(this));
    return item;
  }

  ContextMenu menu() {
    return menu;
  }

  // Input methods

  /**
   * What dead keys, press-and-hold, the emoji picker and composition send. The composed text is
   * only displayed, after the selection if there is one; the committed text replaces the selection.
   * It is a step of the undo history if it was composed from several characters; a letter with its
   * accent goes with the word that is typed.
   */
  private void composed(InputMethodEvent event) {
    event.consume();
    Composition next = compositionOf(event);
    boolean several = clauseCommitted || isLong(composition.text()) || isLong(event.getCommitted());
    composition = Composition.NONE;
    if (isEditable() && keys.typing()) {
      if (!event.getCommitted().isEmpty()) {
        if (several && !clauseCommitted) {
          document.seal();
        }
        type(withOwnLineBreaks(event.getCommitted().replace("\r\n", "\n").replace('\r', '\n')));
        clauseCommitted = true;
      }
      composition = next;
    }
    if (next.isEmpty()) {
      if (several) {
        document.seal();
      }
      clauseCommitted = false;
      onComposed.run();
    }
    showOrHideCaret();
    viewport.followCaret();
  }

  /** Sets what runs when an input method has finished, or given up, what it composed. */
  public void setOnComposed(Runnable action) {
    onComposed = action;
  }

  private static boolean isLong(String text) {
    return Boundaries.nextCluster(text, 0) < text.length();
  }

  private void forgetComposition() {
    boolean composing = isComposing();
    composition = Composition.NONE;
    clauseCommitted = false;
    if (composing) {
      // Not now: the text may be about to be replaced.
      Platform.runLater(() -> onComposed.run());
    }
  }

  /** Whether an input method has a text that is not committed yet. */
  public boolean isComposing() {
    return !composition.isEmpty();
  }

  private static Composition compositionOf(InputMethodEvent event) {
    StringBuilder text = new StringBuilder();
    List<StyledRange> ranges = new ArrayList<>();
    for (InputMethodTextRun run : event.getComposed()) {
      int start = text.length();
      text.append(run.getText());
      InputMethodHighlight highlight = run.getHighlight();
      boolean chosen =
          highlight == InputMethodHighlight.SELECTED_RAW
              || highlight == InputMethodHighlight.SELECTED_CONVERTED;
      if (start < text.length()) {
        ranges.add(
            new StyledRange(
                start,
                text.length(),
                chosen ? List.of("composed", "composed-selected") : List.of("composed")));
      }
    }
    int caret = event.getCaretPosition();
    boolean known = caret >= 0 && caret <= text.length();
    return new Composition(text.toString(), known ? caret : text.length(), ranges);
  }

  private final class Requests implements InputMethodRequests {
    /** Below a character of the composed text: where the list of candidates goes. */
    @Override
    public Point2D getTextLocation(int offset) {
      Rectangle2D bar = viewport.composedBounds(offset);
      Point2D place = viewport.localToScreen(bar.getMinX(), bar.getMaxY());
      return place == null ? Point2D.ZERO : place;
    }

    @Override
    public int getLocationOffset(int x, int y) {
      return 0;
    }

    @Override
    public void cancelLatestCommittedText() {}

    @Override
    public String getSelectedText() {
      Selection selected = selection.get();
      return document.text(selected.start(), selected.end());
    }
  }

  // The caret

  boolean isInShowingWindow() {
    return getScene() != null
        && getScene().getWindow() != null
        && getScene().getWindow().isShowing();
  }

  /** Shows the caret for a whole period, then lets it blink; hides it without the focus. */
  private void showOrHideCaret() {
    viewport.caretNode().setVisible(isFocused());
    if (isFocused() && caretBlinks && !Platform.getPreferences().isReducedMotion()) {
      blink.restart();
    } else {
      blink.stop();
    }
  }

  private boolean blink() {
    if (!isFocused() || !isInShowingWindow()) {
      return false;
    }
    viewport.caretNode().setVisible(!viewport.caretNode().isVisible());
    return true;
  }

  // For the tests

  Viewport viewport() {
    return viewport;
  }

  boolean isBlinking() {
    return blink.isRunning();
  }

  boolean isScrollingByMouse() {
    return mouse.isScrolling();
  }

  // Accessibility

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    if (attribute == AccessibleAttribute.HELP && foldAtCaret != null && !foldAtCaret.isEmpty()) {
      Object help = super.queryAccessibleAttribute(attribute, parameters);
      return help == null ? foldAtCaret : foldAtCaret + " " + help;
    }
    return accessibility != null && EditorAccessibility.answers(attribute)
        ? accessibility.query(attribute, parameters)
        : super.queryAccessibleAttribute(attribute, parameters);
  }

  @Override
  public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
    switch (action) {
      case SET_TEXT_SELECTION -> {
        if (parameters.length == 2
            && parameters[0] instanceof Integer start
            && parameters[1] instanceof Integer end) {
          select(document.pointAt(start), document.pointAt(end));
        }
      }
      case SHOW_TEXT_RANGE -> {
        if (parameters.length > 0 && parameters[0] instanceof Integer start) {
          viewport.show(document.pointAt(start));
        }
      }
      default -> super.executeAccessibleAction(action, parameters);
    }
  }

  // Layout

  @Override
  public String getUserAgentStylesheet() {
    URL url = EditorControl.class.getResource(STYLESHEET);
    if (url == null) {
      throw new IllegalStateException("Missing stylesheet " + STYLESHEET);
    }
    return url.toExternalForm();
  }

  @Override
  protected void layoutChildren() {
    double below = footer == null ? 0 : footer.prefHeight(getWidth());
    double above = Math.max(0, getHeight() - below);
    viewport.resizeRelocate(0, 0, getWidth(), above);
    if (footer != null) {
      footer.resizeRelocate(0, above, getWidth(), below);
    }
    viewport.invalidateHere();
  }

  @Override
  public Orientation getContentBias() {
    return page ? Orientation.HORIZONTAL : null;
  }

  @Override
  protected double computePrefWidth(double height) {
    return 600;
  }

  @Override
  protected double computePrefHeight(double width) {
    return page && width > 0
        ? viewport.heightFor(width) + (footer == null ? 0 : footer.prefHeight(width))
        : 400;
  }
}
