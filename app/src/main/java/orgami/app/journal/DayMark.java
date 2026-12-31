package orgami.app.journal;

import javafx.css.PseudoClass;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import orgami.app.i18n.Messages;
import orgami.app.journal.DayLines.EntryLine;
import orgami.app.model.DateMark;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.theme.Icon;

/**
 * The mark of an entry among the lines of a day: the state of a task, round beside a time and
 * square without one; a dot for what is no task. That of an open task that is under way has a dot
 * inside its ring.
 */
final class DayMark extends StackPane {
  private static final PseudoClass SOON = PseudoClass.getPseudoClass("soon");
  private static final PseudoClass OVERDUE = PseudoClass.getPseudoClass("overdue");

  private static final PseudoClass UNDER_WAY = PseudoClass.getPseudoClass("under-way");

  private final boolean done;
  private final boolean canBeUnderWay;

  /** What a click does; null where the mark is a drawing only. */
  private Runnable act;

  /** Makes a mark that is a drawing only. */
  DayMark(EntryLine line) {
    this(line.row(), line.start().isPresent());
  }

  /**
   * Makes a mark that is a drawing only.
   *
   * @param round whether that of a task is a ring, which can be under way, and not a box
   */
  private DayMark(EntryRow row, boolean round) {
    boolean task = row.keyword().isPresent();
    done = task && row.done();
    canBeUnderWay = task && !done && round;
    getStyleClass()
        .addAll("day-mark", !task ? "day-mark-none" : round ? "day-mark-round" : "day-mark-box");
    if (!task) {
      Region dot = new Region();
      dot.getStyleClass().add("day-mark-dot");
      getChildren().add(dot);
    } else if (done) {
      getStyleClass().add("day-mark-done");
      getChildren().add(Icon.CHECK.node());
    }
  }

  /**
   * Makes a mark that marks a task done, or open again.
   *
   * @param writable whether that can be written; else the mark is out of use
   */
  DayMark(EntryRow row, boolean round, boolean writable, Messages messages, Runnable toggle) {
    this(row, round);
    if (row.keyword().isEmpty()) {
      return;
    }
    setDisable(!writable);
    act = toggle;
    setPickOnBounds(true);
    setAccessibleRole(AccessibleRole.CHECK_BOX);
    setAccessibleText(messages.text(done ? "row.done.unmark" : "row.done.mark"));
    setOnMouseClicked(event -> {
      event.consume();
      if (event.getButton() == MouseButton.PRIMARY) {
        act.run();
      }
    });
  }

  /** Says whether the entry has started and is not over: {@link EntryLine#isUnderWay}. */
  void underWay(boolean value) {
    if (!canBeUnderWay || value == !getChildren().isEmpty()) {
      return;
    }
    pseudoClassStateChanged(UNDER_WAY, value);
    if (value) {
      Region dot = new Region();
      dot.getStyleClass().add("day-mark-now");
      getChildren().add(dot);
    } else {
      getChildren().clear();
    }
  }

  /** Returns the date of a deadline with its flag, which says too that it is near or late. */
  static Label deadline(DateMark date) {
    Label label = new Label(date.text(), Icon.DEADLINE.node());
    label.getStyleClass().add("journal-row-deadline");
    label.setMinWidth(USE_PREF_SIZE);
    label.pseudoClassStateChanged(SOON, date.tone() == DateMark.Tone.SOON);
    label.pseudoClassStateChanged(OVERDUE, date.tone() == DateMark.Tone.OVERDUE);
    return label;
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return attribute == AccessibleAttribute.SELECTED
        ? done
        : super.queryAccessibleAttribute(attribute, parameters);
  }

  @Override
  public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
    if (act != null && action == AccessibleAction.FIRE) {
      act.run();
    } else {
      super.executeAccessibleAction(action, parameters);
    }
  }
}
