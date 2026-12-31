package orgami.app.calendar;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;

/** The name of a day above its column. */
final class DayHeading extends Region {
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");
  private static final PseudoClass CURSOR = PseudoClass.getPseudoClass("cursor");
  private static final PseudoClass UNNAMED = PseudoClass.getPseudoClass("unnamed");
  private static final double PADDING = 6;

  /** How much of the date is said, the longest first. */
  enum Form {
    FULL,
    SHORT,
    NUMBER
  }

  private final Messages messages;
  private final Label text = new Label();
  private final Map<Form, String> texts = new EnumMap<>(Form.class);

  DayHeading(Messages messages) {
    this.messages = messages;
    getStyleClass().add("day-heading");
    text.getStyleClass().add("day-heading-text");
    text.setManaged(false);
    // The day of today is bold, which the style says after the first layout.
    text.fontProperty().addListener(_ -> requestLayout());
    setManaged(false);
    setAccessibleRole(AccessibleRole.TEXT);
    getChildren().add(text);
  }

  void show(GridDay day, LocalDate today) {
    DateWords words = new DateWords(messages, today);
    LocalDate date = day.date();
    String number = Integer.toString(date.getDayOfMonth());
    texts.put(Form.FULL, words.title(date));
    texts.put(
        Form.SHORT,
        messages.text(
            "calendar.day.heading",
            messages.text("calendar.day." + date.getDayOfWeek().getValue()),
            number));
    texts.put(Form.NUMBER, number);
    pseudoClassStateChanged(TODAY, date.equals(today));
    setAccessibleText(
        messages.text(
            "calendar.day.name", words.title(date), SystemEventItems.count(day.items(), messages)));
  }

  /** Shows the date in a form and returns whether it fits. */
  boolean use(Form form, double width) {
    text.setText(texts.get(form));
    requestLayout();
    return Math.ceil(text.prefWidth(-1)) <= width - 2 * PADDING;
  }

  /** Leaves out the name of the day, which is said above; what marks the cursor stays. */
  void setUnnamed(boolean value) {
    text.setVisible(!value);
    pseudoClassStateChanged(UNNAMED, value);
  }

  /** Whether the cursor is on the day and on none of its entries. */
  void mark(boolean value) {
    pseudoClassStateChanged(CURSOR, value);
  }

  @Override
  protected void layoutChildren() {
    double width = Math.min(Math.ceil(text.prefWidth(-1)), getWidth());
    double height = Math.ceil(text.prefHeight(-1));
    text.resizeRelocate(
        Math.min(PADDING, (getWidth() - width) / 2),
        Math.round((getHeight() - height) / 2),
        width,
        height);
  }
}
