package orgami.app.controls;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import orgami.app.i18n.Messages;
import orgami.app.model.CalendarCheck;
import orgami.app.model.CalendarCheck.Group;
import orgami.app.model.CalendarCheck.Line;
import orgami.app.model.CalendarCheck.Mark;
import orgami.app.model.CalendarCheckWords;
import orgami.app.theme.Icon;

/**
 * The check of the other calendars: a button that runs it, a line for each step with its mark, and
 * a button that puts the same lines on the clipboard. Used on the JavaFX Application Thread.
 */
public final class CalendarCheckPane {
  /**
   * The check that is shown.
   *
   * @param check the one that runs, or the last one
   * @param start starts one, unless one runs
   * @param report the text that is copied
   */
  public record Source(
      ObservableValue<CalendarCheck> check,
      Runnable start,
      Function<CalendarCheck, String> report) {
    public Source {
      Objects.requireNonNull(check);
      Objects.requireNonNull(start);
      Objects.requireNonNull(report);
    }

    /**
     * Returns one that never runs: for a window without calendars. Each has its own, as one for all
     * would keep every window that listens to it.
     */
    public static Source none() {
      return new Source(new ReadOnlyObjectWrapper<>(CalendarCheck.NONE), () -> {}, _ -> "");
    }
  }

  private final Source source;
  private final Messages messages;
  private final Button start;
  private final Button copy;
  private final Label status = label("", "calendar-check-status");
  private final VBox groups = new VBox();
  private final VBox box;
  private final ChangeListener<CalendarCheck> listener = (_, _, _) -> show();

  public CalendarCheckPane(Source source, Messages messages) {
    this.source = source;
    this.messages = messages;
    start = new Button(messages.text("command.check-calendars"));
    start.setMinWidth(Region.USE_PREF_SIZE);
    start.setOnAction(_ -> source.start().run());
    copy = new Button(messages.text("calendar.check.copy"));
    copy.setMinWidth(Region.USE_PREF_SIZE);
    copy.setOnAction(_ -> copy());
    HBox.setHgrow(status, Priority.ALWAYS);
    HBox head = new HBox(start, copy, status);
    head.getStyleClass().add("calendar-check-head");
    groups.getStyleClass().add("calendar-check-groups");
    groups.managedProperty().bind(groups.visibleProperty());
    box = new VBox(head, groups);
    box.getStyleClass().add("calendar-check");
    source.check().addListener(listener);
    show();
  }

  public Node node() {
    return box;
  }

  /** The button that runs the check. */
  public Button startButton() {
    return start;
  }

  public Button copyButton() {
    return copy;
  }

  /** Runs the check, unless it runs. */
  public void start() {
    source.start().run();
  }

  /** Follows the check no more. */
  public void close() {
    source.check().removeListener(listener);
  }

  private void show() {
    CalendarCheck check = source.check().getValue();
    // The button that starts it keeps the focus while it runs, and starts no second one.
    copy.setDisable(!check.hasEnded());
    status.setText(check.isRunning() ? messages.text("calendar.check.running") : "");
    CalendarCheckWords words = new CalendarCheckWords(messages, ZoneId.systemDefault());
    groups.getChildren().setAll(check.groups().stream().map(one -> group(one, words)).toList());
    groups.setVisible(!check.groups().isEmpty());
  }

  private Node group(Group group, CalendarCheckWords words) {
    List<Node> lines = new ArrayList<>();
    lines.add(label(words.title(group.part()), "calendar-check-title"));
    group.lines().forEach(line -> lines.add(line(line, words)));
    VBox all = new VBox();
    all.getChildren().setAll(lines);
    all.getStyleClass().add("calendar-check-group");
    return all;
  }

  private static Node line(Line line, CalendarCheckWords words) {
    StackPane mark = new StackPane(icon(line.mark()).node());
    mark.getStyleClass().add("calendar-check-mark");
    mark.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
    mark.setAccessibleText(words.mark(line.mark()));
    Label about = label(words.title(line), "calendar-check-step");
    Label said = label(words.sentence(line), "calendar-check-said");
    HBox.setHgrow(said, Priority.ALWAYS);
    HBox row = new HBox(mark, about, said);
    row.getStyleClass()
        .addAll(
            "calendar-check-line", line.mark().name().toLowerCase(Locale.ROOT).replace('_', '-'));
    return row;
  }

  /** The shape says it; a colour only repeats it. */
  private static Icon icon(Mark mark) {
    return switch (mark) {
      case PASSED -> Icon.CHECK;
      case FAILED -> Icon.CLOSE;
      case NOT_RUN -> Icon.REMOVE;
      case RUNNING -> Icon.CLOCK;
    };
  }

  private void copy() {
    ClipboardContent content = new ClipboardContent();
    content.putString(source.report().apply(source.check().getValue()));
    status.setText(
        messages.text(
            Clipboard.getSystemClipboard().setContent(content)
                ? "calendar.check.copied"
                : "calendar.check.not-copied"));
  }

  private static Label label(String text, String styleClass) {
    Label label = new Label(text);
    label.getStyleClass().add(styleClass);
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    return label;
  }
}
