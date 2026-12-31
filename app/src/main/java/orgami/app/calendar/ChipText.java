package orgami.app.calendar;

import javafx.scene.control.Label;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

/** A text of the calendar. Its description has no content: it never reaches a log. */
final class ChipText extends Label {
  private String measured = "";
  private Font measuredWith;
  private double widestWord;

  ChipText(String styleClass) {
    getStyleClass().add(styleClass);
    // The chip itself is the target of the mouse.
    setMouseTransparent(true);
    setManaged(false);
  }

  /** Returns the height of one line, whatever the text. */
  double lineHeight() {
    return Math.ceil(getFont().getSize() * 1.36);
  }

  double wantedWidth() {
    return getText().isEmpty() ? 0 : Math.ceil(prefWidth(-1));
  }

  /**
   * Returns the width of the first word with the sign that more follows; of a short text, its own.
   */
  double leastWidth() {
    String text = getText().strip();
    int end = 0;
    while (end < text.length() && !Character.isWhitespace(text.charAt(end))) {
      end++;
    }
    Text word = new Text(text.substring(0, end) + (end < text.length() ? "…" : ""));
    word.setFont(getFont());
    return Math.min(wantedWidth(), Math.ceil(word.getLayoutBounds().getWidth()));
  }

  /** Returns the width under which a text on several lines would be cut inside a word. */
  double widestWord() {
    if (!measured.equals(getText()) || !getFont().equals(measuredWith)) {
      measured = getText();
      measuredWith = getFont();
      widestWord = 0;
      Text word = new Text();
      word.setFont(measuredWith);
      for (String part : measured.split("\\s+")) {
        word.setText(part);
        widestWord = Math.max(widestWord, Math.ceil(word.getLayoutBounds().getWidth()));
      }
    }
    return widestWord;
  }

  @Override
  public String toString() {
    return "ChipText[length=" + getText().length() + "]";
  }
}
