package orgami.app.journal;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.beans.value.ObservableValue;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Skin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import orgami.app.i18n.Messages;
import orgami.orgcore.tree.CheckboxState;

/**
 * What there is to do on a page, to be checked. A box changes once the file has the change, and not
 * by the click.
 */
final class TaskList {
  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");

  /** How many are shown: the page has all of them. */
  private static final int LIMIT = 100;

  private final Messages messages;
  private final ObservableValue<Boolean> disabled;
  private final Consumer<PageTask> check;
  private final PartList node;

  /** Those in sight, which are used again so that the keyboard stays where it is. */
  private final List<TaskBox> boxes = new ArrayList<>();

  /**
   * @param disabled whether nothing can be checked, as in a file that is read only
   * @param check asks to check a task, or to open it again
   */
  TaskList(
      Messages messages,
      ObservableValue<Boolean> disabled,
      Consumer<PageTask> check,
      Runnable elsewhere) {
    this.messages = messages;
    this.disabled = disabled;
    this.check = check;
    Label title = new Label(messages.text("agenda.panel.tasks"));
    title.getStyleClass().add("part-title");
    node = new PartList(title, elsewhere);
    node.getStyleClass().add("task-list");
  }

  PartList node() {
    return node;
  }

  void show(List<PageTask> tasks) {
    List<PageTask> shown = tasks.subList(0, Math.min(LIMIT, tasks.size()));
    while (boxes.size() > shown.size()) {
      boxes.removeLast();
    }
    for (int i = 0; i < shown.size(); i++) {
      if (i == boxes.size()) {
        boxes.add(new TaskBox());
      }
      boxes.get(i).show(shown.get(i));
    }
    List<Node> rows = new ArrayList<>(boxes);
    if (tasks.isEmpty()) {
      rows.add(remark(messages.text("agenda.panel.no-task")));
    } else if (tasks.size() > shown.size()) {
      rows.add(remark(messages.count("backlinks.more", tasks.size() - shown.size())));
    }
    node.setRows(rows);
  }

  static Label remark(String text) {
    Label remark = new Label(text);
    remark.getStyleClass().add("part-remark");
    remark.setWrapText(true);
    return remark;
  }

  private final class TaskBox extends CheckBox {
    private PageTask task;

    TaskBox() {
      getStyleClass().add("task-box");
      setWrapText(true);
      setMinWidth(0);
      setMaxWidth(Double.MAX_VALUE);
      disableProperty().bind(disabled);
      addEventHandler(
          KeyEvent.KEY_PRESSED,
          event -> {
            if (event.getCode() == KeyCode.ENTER) {
              event.consume();
              fire();
            }
          });
    }

    void show(PageTask value) {
      task = value;
      setText(value.text());
      setIndeterminate(value.state() == CheckboxState.PARTIAL);
      setSelected(value.state() == CheckboxState.CHECKED);
      pseudoClassStateChanged(DONE, value.state() == CheckboxState.CHECKED);
      draw();
    }

    @Override
    protected Skin<?> createDefaultSkin() {
      Skin<?> skin = super.createDefaultSkin();
      draw();
      return skin;
    }

    /** The box is drawn as those of a page are. */
    private void draw() {
      if (task == null) {
        return;
      }
      getChildren().stream()
          .filter(StackPane.class::isInstance)
          .map(StackPane.class::cast)
          .filter(part -> part.getStyleClass().contains("box"))
          .forEach(box -> PagePart.BoxMark.draw(box, task.state()));
    }

    @Override
    public void fire() {
      if (!isDisabled()) {
        check.accept(task);
      }
    }
  }
}
