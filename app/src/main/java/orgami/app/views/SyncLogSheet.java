package orgami.app.views;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.session.SyncRecord;
import orgami.app.session.SyncState;
import orgami.engine.sync.StepResult;
import orgami.engine.sync.SyncResult;

/**
 * The log of the last synchronisations: for each its steps, what git says of a failure, and what
 * the user can do. One that ran by itself has one line, with more only if it failed; those that had
 * nothing to do have one line together, at the head. It has names of files, never what is in them.
 */
public final class SyncLogSheet extends VBox {
  /** Of files in conflict; `git status` has the others. */
  private static final int MAX_NAMES = 10;

  private final Messages messages;
  private final SyncTexts texts;
  private final Button close;
  private final Label running = label("", "sheet-question");
  private final Label look = label("", "sync-detail");
  private final VBox records = new VBox();

  /**
   * @param onClose called when the user has read it
   */
  public SyncLogSheet(Messages messages, Runnable onClose) {
    this.messages = messages;
    this.texts = new SyncTexts(messages);
    getStyleClass().addAll("sheet", "sync-log");
    setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
    records.getStyleClass().add("sync-records");
    ScrollPane scroll = new ScrollPane(records);
    scroll.setFitToWidth(true);
    scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
    VBox.setVgrow(scroll, Priority.ALWAYS);
    close = new Button(messages.text("sync.log.close"));
    close.getStyleClass().add("primary-button");
    close.setOnAction(_ -> onClose.run());
    FlowPane actions = new FlowPane(close);
    actions.getStyleClass().add("sheet-actions");
    getChildren()
        .addAll(
            label(messages.text("sync.log.title"), "sheet-title"), running, look, scroll, actions);
    addEventFilter(
        KeyEvent.KEY_PRESSED,
        event -> {
          if (event.getCode() == KeyCode.ESCAPE) {
            event.consume();
            onClose.run();
          }
        });
  }

  /** Shows the synchronisations of a session, the latest first. */
  public void show(SyncState state, LocalDate today, ZoneId zone) {
    boolean busy = state.running().isPresent();
    running.setText(busy ? texts.status(state, today, zone) : "");
    running.setVisible(busy);
    running.setManaged(busy);
    look.setText(state.lastLook().map(at -> texts.look(at, today, zone)).orElse(""));
    look.setVisible(state.lastLook().isPresent());
    look.setManaged(state.lastLook().isPresent());
    records
        .getChildren()
        .setAll(state.records().stream().map(record -> node(record, today, zone)).toList());
    if (state.records().isEmpty() && !busy) {
      records.getChildren().add(label(messages.text("sync.log.empty"), "sheet-text"));
    }
  }

  private Node node(SyncRecord record, LocalDate today, ZoneId zone) {
    boolean byItself = record.kind() == SyncRecord.Kind.BY_ITSELF;
    VBox box =
        new VBox(
            byItself
                ? label(texts.line(record, today, zone), "sync-detail")
                : label(
                    messages.text(
                        "sync.status.when", texts.outcome(record), texts.when(record, today, zone)),
                    "sync-outcome"));
    box.getStyleClass().add("sync-record");
    if (!record.isGood()) {
      box.getStyleClass().add("failed");
      box.getChildren().add(label(texts.help(record), "sync-help"));
    }
    // One that ran by itself and is good has said all in its line.
    if (record.end() instanceof SyncRecord.Ran(SyncResult result)
        && !(byItself && record.isGood() && result.lock().isEmpty())) {
      addFiles(box, result);
      result
          .lock()
          .ifPresent(removal -> box.getChildren().add(label(texts.lock(removal), "sync-detail")));
      if (!byItself) {
        box.getChildren().add(steps(record, result));
      }
      result
          .failure()
          .map(StepResult.Failed::messages)
          .filter(lines -> !lines.isEmpty())
          .ifPresent(lines -> {
            box.getChildren().add(label(messages.text("sync.log.git-says"), "sync-detail"));
            lines.forEach(line -> box.getChildren().add(label(line, "sync-message")));
          });
    }
    return box;
  }

  private void addFiles(VBox box, SyncResult result) {
    addNames(box, "sync.log.conflicts", result.conflictedFiles());
    addNames(box, "sync.log.blocking", result.blockingFiles());
    if (result.leftAlone() > 0) {
      box.getChildren()
          .add(label(messages.count("sync.log.left-alone", result.leftAlone()), "sync-detail"));
    }
  }

  private void addNames(VBox box, String title, List<Path> files) {
    if (files.isEmpty()) {
      return;
    }
    box.getChildren().add(label(messages.text(title), "sync-detail"));
    files.stream()
        .limit(MAX_NAMES)
        .forEach(file -> box.getChildren().add(label(file.toString(), "sync-message")));
    if (files.size() > MAX_NAMES) {
      box.getChildren()
          .add(
              label(
                  messages.count("sync.log.more-files", files.size() - MAX_NAMES), "sync-detail"));
    }
  }

  private GridPane steps(SyncRecord record, SyncResult result) {
    GridPane grid = new GridPane();
    grid.getStyleClass().add("sync-steps");
    int line = 0;
    for (StepResult step : result.steps()) {
      Duration duration = record.durations().getOrDefault(step.step(), Duration.ZERO);
      Label time = label(texts.duration(duration), "sync-detail");
      time.setMinWidth(USE_PREF_SIZE);
      grid.addRow(
          line++,
          label(texts.step(step.step()), "sync-step"),
          time,
          label(texts.result(step), "sync-detail"));
    }
    return grid;
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(USE_PREF_SIZE);
    return label;
  }

  @Override
  public void requestFocus() {
    close.requestFocus();
  }
}
