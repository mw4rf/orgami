package orgami.app.spike.timegrid;

import javafx.scene.control.Label;

/** The label of an hour in the gutter. */
final class HourLabel extends Label {
  HourLabel(int hour) {
    super(text(hour));
    getStyleClass().add("hour-label");
    setManaged(false);
  }

  static String text(int hour) {
    return (hour < 10 ? "0" : "") + hour + ":00";
  }
}
