package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/** Where the user is, above the page: "Category › Page". A long one wraps. */
final class PageHead {
  private final TextFlow flow = new TextFlow();

  PageHead() {
    flow.getStyleClass().add("preference-head");
    flow.managedProperty().bind(flow.visibleProperty());
    flow.setMinHeight(Region.USE_PREF_SIZE);
  }

  Node node() {
    return flow;
  }

  /** Shows some titles, of which the last one is that of what is below. */
  void show(List<String> titles) {
    List<Text> parts = new ArrayList<>();
    for (String title : titles.subList(0, titles.size() - 1)) {
      parts.add(part(title, "preference-head-above"));
      parts.add(part("  ›  ", "preference-head-above"));
    }
    parts.add(part(titles.getLast(), "preference-head-title"));
    flow.getChildren().setAll(parts);
    flow.setAccessibleText(text());
    flow.setVisible(true);
  }

  void hide() {
    flow.setVisible(false);
  }

  String text() {
    StringBuilder text = new StringBuilder();
    flow.getChildren().forEach(part -> text.append(((Text) part).getText()));
    return text.toString().replace("  ›  ", " › ");
  }

  private static Text part(String text, String style) {
    Text part = new Text(text);
    part.getStyleClass().add(style);
    return part;
  }
}
