package orgami.app.controls;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;
import orgami.app.model.TagFilter;

/** The line above a list that says which tags it is filtered by, and takes them off. */
public final class FilterLine extends HBox {
  private final Messages messages;
  private final Label words = new Label();

  /**
   * @param clear takes the tags off the filter
   */
  public FilterLine(Messages messages, Runnable clear) {
    this.messages = messages;
    getStyleClass().add("filter-line");
    words.setMinWidth(0);
    words.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(words, Priority.ALWAYS);
    Button button = new Button(messages.text("filter.clear"));
    button.setMnemonicParsing(false);
    button.setMinWidth(Region.USE_PREF_SIZE);
    button.setAccessibleText(messages.text("filter.clear.spoken"));
    button.setOnAction(_ -> clear.run());
    getChildren().addAll(words, button);
    show(TagFilter.NONE);
  }

  /** Says what the filter is; without any tag the line is not there. */
  public void show(TagFilter filter) {
    if (!filter.isEmpty()) {
      words.setText(messages.text("filter.tags", filter.words(messages)));
    }
    setVisible(!filter.isEmpty());
    setManaged(!filter.isEmpty());
  }
}
