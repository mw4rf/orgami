package orgami.app.views;

import java.nio.file.Path;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.scene.AccessibleAttribute;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.controls.ListFocusRing;
import orgami.app.i18n.Messages;
import orgami.app.write.Outcome.Obstacle;
import orgami.store.Refusal;
import orgami.store.TrashList;
import orgami.store.TrashedFile;

/**
 * The files in the trash of the application, and a button that puts one back where it was. Nothing
 * empties the trash. It stays open, with the reason, when a restoration is refused. Escape closes
 * it.
 */
public final class TrashSheet extends VBox {
  /** Where the files come from. Each answer is given on the JavaFX Application Thread. */
  public interface Source {
    void list(Consumer<TrashList> answer, Consumer<Obstacle> blocked);

    /**
     * Puts a file back.
     *
     * @param done receives why that was not done; an empty text if it was
     */
    void restore(TrashedFile file, Consumer<String> done);
  }

  private final Messages messages;
  private final WriteBanners words;
  private final Function<Path, String> names;
  private final Source source;
  private final Runnable close;
  private final ListView<TrashedFile> list = new ListView<>();
  private final Label empty = new Label();
  private final Label unreadable = new Label();
  private final Label reason = new Label();
  private final Button restore;
  private boolean restoring;

  /**
   * @param names what the window calls the folder that a file was in
   */
  public TrashSheet(
      Messages messages,
      WriteBanners words,
      Function<Path, String> names,
      Source source,
      Runnable close) {
    this.messages = messages;
    this.words = words;
    this.names = names;
    this.source = source;
    this.close = close;
    getStyleClass().addAll("sheet", "refile-sheet");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    Label heading = new Label(messages.text("trash.title"));
    heading.getStyleClass().add("sheet-title");
    Label explanation = new Label(messages.text("trash.text"));
    explanation.getStyleClass().add("sheet-text");
    reason.getStyleClass().add("refusal-text");
    for (Label label : List.of(heading, explanation, unreadable, reason)) {
      label.setWrapText(true);
      label.setMinHeight(USE_PREF_SIZE);
    }
    empty.getStyleClass().add("palette-none");
    empty.setWrapText(true);
    list.getStyleClass().add("backup-list");
    ListFocusRing.on(list);
    list.setAccessibleText(messages.text("trash.name"));
    list.setPlaceholder(empty);
    list.setCellFactory(_ -> new Cell());
    list.setMinHeight(0);
    list.setMaxWidth(Double.MAX_VALUE);
    VBox.setVgrow(list, Priority.ALWAYS);
    restore = new Button(messages.text("trash.restore"));
    restore.getStyleClass().add("primary-button");
    restore.setDisable(true);
    restore.setOnAction(_ -> restore());
    Button done = new Button(messages.text("sheet.close"));
    done.setOnAction(_ -> closed());
    FlowPane actions = new FlowPane(restore, done);
    actions.getStyleClass().add("sheet-actions");
    unreadable.getStyleClass().add("sheet-text");
    show(unreadable, "");
    getChildren().addAll(heading, explanation, list, unreadable, reason, actions);
    list.getSelectionModel()
        .selectedItemProperty()
        .addListener((_, _, file) -> {
          restore.setDisable(file == null || restoring);
          if (!restoring) {
            say("");
          }
        });
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            closed();
          } else if (event.getCode() == KeyCode.ENTER && list.isFocused()) {
            event.consume();
            restore();
          }
        });
    say("");
    load(() -> "");
  }

  public ListView<TrashedFile> list() {
    return list;
  }

  /** Why the last restoration was refused; empty if it was not. */
  public String reason() {
    return reason.getText();
  }

  @Override
  public void requestFocus() {
    list.requestFocus();
  }

  /** While a restoration is on its way, its outcome is not known: the sheet waits for it. */
  private void closed() {
    if (!restoring) {
      close.run();
    }
  }

  /**
   * @param then what is to be said once the list is there
   */
  private void load(Supplier<String> then) {
    empty.setText(messages.text("trash.loading"));
    source.list(
        found -> {
          switch (found) {
            case TrashList.Unavailable(Refusal refusal) -> empty.setText(words.text(refusal));
            case TrashList.Found(List<TrashedFile> files, int lost) -> {
              int before = Math.max(0, list.getSelectionModel().getSelectedIndex());
              list.getItems().setAll(files);
              empty.setText(messages.text("trash.none"));
              show(unreadable, lost == 0 ? "" : messages.count("trash.unreadable", lost));
              if (!files.isEmpty()) {
                list.getSelectionModel().clearAndSelect(Math.min(before, files.size() - 1));
              }
            }
          }
          restore.setDisable(list.getSelectionModel().getSelectedItem() == null);
          say(then.get());
        },
        blocked -> empty.setText(words.text(blocked)));
  }

  private void restore() {
    TrashedFile file = list.getSelectionModel().getSelectedItem();
    if (file == null || restoring) {
      return;
    }
    restoring = true;
    restore.setDisable(true);
    source.restore(
        file,
        why -> {
          restoring = false;
          list.requestFocus();
          load(() -> why);
        });
  }

  private void say(String text) {
    show(reason, text);
    list.setAccessibleHelp(text);
  }

  private static void show(Label label, String text) {
    label.setText(text);
    label.setVisible(!text.isEmpty());
    label.setManaged(!text.isEmpty());
  }

  private final class Cell extends ListCell<TrashedFile> {
    private final Label name = new Label();
    private final Label place = new Label();
    private final Label time = new Label();

    Cell() {
      getStyleClass().add("backup");
      name.getStyleClass().add("backup-time");
      place.getStyleClass().add("backup-detail");
      time.getStyleClass().add("backup-detail");
      setPrefWidth(0);
      setGraphic(new VBox(name, place, time));
    }

    @Override
    protected void updateItem(TrashedFile file, boolean empty) {
      super.updateItem(file, empty);
      boolean filled = !empty && file != null;
      getGraphic().setVisible(filled);
      if (!filled) {
        setAccessibleText(null);
        return;
      }
      name.setText(file.file().getFileName().toString());
      String from = names.apply(file.file().getParent());
      place.setText(
          file.folder()
              .map(contents ->
                  messages.text(
                      "trash.from.folder",
                      from,
                      messages.count("files.trash.org", contents.files()),
                      messages.count("files.trash.others", contents.others())))
              .orElseGet(() -> messages.text("trash.from", from)));
      time.setText(
          messages.text(
              "trash.when", WriteTexts.time(file.time().atZone(ZoneId.systemDefault()), messages)));
      setAccessibleText(name.getText() + ", " + place.getText() + ", " + time.getText());
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }
  }
}
