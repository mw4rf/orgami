package orgami.app.controls;

import javafx.scene.layout.Region;

/** The node of one line of a list, whatever it shows. */
abstract sealed class ListLine extends Region
    permits EntryRowNode, EventLine, ReminderLine, TitleLine, BodyLineNode {
  ListLine(String styleClass) {
    getStyleClass().addAll("list-line", styleClass);
    // The list places it.
    setManaged(false);
  }
}
