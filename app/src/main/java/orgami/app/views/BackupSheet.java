package orgami.app.views;

import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.AccessibleAttribute;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.controls.DiffView;
import orgami.app.controls.ListFocusRing;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.write.Outcome;
import orgami.app.write.Outcome.Obstacle;
import orgami.app.write.Outcome.Rehearsed;
import orgami.store.BackupComparison;
import orgami.store.BackupList;
import orgami.store.Preview;
import orgami.store.Refusal;
import orgami.store.StoredBackup;
import orgami.store.WriteRequest;

/**
 * The backups of a file: what each of them would change in the file as it is now, and a button that
 * restores it. It stays open, with the reason, when a restoration is refused. Escape closes it.
 */
public final class BackupSheet extends VBox {
  /** Where the backups come from. Each answer is given on the JavaFX Application Thread. */
  public interface Source {
    void list(Consumer<BackupList> answer, Consumer<Obstacle> blocked);

    void compare(
        StoredBackup backup, Consumer<BackupComparison> answer, Consumer<Obstacle> blocked);

    void restore(WriteRequest request, Consumer<Outcome> done);
  }

  /** Under this width a line of a difference would have room for a few characters only. */
  private static final double SIDE_BY_SIDE = 480;

  /** The least height of the list when it is above the differences. */
  private static final double ONE_BACKUP = 76;

  /** The height of the list when it is above the differences: two backups and a part of one. */
  private static final double STACKED_LIST = 150;

  private final Messages messages;
  private final WriteBanners words;
  private final Source source;
  private final Consumer<Optional<Outcome>> close;
  private final ListView<StoredBackup> list = new ListView<>();
  private final DiffView diff;
  private final Label judgement = new Label();
  private final Label reason = new Label();
  private final Button restore;
  private final Button anyway;

  /** Counts the comparisons that were asked for: only the answer to the last one is shown. */
  private int asked;

  private boolean restoring;
  private Optional<WriteRequest> request = Optional.empty();

