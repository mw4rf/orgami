package orgami.app.controls;

import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

/**
 * A label that gives way where it has no room: it shows the longest of its texts that is not cut.
 * It wants the room of the first one, which is also what is said of it.
 */
public final class ShorterLabel extends Label {
  private List<String> forms = List.of("");

  public ShorterLabel(String styleClass) {
    getStyleClass().add(styleClass);
    setMinWidth(0);
  }

  /**
   * Sets the texts.
   *
   * @param texts at least one, the longest first
   */
  public void setForms(List<String> texts) {
    forms = List.copyOf(texts);
    setText(forms.getFirst());
    setAccessibleText(forms.getFirst());
    requestLayout();
  }

  @Override
  public void resize(double width, double height) {
    String text =
        forms.stream()
            .filter(form -> widthWith(form, super.computePrefWidth(-1)) <= width)
            .findFirst()
            .orElseGet(forms::getLast);
    if (!getText().equals(text)) {
      setText(text);
    }
    super.resize(width, height);
  }

  @Override
  protected double computePrefWidth(double height) {
    return widthWith(forms.getFirst(), super.computePrefWidth(height));
  }

  /**
   * Returns the width that a text wants.
   *
   * @param now what the text that is shown wants
   */
  private double widthWith(String text, double now) {
    return text.equals(getText())
        ? now
        : Math.ceil(now + widthOf(text, getFont()) - widthOf(getText(), getFont()));
  }

  private static double widthOf(String text, Font font) {
    Text words = new Text(text);
    words.setFont(font);
    return words.getLayoutBounds().getWidth();
  }
}
