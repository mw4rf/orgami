package orgami.app.controls;

import java.util.Optional;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import orgami.app.theme.Icon;
import orgami.app.theme.Tint;

/**
 * The box of one of the other calendars, in its colour: full with a check mark while the calendar
 * is shown, hollow while it is hidden. The mouse goes through it, and what is beside it says the
 * same to a screen reader.
 */
final class CalendarMark extends StackPane {
  private static final PseudoClass SHOWN = PseudoClass.getPseudoClass("shown");
  private static final PseudoClass PALE = PseudoClass.getPseudoClass("pale");
  private static final double SIZE = 14;

  /** How bright a colour may be for a white mark to have three times the contrast of it. */
  private static final double BRIGHTEST = 0.3;

  private final Node check = Icon.CHECK.node();

  CalendarMark() {
    getStyleClass().add("calendar-box");
    setMouseTransparent(true);
    setMinSize(SIZE, SIZE);
    setPrefSize(SIZE, SIZE);
    setMaxSize(SIZE, SIZE);
    getChildren().add(check);
    // JavaFX warns of a colour that is looked up and not found.
    Tint.NEUTRAL.apply(this);
  }

  /**
   * @param color as {@code #rrggbb}; without one, that of an event whose calendar has none
   */
  void show(Optional<String> color, boolean shown) {
    Tint.of(color, Tint.NEUTRAL).apply(this);
    pseudoClassStateChanged(SHOWN, shown);
    pseudoClassStateChanged(PALE, color.filter(CalendarMark::isPale).isPresent());
    check.setVisible(shown);
  }

  private static boolean isPale(String color) {
    try {
      Color value = Color.web(color);
      double luminance =
          0.2126 * linear(value.getRed())
              + 0.7152 * linear(value.getGreen())
              + 0.0722 * linear(value.getBlue());
      return luminance > BRIGHTEST;
    } catch (IllegalArgumentException e) {
      // It is drawn as one without a colour.
      return false;
    }
  }

  /** As WCAG has it. */
  private static double linear(double part) {
    return part <= 0.04045 ? part / 12.92 : Math.pow((part + 0.055) / 1.055, 2.4);
  }
}
