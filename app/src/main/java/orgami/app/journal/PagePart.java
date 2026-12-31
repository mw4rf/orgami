package orgami.app.journal;

import java.util.Optional;
import javafx.scene.AccessibleAction;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import orgami.app.theme.Icon;
import orgami.orgcore.tree.CheckboxState;

/**
 * A part of a row that the keyboard and the pointer reach.
 *
 * @param node what is clicked and spoken
 * @param ringed what gets the ring when it has the keyboard
 * @param act what a click on it does
 */
record PagePart(Kind kind, Node node, Node ringed, Runnable act) {
  PagePart(Kind kind, Node node, Runnable act) {
    this(kind, node, node, act);
  }

  /** What the part is. */
  enum Kind {
    WHERE,
    TITLE,
    HEADING,
    BOX,
    LINK
  }

  /** Words that can be clicked: a link, or a place that the page is in. */
  static final class Words extends Text {
    private final Runnable act;

    Words(String text, String spoken, Runnable act) {
      super(text);
      this.act = act;
      setAccessibleRole(AccessibleRole.HYPERLINK);
      setAccessibleText(spoken);
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (action == AccessibleAction.FIRE) {
        act.run();
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }
  }

  /** The box of an item. */
  static final class BoxMark extends StackPane {
    private final CheckboxState state;
    private final Runnable act;

    BoxMark(CheckboxState state, String spoken, Runnable act) {
      this.state = state;
      this.act = act;
      getStyleClass().add("page-box");
      switch (state) {
        case EMPTY -> {}
        case CHECKED -> getStyleClass().add("page-box-checked");
        case PARTIAL -> getStyleClass().add("page-box-partial");
      }
      icon().ifPresent(getChildren()::add);
      setPickOnBounds(true);
      setAccessibleRole(AccessibleRole.CHECK_BOX);
      setAccessibleText(spoken);
    }

    private Optional<Node> icon() {
      return switch (state) {
        case EMPTY -> Optional.empty();
        case CHECKED -> Optional.of(Icon.CHECK.node());
        case PARTIAL -> Optional.of(Icon.REMOVE.node());
      };
    }

    @Override
    public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
      return switch (attribute) {
        case SELECTED -> state == CheckboxState.CHECKED;
        case INDETERMINATE -> state == CheckboxState.PARTIAL;
        default -> super.queryAccessibleAttribute(attribute, parameters);
      };
    }

    @Override
    public void executeAccessibleAction(AccessibleAction action, Object... parameters) {
      if (action == AccessibleAction.FIRE) {
        act.run();
      } else {
        super.executeAccessibleAction(action, parameters);
      }
    }
  }
}
