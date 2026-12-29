package orgami.app.calendar;

import javafx.scene.control.Label;

/** A text of the calendar. Its description has no content: it never reaches a log. */
final class ChipText extends Label {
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

  @Override
  public String toString() {
    return "ChipText[length=" + getText().length() + "]";
  }
}