  /**
   * @param close receives what was written, or nothing if the user closes the sheet
   */
  public BackupSheet(
      Path file,
      Messages messages,
      WriteBanners words,
      Source source,
      Consumer<Optional<Outcome>> close) {
    this.messages = messages;
    this.words = words;
    this.source = source;
    this.close = close;
    getStyleClass().addAll("sheet", "wide-sheet");
    Label heading = new Label(messages.text("backups.title", file.getFileName().toString()));
    heading.getStyleClass().add("sheet-title");
    Label explanation = new Label(messages.text("backups.text"));
    explanation.getStyleClass().add("sheet-text");
    reason.getStyleClass().add("refusal-text");
    judgement.getStyleClass().add("change-remark");
    for (Label label : List.of(heading, explanation, reason, judgement)) {
      label.setWrapText(true);
      label.setMinHeight(USE_PREF_SIZE);
    }
    list.getStyleClass().add("backup-list");
    ListFocusRing.on(list);
    list.setAccessibleText(messages.text("backups.name"));
    list.setCellFactory(_ -> new Cell());
    list.setMinWidth(0);
    diff = new DiffView(messages);
    GridPane.setHgrow(diff, Priority.ALWAYS);
    GridPane.setVgrow(diff, Priority.ALWAYS);
    GridPane both = new GridPane();
    both.add(list, 0, 0);
    both.add(diff, 1, 0);
    both.getStyleClass().add("backup-panes");
    both.setMinHeight(0);
    // In a narrow window, the differences go under the list and not beside it.
    both.widthProperty()
        .map(width -> width.doubleValue() > 0 && width.doubleValue() < SIDE_BY_SIDE)
        .subscribe(stacked -> {
          GridPane.setConstraints(diff, stacked ? 0 : 1, stacked ? 1 : 0);
          GridPane.setHgrow(list, stacked ? Priority.ALWAYS : null);
          GridPane.setVgrow(list, stacked ? Priority.NEVER : Priority.ALWAYS);
          list.setMinHeight(stacked ? ONE_BACKUP : 0);
          list.setMaxHeight(stacked ? STACKED_LIST : Double.MAX_VALUE);
          list.setPrefHeight(stacked ? STACKED_LIST : USE_COMPUTED_SIZE);
        });
    VBox.setVgrow(both, Priority.ALWAYS);

    restore = new Button(messages.text("backups.restore"));
    restore.getStyleClass().add("primary-button");
    restore.setOnAction(_ -> request.ifPresent(this::restore));
    anyway = new Button(messages.text("backups.anyway"));
    anyway.setOnAction(_ -> request.map(WriteRequest::overridingPolicy).ifPresent(this::restore));
    Button done = new Button(messages.text("sheet.close"));
    done.setOnAction(_ -> closed());
    FlowPane actions = new FlowPane(restore, anyway, done);
    actions.getStyleClass().add("sheet-actions");
    getChildren().addAll(heading, explanation, both, judgement, reason, actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            closed();
          }
        });
    set(reason, "");
    list.getSelectionModel().selectedItemProperty().subscribe(this::compare);
    load();
  }

  public ListView<StoredBackup> list() {
    return list;
  }

  public DiffView diff() {
    return diff;
  }

  @Override
  public void requestFocus() {
    list.requestFocus();
  }

  /** While a restoration is on its way, its outcome is not known: the sheet waits for it. */
  private void closed() {
    if (!restoring) {
      close.accept(Optional.empty());
    }
  }

  private void load() {
    diff.showText(messages.text("backups.loading"));
    source.list(
        found -> {
          switch (found) {
            case BackupList.Unavailable(Refusal refusal) -> diff.showText(words.text(refusal));
            case BackupList.Found(List<StoredBackup> backups) -> {
              list.getItems().setAll(backups);
              if (backups.isEmpty()) {
                diff.showText(messages.text("backups.none"));
              } else {
                list.getSelectionModel().selectFirst();
              }
            }
          }
        },
        blocked -> diff.showText(words.text(blocked)));
  }

  /** Asks what a backup would change. The request that restores it comes with the answer. */
  private void compare(StoredBackup backup) {
    int current = ++asked;
    allow(Optional.empty());
    show(anyway, false);
    set(judgement, "");
    if (!restoring) {
      set(reason, "");
    }
    if (backup == null) {
      return;
    }
    source.compare(
        backup,
        comparison -> {
          if (current == asked) {
            show(backup, comparison);
          }
        },
        blocked -> {
          if (current == asked) {
            diff.showText(words.text(blocked));
          }
        });
  }

  private void show(StoredBackup backup, BackupComparison comparison) {
    switch (comparison.preview()) {
      case Preview.NoChange _ -> diff.showText(messages.text("backups.same"));
      case Preview.Refused(List<Refusal> reasons) ->
          diff.showText(String.join("\n", reasons.stream().map(words::text).distinct().toList()));
      case Preview.Change change -> {
        diff.show(change.diff());
        set(
            judgement,
            comparison.restore().isPresent()
                ? words.remark(change)
                : messages.text("backups.impossible", backup.location()));
      }
    }
    allow(comparison.restore());
  }

  private void restore(WriteRequest wanted) {
    if (restoring) {
      return;
    }
    restoring = true;
    allow(Optional.empty());
    show(anyway, false);
    source.restore(wanted, this::restored);
  }

  private void restored(Outcome outcome) {
    boolean overridable =
        outcome instanceof Outcome.Finished finished && finished.overriding().isPresent();
    if (outcome instanceof Outcome.Finished && !outcome.isRefusal()) {
      restoring = false;
      close.accept(Optional.of(outcome));
      return;
    }
    // The file may not be what was compared: it is compared again, and the reason stays.
    compare(list.getSelectionModel().getSelectedItem());
    restoring = false;
    set(
        reason,
        outcome instanceof Rehearsed(_, _, Preview.Change _)
            ? messages.text("write.dry-run.title")
            : words.of(outcome).map(Banner::text).orElse(""));
    show(anyway, overridable);
    list.requestFocus();
  }

  private void allow(Optional<WriteRequest> value) {
    request = value;
    restore.setDisable(value.isEmpty());
    anyway.setDisable(value.isEmpty());
  }

  private static void show(Button button, boolean shown) {
    button.setVisible(shown);
    button.setManaged(shown);
  }

  private static void set(Label label, String text) {
    label.setText(text);
    label.setVisible(!text.isEmpty());
    label.setManaged(!text.isEmpty());
  }

  private final class Cell extends ListCell<StoredBackup> {
    private final Label time = new Label();
    private final Label operation = new Label();
    private final Label content = new Label();

    Cell() {
      getStyleClass().add("backup");
      time.getStyleClass().add("backup-time");
      operation.getStyleClass().add("backup-detail");
      content.getStyleClass().add("backup-detail");
      setPrefWidth(0);
      setGraphic(new VBox(time, operation, content));
    }

    @Override
    protected void updateItem(StoredBackup backup, boolean empty) {
      super.updateItem(backup, empty);
      boolean filled = !empty && backup != null;
      getGraphic().setVisible(filled);
      if (!filled) {
        setAccessibleText(null);
        return;
      }
      ZonedDateTime made = backup.time().atZone(ZoneId.systemDefault());
      time.setText(WriteTexts.time(made, messages));
      operation.setText(
          backup
              .operation()
              .map(name -> messages.text("backups.before", WriteTexts.operation(name, messages)))
              .orElseGet(() -> messages.text("backups.unknown")));
      content.setText(
          messages.text(
              "backups.content",
              messages.count("count.bytes", backup.fingerprint().size()),
              backup.fingerprint().sha256().substring(0, 12)));
      setAccessibleText(time.getText() + ", " + operation.getText() + ", " + content.getText());
      notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }
  }
}
