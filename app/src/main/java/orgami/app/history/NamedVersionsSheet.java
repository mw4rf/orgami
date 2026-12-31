package orgami.app.history;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Consumer;
import javafx.beans.value.ObservableValue;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import orgami.app.controls.ListFocusRing;
import orgami.app.i18n.Messages;
import orgami.app.work.Background;
import orgami.engine.history.Version;
import orgami.engine.preferences.HistoryPreferences;

/**
 * The versions of a note that somebody named, newest first, to open the note at one of them. The
 * list can be used while it grows. Nothing is read any more once the sheet or its window is gone.
 * Used on the JavaFX Application Thread.
 */
public final class NamedVersionsSheet extends VBox {
  private final Messages messages;
  private final VersionWords words;
  private final VersionLoader loader;
  private final boolean mayMark;
  private final Consumer<Version> open;
  private final ListView<Version> list = new ListView<>();
  private final Label state = new Label();
  private final Button show;
  private final Button cancel;

  /**
   * @param title what the window calls the note
   * @param mayMark whether there is a command that names a version
   * @param finder is asked in the background; the sheet lists those of its versions with a name
   * @param open receives the version that the user has chosen; the sheet is still open then
   * @param close called when the user chooses none
   */
  public NamedVersionsSheet(
      Messages messages,
      Path note,
      String title,
      boolean mayMark,
      HistoryPreferences preferences,
      VersionSource.Finder finder,
      Background background,
      LocalDate today,
      ZoneId zone,
      Consumer<Version> open,
      Runnable close) {
    this.messages = messages;
    this.words = new VersionWords(messages, today, zone);
    this.mayMark = mayMark;
    this.open = open;
    this.loader = new VersionLoader(finder, background, this::listChanged);
    getStyleClass().addAll("sheet", "named-versions");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    list.getStyleClass().add("backup-list");
    ListFocusRing.on(list);
    list.setAccessibleText(messages.text("named.list"));
    list.setCellFactory(_ -> new Cell());
    VBox.setVgrow(list, Priority.ALWAYS);
    show = new Button(messages.text("named.show"));
    show.getStyleClass().add("primary-button");
    show.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
    show.setOnAction(_ -> choose());
    cancel = new Button(messages.text("sheet.close"));
    cancel.setOnAction(_ -> close.run());
    FlowPane actions = new FlowPane(show, cancel);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            label(new Label(messages.text("named.title")), "sheet-title"),
            label(new Label(messages.text("named.text", title)), "sheet-text"),
            list,
            label(state, "sheet-text"),
            actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            close.run();
          } else if (event.getCode() == KeyCode.ENTER && list.isFocused()) {
            event.consume();
            choose();
          }
        });
    ObservableValue<Boolean> inSight =
        sceneProperty()
            .flatMap(Scene::windowProperty)
            .flatMap(Window::showingProperty)
            .orElse(false);
    inSight.addListener((_, _, now) -> {
      if (!now) {
        loader.close();
      }
    });
    loader.load(note, preferences);
  }

  private static Label label(Label label, String styleClass) {
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    label.managedProperty().bind(label.visibleProperty());
    label.visibleProperty().bind(label.textProperty().isNotEmpty());
    return label;
  }

  /** The list has the focus, as soon as there is one: until then the button that closes. */
  @Override
  public void requestFocus() {
    (list.isVisible() ? list : cancel).requestFocus();
  }

  private void choose() {
    Version version = list.getSelectionModel().getSelectedItem();
    if (version != null) {
      open.accept(version);
    }
  }

  private void listChanged() {
    List<Version> named =
        loader.versions().stream().filter(version -> version.name().isPresent()).toList();
    int known = list.getItems().size();
    // Those that are there stay, and with them what is selected.
    list.getItems().addAll(named.subList(known, named.size()));
    if (known == 0 && !named.isEmpty()) {
      list.getSelectionModel().select(0);
    }
    list.setVisible(!named.isEmpty());
    list.setManaged(!named.isEmpty());
    if (known == 0 && !named.isEmpty() && cancel.isFocused()) {
      list.requestFocus();
    }
    state.setText(
        switch (loader.state()) {
          case NONE, LOADING -> messages.text("history.loading");
          case FAILED -> messages.text("history.failed");
          case COMPLETE ->
              named.isEmpty()
                  ? messages.text("named.none")
                      + (mayMark ? " " + messages.text("named.none.mark") : "")
                  : "";
        });
  }

  private final class Cell extends ListCell<Version> {
    private final Label name = new Label();
    private final Label about = new Label();

    Cell() {
      getStyleClass().add("backup");
      name.getStyleClass().add("backup-time");
      about.getStyleClass().add("backup-detail");
      setPrefWidth(0);
      setGraphic(new VBox(name, about));
      setOnMouseClicked(event -> {
        if (!isEmpty() && event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2) {
          choose();
        }
      });
    }

    @Override
    protected void updateItem(Version version, boolean empty) {
      super.updateItem(version, empty);
      boolean filled = !empty && version != null;
      getGraphic().setVisible(filled);
      if (!filled) {
        setAccessibleText(null);
        return;
      }
      name.setText(version.name().orElse(""));
      about.setText(words.shortly(version));
      setAccessibleText(name.getText() + ", " + about.getText());
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }
  }
}
