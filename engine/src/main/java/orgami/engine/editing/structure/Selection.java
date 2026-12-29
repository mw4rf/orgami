package orgami.engine.editing.structure;

/**
 * A caret and the other end of the selection, in UTF-16 units from the start of the text of the
 * editor. Nothing is selected when they are equal.
 */
public record Selection(int anchor, int caret) {
  public Selection {
    if (anchor < 0 || caret < 0) {
      throw new IllegalArgumentException("not a place: " + anchor + ", " + caret);
    }
  }

  public static Selection at(int caret) {
    return new Selection(caret, caret);
  }

  public boolean isEmpty() {
    return anchor == caret;
  }

  public int start() {
    return Math.min(anchor, caret);
  }

  public int end() {
    return Math.max(anchor, caret);
  }
}
