package orgami.app.editor.text;

/**
 * A replacement that was made in a document: what was from {@code start} to {@code oldEnd} is now
 * from {@code start} to {@code newEnd}. The lines from {@code start.line()} to {@code
 * newEnd.line()} are new objects; those before are untouched, those after only have another number.
 */
public record TextChange(TextPoint start, TextPoint oldEnd, TextPoint newEnd) {
  /** The number of lines that the document gained, negative if it lost some. */
  public int addedLines() {
    return newEnd.line() - oldEnd.line();
  }

  /**
   * Returns where a place of the old text is in the new one. A place inside what was replaced goes
   * to one of its ends.
   *
   * @param forward whether a place where text is inserted goes after this text
   */
  public TextPoint moved(TextPoint point, boolean forward) {
    int afterStart = point.compareTo(start);
    if (afterStart < 0) {
      return point;
    }
    int afterEnd = point.compareTo(oldEnd);
    if (afterEnd > 0) {
      return point.line() == oldEnd.line()
          ? new TextPoint(newEnd.line(), point.column() - oldEnd.column() + newEnd.column())
          : new TextPoint(point.line() + addedLines(), point.column());
    }
    if (afterStart == 0) {
      return forward && afterEnd == 0 ? newEnd : start;
    }
    return forward || afterEnd == 0 ? newEnd : start;
  }
}
