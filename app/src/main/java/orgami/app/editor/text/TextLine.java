package orgami.app.editor.text;

/**
 * A line of a document, immutable. Two lines are equal only if they are the same object: a change
 * of the document replaces the objects of the lines it touches and keeps the others, so the object
 * tells whether what was made from a line is still good.
 */
public final class TextLine {
  private final String content;
  private final String ending;

  TextLine(String content, String ending) {
    this.content = content;
    this.ending = ending;
  }

  /** The characters of the line, without what ends it. */
  public String content() {
    return content;
  }

  /** {@code \n} or {@code \r\n}; empty for the last line of a document, and for that one only. */
  public String ending() {
    return ending;
  }

  /** The characters of the line with those that end it. */
  String whole() {
    return ending.isEmpty() ? content : content + ending;
  }

  int length() {
    return content.length() + ending.length();
  }

  /** Without the text, which never goes to a log. */
  @Override
  public String toString() {
    return "TextLine[length=" + content.length() + "]";
  }
}
