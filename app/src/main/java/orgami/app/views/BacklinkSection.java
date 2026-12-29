package orgami.app.views;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.links.LinkedFrom;

/**
 * The part of the inspector that lists what links to an entry or to a file; not there if nothing
 * does. Used on the JavaFX Application Thread.
 */
public final class BacklinkSection extends VBox {
  private final Messages messages;
  private final Consumer<LinkedFrom.Row> open;
  private final Label name = new Label();
  private final Label title = new Label();
  private final VBox rows = new VBox();
  private LinkedFrom shown = LinkedFrom.NONE;

  /**
   * @param open goes to an entry or a file of the list
   */
  public BacklinkSection(Messages messages, Consumer<LinkedFrom.Row> open) {
    this.messages = messages;
    this.open = open;
    getStyleClass().add("backlinks");
    name.getStyleClass().add("inspector-heading");
    name.setWrapText(true);
    title.getStyleClass().add("inspector-section");
    rows.getStyleClass().add("backlink-rows");
    getChildren().addAll(name, title, rows);
    show(Optional.empty(), LinkedFrom.NONE);
  }

  /**
   * @param of the name of what the links lead to, if nothing beside the list says it
   */
  public void show(Optional<String> of, LinkedFrom links) {
    boolean any = !links.rows().isEmpty();
    setVisible(any);
    setManaged(any);
    name.setText(of.orElse(""));
    name.setVisible(of.isPresent());
    name.setManaged(of.isPresent());
    if (links.equals(shown)) {
      // Nodes that stay keep the focus.
      return;
    }
    shown = links;
    title.setText(messages.count("backlinks.title", links.total()));
    rows.getChildren().setAll(links.rows().stream().map(this::row).toList());
    if (links.total() > links.rows().size()) {
      Label more = new Label(messages.count("backlinks.more", links.total() - links.rows().size()));
      more.getStyleClass().add("inspector-faint");
      rows.getChildren().add(more);
    }
  }

  /** What is listed. */
  public LinkedFrom shown() {
    return shown;
  }

  private Node row(LinkedFrom.Row row) {
    String place =
        row.links() == 1
            ? row.place()
            : row.place() + " · " + messages.count("backlinks.links", row.links());
    VBox lines = new VBox();
    lines.getStyleClass().add("backlink-lines");
    lines.getChildren().add(line(row.name(), "backlink-name"));
    lines.getChildren().add(line(place, "inspector-faint"));
    if (!row.line().isEmpty()) {
      Label context = line(row.line(), "backlink-context");
      context.setWrapText(true);
      lines.getChildren().add(context);
    }
    Button button = new Button();
    button.setGraphic(lines);
    button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    button.getStyleClass().addAll("quiet-button", "backlink");
    button.setMaxWidth(Double.MAX_VALUE);
    button.setMinWidth(0);
    lines.maxWidthProperty().bind(button.widthProperty().subtract(16));
    button.setAccessibleText(
        Stream.of(row.name(), place, row.line())
            .filter(text -> !text.isEmpty())
            .collect(Collectors.joining(", ")));
    button.setOnAction(_ -> open.accept(row));
    button.setOnKeyPressed(event -> {
      if (event.getCode() == KeyCode.ENTER) {
        event.consume();
        open.accept(row);
      }
    });
    return button;
  }

  private static Label line(String text, String style) {
    Label label = new Label(text);
    label.getStyleClass().add(style);
    label.setMinWidth(0);
    return label;
  }

  /** The buttons of the list, from the top. */
  public List<Button> buttons() {
    return rows.getChildren().stream()
        .filter(Button.class::isInstance)
        .map(Button.class::cast)
        .toList();
  }
}
