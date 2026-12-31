package orgami.app.calendar;

import java.util.List;
import javafx.css.PseudoClass;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;

/** The "+N" in the place of the entries for which there is no room. */
final class MoreMark extends Region {
  private static final PseudoClass SELECTED = PseudoClass.getPseudoClass("selected");

  private final Messages messages;
  private final ChipText label = new ChipText("more-text");
  private List<GridItem> items = List.of();
  private int day;
  private boolean selected;
  private int index;

  MoreMark(Messages messages) {
    this.messages = messages;
    getStyleClass().add("more-mark");
    setAccessibleRole(AccessibleRole.LIST_ITEM);
    setAccessibleRoleDescription(messages.text("calendar.more.role"));
    setManaged(false);
    getChildren().add(label);
  }

  List<GridItem> items() {
    return items;
  }

  int day() {
    return day;
  }

  void show(int onDay, List<GridItem> hidden) {
    day = onDay;
    items = hidden;
    String text = messages.text("calendar.more", hidden.size());
    if (!label.getText().equals(text)) {
      label.setText(text);
      requestLayout();
    }
    boolean onlyEntries = hidden.stream().allMatch(item -> item.event().isEmpty());
    setAccessibleText(
        onlyEntries
            ? messages.count("calendar.more.name", hidden.size())
            : messages.text(
                "calendar.more.name.mixed", SystemEventItems.count(hidden.stream(), messages)));
  }

  /** Returns the width that a number needs with some room at its sides. */
  double wantedWidth() {
    return label.wantedWidth() + 8;
  }

  void mark(boolean value, int position) {
    index = position;
    if (selected != value) {
      selected = value;
      pseudoClassStateChanged(SELECTED, value);
      notifyAccessibleAttributeChanged(AccessibleAttribute.SELECTED);
    }
  }

  @Override
  protected void layoutChildren() {
    label.resizeRelocate(0, 0, getWidth(), getHeight());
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
