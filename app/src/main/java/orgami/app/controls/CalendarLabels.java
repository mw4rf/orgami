package orgami.app.controls;

import java.util.Optional;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import orgami.app.model.CalendarsShort;

/**
 * The calendar of an event or of a reminder of the system, at the right of its row: the name of the
 * first one that has it, then how many others do, muted. The tooltip of both names all of them.
 */
public final class CalendarLabels {
  private static final double GAP = 5;

  private final Label name = new Label();
  private final Label more = new Label();

  public CalendarLabels(String styleClass) {
    name.getStyleClass().add(styleClass);
    more.getStyleClass().addAll(styleClass, "more-calendars");
    more.setMinWidth(Label.USE_PREF_SIZE);
    more.setVisible(false);
    more.setManaged(false);
  }

  public Label name() {
    return name;
  }

  public Label more() {
    return more;
  }

  /**
   * @param all the names of all of them; empty if there is one
   */
  public void show(CalendarsShort calendars, String all) {
    name.setText(calendars.first());
    more.setText(calendars.more());
    more.setManaged(!calendars.more().isEmpty());
    more.setVisible(!calendars.more().isEmpty());
    Optional<Tooltip> tooltip = Optional.of(all).filter(text -> !text.isEmpty()).map(Tooltip::new);
    name.setTooltip(tooltip.orElse(null));
    more.setTooltip(tooltip.orElse(null));
  }

  double width() {
    return Math.ceil(name.prefWidth(-1)) + moreWidth();
  }

  private double moreWidth() {
    return more.isManaged() ? GAP + Math.ceil(more.prefWidth(-1)) : 0;
  }

  /** Puts both with their end at a place, or hides them. */
  void place(double right, double height, boolean shown) {
    name.setVisible(shown);
    more.setVisible(shown && more.isManaged());
    double start = right - width();
    double nameWidth = Math.ceil(name.prefWidth(-1));
    name.resizeRelocate(start, 0, nameWidth, height);
    more.resizeRelocate(start + nameWidth + GAP, 0, Math.ceil(more.prefWidth(-1)), height);
  }

  /** Both, for a row that places them itself. */
  Node[] nodes() {
    return new Node[] {name, more};
  }
}
