package orgami.app.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.IntSupplier;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import orgami.app.controls.CheckMark;
import orgami.app.controls.PageMeasures;
import orgami.app.controls.TaskMark;
import orgami.app.editor.LineFrame.Sign;
import orgami.orgcore.tree.CheckboxState;

/**
 * What a line of a page has beside its text: the box, the bullet or the number of an item, the
 * triangle of a title, the ground of a table or of a block. The nodes are children of the line that
 * are not managed.
 */
final class SignNodes {
  /** What the control does with the signs. */
  interface Signs {
    /** What a sign is, in words. */
    String describe(int line, Sign sign);

    /** Checks the box of a line, or folds what is below its title. */
    void press(int line);

    /** Marks the task of a title done, or opens it again. */
    void mark(int line);
  }

  /** A sign that can be pressed. */
  private static final class Mark extends StackPane {
    private final Sign sign;
    private final IntSupplier line;
    private final Signs signs;
    private boolean folded;

    Mark(Sign sign, IntSupplier line, Signs signs) {
      this.sign = sign;
      this.line = line;
      this.signs = signs;
      setAccessibleRole(
          sign instanceof LineFrame.Box || sign instanceof LineFrame.Task
              ? AccessibleRole.CHECK_BOX
              : AccessibleRole.BUTTON);
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case TEXT -> signs.describe(line.getAsInt(), sign);
        case SELECTED ->
            sign instanceof LineFrame.Task task
                ? task.done()
                : sign instanceof LineFrame.Box box && box.state() == CheckboxState.CHECKED;
        case INDETERMINATE ->
            sign instanceof LineFrame.Box box && box.state() == CheckboxState.PARTIAL;
        case EXPANDED -> !folded;
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (action == AccessibleAction.FIRE) {
        if (sign instanceof LineFrame.Task) {
          signs.mark(line.getAsInt());
        } else {
          signs.press(line.getAsInt());
        }
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }
  }

  private final IntSupplier line;
  private final Signs signs;
  private Sign sign = LineFrame.NONE;
  private boolean hasGround;
  private Region ground;
  private Region bullet;
  private Label number;
  private Mark mark;

  /** The state of a title, beside the triangle that is its {@link #mark}. */
  private Mark task;

  SignNodes(IntSupplier line, Signs signs) {
    this.line = line;
    this.signs = signs;
  }

  /**
   * Makes the nodes for a row; returns whether they are other ones than before.
   *
   * @param frame of its first line
   * @param last whether its last line is that of a table or of a block
   */
  boolean show(LineFrame frame, boolean last, boolean folded) {
    boolean other = !frame.sign().equals(sign) || frame.ground() != hasGround;
    if (other) {
      sign = frame.sign();
      hasGround = frame.ground();
      ground = hasGround ? region("page-fixed-ground") : null;
      if (ground != null) {
        ground.setViewOrder(1);
      }
      bullet = sign instanceof LineFrame.Bullet ? region("page-bullet") : null;
      Optional<String> text =
          switch (sign) {
            case LineFrame.Number(String one) -> Optional.of(one);
            case LineFrame.Box(_, Optional<String> one) -> one;
            default -> Optional.empty();
          };
      number = text.map(Label::new).orElse(null);
      if (number != null) {
        number.getStyleClass().add("page-mark");
        number.setManaged(false);
      }
      mark = null;
      if (sign instanceof LineFrame.Box(CheckboxState state, _)) {
        mark = new Mark(sign, line, signs);
        CheckMark.draw(mark, state);
      } else if (sign instanceof LineFrame.Triangle) {
        mark = new Mark(sign, line, signs);
        mark.getStyleClass().add("page-triangle");
      } else if (sign instanceof LineFrame.Task(_, _, int triangle) && triangle > 0) {
        mark = new Mark(new LineFrame.Triangle(triangle), line, signs);
        mark.getStyleClass().add("page-triangle");
      }
      task = null;
      if (sign instanceof LineFrame.Task(boolean done, boolean round, _)) {
        task = new Mark(sign, line, signs);
        task.getStyleClass().add("page-task");
        TaskMark.draw(task, round, done);
        task.setManaged(false);
      }
      if (mark != null) {
        mark.setManaged(false);
      }
    }
    if (mark != null) {
      mark.folded = folded;
    }
    if (ground != null) {
      ground.pseudoClassStateChanged(RowView.FIRST, frame.first());
      ground.pseudoClassStateChanged(RowView.LAST, last);
    }
    return other;
  }

  private static Region region(String styleClass) {
    Region region = new Region();
    region.getStyleClass().add(styleClass);
    region.setManaged(false);
    return region;
  }

  List<Node> nodes() {
    List<Node> nodes = new ArrayList<>();
    for (Node node : new Node[] {ground, bullet, number, mark, task}) {
      if (node != null) {
        nodes.add(node);
      }
    }
    return nodes;
  }

  /** The room that the signs before the text take. */
  double width(double em) {
    return switch (sign) {
      case LineFrame.Bullet _, LineFrame.Task _ -> PageMeasures.sign(em);
      case LineFrame.Number _ -> PageMeasures.number(em, number.prefWidth(-1));
      case LineFrame.Box _ ->
          PageMeasures.sign(em)
              + (number == null ? 0 : PageMeasures.number(em, number.prefWidth(-1)));
      case LineFrame.Triangle _, LineFrame.None _ -> 0;
    };
  }

  /**
   * Places the signs.
   *
   * @param text where the text starts
   * @param middle of its first line on the screen
   * @param width of the line, with its insets
   */
  void place(double em, double text, double middle, double width, double height, double right) {
    double at = text - width(em);
    if (ground != null) {
      double pad = PageMeasures.block(em);
      ground.resizeRelocate(text - pad, 0, width - right + 2 * pad - text, height);
    }
    if (bullet != null) {
      double size = PageMeasures.bullet(em);
      bullet.resizeRelocate(
          at + PageMeasures.beforeBullet(em), Math.round(middle - size / 2), size, size);
    }
    if (number != null) {
      double high = number.prefHeight(-1);
      number.resizeRelocate(at, Math.round(middle - high / 2), number.prefWidth(-1), high);
      at += PageMeasures.number(em, number.prefWidth(-1));
    }
    if (mark != null) {
      boolean box = sign instanceof LineFrame.Box;
      double size = box ? PageMeasures.box(em) : PageMeasures.triangle(em);
      mark.resizeRelocate(
          box ? at : at - PageMeasures.gutter(em), Math.round(middle - size / 2), size, size);
    }
    if (task != null) {
      double size = PageMeasures.box(em);
      task.resizeRelocate(at, Math.round(middle - size / 2), size, size);
    }
  }

  /** The sign that can be pressed, or null. */
  Node mark() {
    return mark;
  }

  /** The state of a title, which can be pressed too, or null. */
  Node task() {
    return task;
  }

  boolean isOnTask(double x, double y) {
    return task != null && task.getBoundsInParent().contains(x, y);
  }

  /** Whether a point is on the sign that can be pressed. */
  boolean isOnMark(double x, double y) {
    return mark != null && mark.getBoundsInParent().contains(x, y);
  }
}
