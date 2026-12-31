package orgami.app.views;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.ClockLines;
import orgami.app.model.ClockWords;
import orgami.engine.report.DurationStyle;

/** The part of the inspector that tells the time spent on an entry; not there if there is none. */
final class ClockSection extends VBox {
  private final Messages messages;
  private final Label title = new Label();
  private final VBox lines = new VBox();

  ClockSection(Messages messages) {
    this.messages = messages;
    title.setText(messages.text("clock.section"));
    title.getStyleClass().add("inspector-section");
    lines.getStyleClass().add("clock-lines");
    getStyleClass().add("clock-section");
    getChildren().addAll(title, lines);
  }

  void show(ClockLines clocks) {
    setVisible(!clocks.isEmpty());
    setManaged(!clocks.isEmpty());
    lines.getChildren().clear();
    for (ClockLines.Line line : clocks.lines()) {
      String value =
          line.running()
              ? messages.text("clock.line.running")
              : line.duration().map(this::written).orElse(messages.text("clock.line.unknown"));
      HBox row = line(line.when(), value);
      if (line.running()) {
        row.getStyleClass().add("running");
      }
      lines.getChildren().add(row);
    }
    if (clocks.isEmpty()) {
      return;
    }
    lines.getChildren().add(total("clock.own", clocks.own(), clocks.style()));
    if (clocks.withChildren() != clocks.own()) {
      lines.getChildren().add(total("clock.with-children", clocks.withChildren(), clocks.style()));
    }
  }

  /** The duration of a line is that of the file, in the form of the interface if it is usual. */
  private String written(String duration) {
    int colon = duration.indexOf(':');
    return messages.text(
        "clock.duration", duration.substring(0, colon).strip(), duration.substring(colon + 1));
  }

  private Node total(String key, long minutes, DurationStyle style) {
    HBox row = line(messages.text(key), ClockWords.duration(messages, style, minutes));
    row.getStyleClass().add("total");
    row.setAccessibleText(messages.text(key) + " " + ClockWords.spoken(messages, minutes));
    return row;
  }

  private static HBox line(String text, String value) {
    Label name = new Label(text);
    name.setWrapText(true);
    name.setMinWidth(0);
    Region space = new Region();
    HBox.setHgrow(space, Priority.ALWAYS);
    Label time = new Label(value);
    time.getStyleClass().add("clock-time");
    time.setMinWidth(Region.USE_PREF_SIZE);
    HBox row = new HBox(name, space, time);
    row.getStyleClass().add("clock-line");
    row.setAccessibleText(text + " " + value);
    return row;
  }
}
