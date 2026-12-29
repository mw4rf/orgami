package orgami.app.editor.text;

/**
 * A range of a document and the end of it that moves.
 *
 * @param anchor where the selection began, on either side of the caret
 * @param caret where the text goes; equal to {@code anchor} when nothing is selected
 */
public record Selection(TextPoint anchor, TextPoint caret) {
  public static final Selection START = at(TextPoint.START);

  public static Selection at(TextPoint point) {
    return new Selection(point, point);
  }

  public TextPoint start() {
    return anchor.compareTo(caret) < 0 ? anchor : caret;
  }

  public TextPoint end() {
    return anchor.compareTo(caret) < 0 ? caret : anchor;
  }

  public boolean isEmpty() {
    return anchor.equals(caret);
  }
}
