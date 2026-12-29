package orgami.app.calendar;

import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.layout.Region;

/** A line of a timeline, whatever it shows. It serves one line after another. */
abstract sealed class TimelineLine extends Region permits TimelineHeading, TimelineEntry {
  static final double PADDING = 12;

  private final PseudoClass marked;
  private int index;
  private boolean selected;

  /**
   * @param marked the state of the line when the cursor is on it
   */
  TimelineLine(String styleClass, String marked) {
    this.marked = PseudoClass.getPseudoClass(marked);
    getStyleClass().add(styleClass);
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    // Placed by the list, and a layout root: a change inside does not lay out the list.
    setManaged(false);
  }

  void mark(boolean value, int position) {
    index = position;
    if (selected != value) {
      selected = value;
      pseudoClassStateChanged(marked, value);
      notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
    }
  }

  @Override
  public Object queryAccessibleAttribute(AccessibleAttribute attribute, Object... parameters) {
    return switch (attribute) {
      case INDEX -> index;
      case SELECTED -> selected;
      default -> super.queryAccessibleAttribute(attribute, parameters);
    };
  }
}
