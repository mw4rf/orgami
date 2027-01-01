package orgami.app.editor;

import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import orgami.app.editor.Viewport.Place;
import orgami.app.editor.text.Boundaries;
import orgami.app.editor.text.Selection;
import orgami.app.editor.text.TextDocument;
import orgami.app.editor.text.TextPoint;

/**
 * The selection by mouse: by character, by word after a double click, by line after a triple one,
 * which is by paragraph on a page. Held above or below the text, the pointer scrolls it, faster as
 * it is farther.
 */
final class MouseSelection {
  private static final long SCROLL_PERIOD = 30;

  private enum Unit {
    CHARACTER,
    WORD,
    LINE
  }

  private final EditorControl editor;
  private final Viewport viewport;
  private final TextDocument document;
  private final Ticker scroller = new Ticker(SCROLL_PERIOD, this::scroll);

  private Unit unit = Unit.CHARACTER;

  /** What the press selected, and stays selected whatever the direction of the drag. */
  private Selection origin;

  /** Where a click without modifiers has placed the caret, until the button is up; or null. */
  private TextPoint clicked;

  /** Where the last press was in the text; null if there is none. */
  private Place lastPress;

  private double x;
  private double y;

  MouseSelection(EditorControl editor, Viewport viewport, TextDocument document) {
    this.editor = editor;
    this.viewport = viewport;
    this.document = document;
  }

  void pressed(MouseEvent event) {
    if (viewport.isInHead(event.getTarget())) {
      return;
    }
    if (viewport.isOnScrollBar(event.getX(), event.getY())) {
      return;
    }
    editor.requestFocus();
    if (event.getButton() == MouseButton.PRIMARY && !isMenuClick(event)) {
      press(event);
    } else if (event.getButton() == MouseButton.SECONDARY || isMenuClick(event)) {
      Place place = viewport.placeAt(event.getX(), event.getY());
      Selection selection = editor.selection();
      boolean inside =
          place.point().compareTo(selection.start()) >= 0
              && place.point().compareTo(selection.end()) <= 0;
      if (!inside) {
        editor.choose(Selection.at(place.point()), place.upstream());
      }
    }
    event.consume();
  }

  /** Control and a click ask for the menu on macOS. Not the flag of the event: see TESTING.md. */
  private static boolean isMenuClick(MouseEvent event) {
    return event.isControlDown() && !event.isShortcutDown();
  }

  private void press(MouseEvent event) {
    clicked = null;
    int header = viewport.foldMarkAt(event.getX(), event.getY());
    if (header >= 0) {
      origin = null;
      editor.unfold(header);
      return;
    }
    if (viewport.pressMark(event.getX(), event.getY())) {
      origin = null;
      return;
    }
    int task = viewport.taskAt(event.getX(), event.getY());
    if (task >= 0) {
      origin = null;
      editor.takeMark(task);
      return;
    }
    int sign = viewport.signAt(event.getX(), event.getY());
    if (sign >= 0) {
      origin = null;
      editor.takeSign(sign);
      return;
    }
    Place place = viewport.placeAt(event.getX(), event.getY());
    if (viewport.isPage() && event.getClickCount() > 1 && lastPress != null) {
      // The marks that the first click has brought in sight have moved the text since.
      place = lastPress;
    }
    lastPress = place;
    boolean plain =
        !(event.isShiftDown()
            || event.isAltDown()
            || event.isControlDown()
            || event.isShortcutDown());
    if (plain && editor.takesClick(place.point())) {
      origin = null;
      return;
    }
    boolean follow =
        event.isShortcutDown()
            && !event.isShiftDown()
            && !event.isAltDown()
            && event.getClickCount() <= 1;
    if (follow && editor.takesCommandClick(place.point())) {
      origin = null;
      return;
    }
    editor.hold(true);
    unit =
        switch (event.getClickCount()) {
          case 0, 1 -> Unit.CHARACTER;
          case 2 -> Unit.WORD;
          default -> Unit.LINE;
        };
    if (event.isShiftDown()) {
      origin = Selection.at(editor.selection().anchor());
      extendTo(place);
    } else {
      origin = around(place.point());
      clicked = plain && unit == Unit.CHARACTER ? place.point() : null;
      editor.choose(origin, unit == Unit.CHARACTER && place.upstream());
    }
  }

  void dragged(MouseEvent event) {
    if (origin != null && event.isPrimaryButtonDown()) {
      x = event.getX();
      y = event.getY();
      extendTo(viewport.placeAt(x, y));
      if (outside() == 0) {
        scroller.stop();
      } else if (!scroller.isRunning()) {
        scroller.restart();
      }
      event.consume();
    }
  }

  void released() {
    origin = null;
    editor.hold(false);
    scroller.stop();
    TextPoint point = clicked;
    clicked = null;
    if (point != null && editor.selection().equals(Selection.at(point))) {
      editor.clicked(point);
    }
  }

  boolean isScrolling() {
    return scroller.isRunning();
  }

  /** How far the pointer is above the text (negative) or below it. */
  private double outside() {
    return y < 0 ? y : Math.max(0, y - viewport.textHeight());
  }

  private boolean scroll() {
    if (origin == null || outside() == 0 || !editor.isInShowingWindow()) {
      return false;
    }
    viewport.scrollBy(Math.clamp(outside() / 2, -100, 100));
    extendTo(viewport.placeAt(x, Math.clamp(y, 0, viewport.textHeight() - 1)));
    return true;
  }

  private void extendTo(Place place) {
    Selection reached = around(place.point());
    boolean back = reached.start().compareTo(origin.start()) < 0;
    editor.chooseWhileScrolling(
        back
            ? new Selection(origin.end(), reached.start())
            : new Selection(origin.start(), max(reached.end(), origin.end())),
        unit == Unit.CHARACTER && place.upstream());
  }

  private static TextPoint max(TextPoint a, TextPoint b) {
    return a.compareTo(b) < 0 ? b : a;
  }

  /** What one unit selects at a place. */
  private Selection around(TextPoint point) {
    int line = point.line();
    return switch (unit) {
      case CHARACTER -> Selection.at(point);
      case WORD -> {
        Boundaries.Range word = Boundaries.wordAt(document.line(line), point.column());
        yield new Selection(new TextPoint(line, word.start()), new TextPoint(line, word.end()));
      }
      case LINE -> {
        // With its line break, but never with the lines that its fold hides. On a page it is all
        // that is drawn as one text.
        int first = viewport.firstLineWith(line);
        int last = viewport.lastLineWith(line);
        boolean alone = last == document.lineCount() - 1 || document.foldOf(last).isPresent();
        yield new Selection(
            new TextPoint(first, 0), alone ? document.endOf(last) : new TextPoint(last + 1, 0));
      }
    };
  }
}
