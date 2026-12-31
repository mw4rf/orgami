package orgami.app.journal;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Supplier;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import orgami.app.journal.FoundRow.Sign;
import orgami.app.theme.Icon;

/** A line of the results: the day of its group on the first one, then what was found. */
final class FoundCell extends ListCell<FoundRow> {
  private static final PseudoClass FIRST = PseudoClass.getPseudoClass("first-of-group");
  private static final PseudoClass DEADLINE = PseudoClass.getPseudoClass("deadline");
  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");

  private static final Map<Sign, Icon> ICONS =
      new EnumMap<>(
          Map.of(
              Sign.DEADLINE, Icon.DEADLINE,
              Sign.TASK, Icon.BOX,
              Sign.TASK_DONE, Icon.BOX_CHECKED,
              Sign.DATE, Icon.SCHEDULED,
              Sign.HEADING, Icon.HEADING,
              Sign.FILE, Icon.PAGE));

  private final Supplier<FoundWords> words;
  private final Label group = label("found-group");
  private final StackPane sign = new StackPane();
  private final Label time = label("found-time");
  private final Label title = label("found-title");
  private final Label file = label("found-file");

  /** What Enter does with the result: only the selected one shows it. */
  private final Node arrow = Icon.GO.node();

  private final HBox result = new Result();
  private final HBox line = new HBox(group, result);
  private Sign shown;

  /**
   * @param words what says the results in sight
   */
  FoundCell(Supplier<FoundWords> words) {
    this.words = words;
    getStyleClass().add("found-row");
    sign.getStyleClass().add("found-sign");
    result.getStyleClass().add("found-result");
    line.getStyleClass().add("found-line");
    title.setMaxWidth(Double.MAX_VALUE);
    HBox.setHgrow(title, Priority.ALWAYS);
    HBox.setHgrow(result, Priority.ALWAYS);
    arrow.getStyleClass().add("found-arrow");
    arrow.visibleProperty().bind(selectedProperty());
    result.setMinWidth(0);
    title.setMinWidth(0);
    // The line is as wide as the list, and no wider: its texts are cut.
    setPrefWidth(0);
  }

  /**
   * The parts of a line. The place of the arrow is the same on each, so that nothing moves with the
   * selection; where a title is cut, the name of the file gives that place, and not the title.
   */
  private final class Result extends HBox {
    Result() {
      super(sign, time, title, file, arrow);
    }

    @Override
    protected void layoutChildren() {
      super.layoutChildren();
      double missing = Math.ceil(title.prefWidth(-1)) - title.getWidth();
      double given =
          Math.min(
              Math.min(missing, arrow.prefWidth(-1) + getSpacing()),
              file.getWidth() - file.minWidth(-1));
      if (given > 0) {
        title.resize(title.getWidth() + given, title.getHeight());
        file.resizeRelocate(
            file.getLayoutX() + given,
            file.getLayoutY(),
            file.getWidth() - given,
            file.getHeight());
      }
    }
  }

  private static Label label(String style) {
    Label label = new Label();
    label.getStyleClass().add(style);
    return label;
  }

  @Override
  protected void updateItem(FoundRow row, boolean empty) {
    super.updateItem(row, empty);
    if (empty || row == null) {
      setGraphic(null);
      setAccessibleText(null);
      pseudoClassStateChanged(FIRST, false);
      return;
    }
    int index = getIndex();
    boolean first =
        index <= 0
            || index >= getListView().getItems().size()
            || !getListView().getItems().get(index - 1).group().equals(row.group());
    FoundWords said = words.get();
    group.setText(first ? said.group(row.group()) : "");
    if (shown != row.sign()) {
      shown = row.sign();
      Node icon = ICONS.get(shown).node();
      sign.getChildren().setAll(icon);
    }
    time.setText(said.time(row));
    title.setText(said.title(row));
    file.setText(said.file(row));
    pseudoClassStateChanged(FIRST, first && index > 0);
    pseudoClassStateChanged(DEADLINE, row.sign() == Sign.DEADLINE);
    pseudoClassStateChanged(DONE, row.sign() == Sign.TASK_DONE);
    setAccessibleText(said.spoken(row));
    setGraphic(line);
  }
}
