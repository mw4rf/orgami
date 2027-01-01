package orgami.app.views.preferences;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.views.preferences.SettingSearch.Hit;

/**
 * The settings that a search has found, in the place of the page. Enter or a click opens one, the
 * arrow up leaves the first one for the field.
 */
final class SearchResults {
  private final ListView<Hit> list = new ListView<>();
  private final Consumer<Setting> open;

  /**
   * @param open goes to a setting
   * @param back goes to the search field
   * @param end ends the search
   */
  SearchResults(Messages messages, Consumer<Setting> open, Runnable back, Runnable end) {
    this.open = open;
    list.getStyleClass().add("preference-results");
    list.setAccessibleText(messages.text("preferences.search.results"));
    Label none = new Label(messages.text("preferences.search.none"));
    none.getStyleClass().add("preference-text");
    list.setPlaceholder(none);
    list.setCellFactory(_ -> new Cell());
    list.addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.isShortcutDown() || event.isAltDown() || event.isControlDown()) {
            return;
          }
          if (event.getCode() == KeyCode.ENTER) {
            openChosen();
          } else if (event.getCode() == KeyCode.ESCAPE) {
            end.run();
          } else if (event.getCode() == KeyCode.UP
              && list.getSelectionModel().getSelectedIndex() <= 0) {
            back.run();
          } else {
            return;
          }
          event.consume();
        });
  }

  ListView<Hit> node() {
    return list;
  }

  /** Shows what was found; the first one is the one that Enter opens. */
  void show(List<Hit> found) {
    list.getItems().setAll(found);
    if (!found.isEmpty()) {
      list.getSelectionModel().clearAndSelect(0);
      list.scrollTo(0);
    }
  }

  void openChosen() {
    Hit chosen = list.getSelectionModel().getSelectedItem();
    if (chosen != null) {
      open.accept(chosen.setting());
    }
  }

  /** A line as high as its texts are at the width of the list. */
  private final class Cell extends ListCell<Hit> {
    private final MarkedText title = new MarkedText("preference-result-title");
    private final MarkedText path = new MarkedText("preference-result-path");
    private final MarkedText details = new MarkedText("preference-result-key");
    private final MarkedText excerpt = new MarkedText("preference-result-excerpt");
    private final VBox content = new VBox(title, path, excerpt, details);

    Cell() {
      content.getStyleClass().add("preference-result");
      excerpt.managedProperty().bind(excerpt.visibleProperty());
      details.managedProperty().bind(details.visibleProperty());
      setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
      setPrefWidth(0);
      setOnMouseClicked(event -> {
        if (event.getButton() == MouseButton.PRIMARY && getItem() != null) {
          open.accept(getItem().setting());
        }
      });
    }

    @Override
    protected void updateItem(Hit hit, boolean empty) {
      super.updateItem(hit, empty);
      boolean shown = !empty && hit != null;
      setGraphic(shown ? content : null);
      setAccessibleText(
          shown
              ? Stream.of(hit.title().text(), hit.path().text(), hit.setting().key())
                  .filter(text -> !text.isEmpty())
                  .collect(Collectors.joining(", "))
              : null);
      if (shown) {
        title.show(hit.title(), hit.words());
        path.show(hit.path(), hit.words());
        details.setVisible(!hit.details().text().isEmpty());
        details.show(hit.details(), hit.words());
        excerpt.setVisible(hit.excerpt().isPresent());
        hit.excerpt().ifPresent(text -> excerpt.show(text, hit.words()));
      }
    }

    @Override
    protected double computePrefHeight(double width) {
      if (getGraphic() == null) {
        return super.computePrefHeight(width);
      }
      double edges = snappedLeftInset() + snappedRightInset();
      return snappedTopInset()
          + content.prefHeight(width < 0 ? -1 : Math.max(0, width - edges))
          + snappedBottomInset();
    }

    @Override
    protected double computeMinHeight(double width) {
      return computePrefHeight(width);
    }
  }
}
