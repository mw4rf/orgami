package orgami.app.calendar;

import java.util.List;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import orgami.app.theme.Icon;

/** An invented band for a day that is open: the grid shows the node of its owner as it is. */
final class SampleBand extends HBox {
  final Button close = new Button();
  final CheckBox box = new CheckBox("Check the lamps");

  SampleBand(String day) {
    super(16);
    close.setGraphic(Icon.CLOSE.node());
    close.getStyleClass().add("icon-button");
    close.setAccessibleText("Close");
    Region space = new Region();
    HBox.setHgrow(space, Priority.ALWAYS);
    HBox linked = new HBox(title("Linked pages"), space, close);
    VBox pages = new VBox(6, linked, new Hyperlink("Greenhouse"), new Hyperlink("Concert"));
    pages.getStyleClass().add("day-note-links");
    VBox note = new VBox(6, title("Note of the day"), line("Leave the ladder by the door."), box);
    // For the boxes: those of JavaFX are too pale.
    note.getStyleClass().add("preferences-window");
    note.setStyle("-fx-background-color: transparent;");
    List<Node> columns =
        List.of(
            new VBox(6, title(day), line("09:00  Water the ferns"), line("14:00  Choir")),
            new Separator(Orientation.VERTICAL),
            note,
            new Separator(Orientation.VERTICAL),
            pages);
    for (Node column : columns) {
      if (column instanceof VBox lines) {
        lines.setPrefWidth(100);
        HBox.setHgrow(lines, Priority.ALWAYS);
      }
    }
    getChildren().addAll(columns);
  }

  private static Label title(String text) {
    Label label = new Label(text);
    label.setStyle("-fx-font-size: 1.231em; -fx-font-weight: bold;");
    return label;
  }

  private static Label line(String text) {
    return new Label(text);
  }
}
