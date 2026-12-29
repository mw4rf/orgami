package orgami.app.editor.text;

/** A place that follows the text when the document changes, until {@link TextDocument#release}. */
public final class Mark {
  private final boolean forward;
  private TextPoint point;

  Mark(TextPoint point, boolean forward) {
    this.point = point;
    this.forward = forward;
  }

  void follow(TextChange change) {
    point = change.moved(point, forward);
  }

  TextPoint point() {
    return point;
  }
}
