package orgami.app.controls;

import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.EventRow;

/**
 * The node of an event of the calendar of the system. It is read and not selected; a click shows
 * the rest of it. Its surface is that of the events in the calendar.
 */
final class EventLine extends ListLine {
  private static final double GAP = 10;
  private static final double INSET = 2;

  /** Behind the texts, so that the stylesheet can make the colour pale. */
  private final Region surface = new Region();

  private final Label time = new Label();
  private final Label title = new Label();
  private final Label calendar = new Label();
  private EventRow item;
  private RowLayout layout;

  EventLine(Messages messages) {
    super("event-line");
    surface.getStyleClass().add("event-surface");
    surface.setMouseTransparent(true);
    time.getStyleClass().add("event-time");
    title.getStyleClass().add("event-title");
    calendar.getStyleClass().add("event-calendar");
    setAccessibleRoleDescription(messages.text("calendar.item.event"));
    getChildren().addAll(surface, time, title, calendar);
  }

  EventRow item() {
    return item;
  }

  void place(RowLayout value) {
    if (!value.equals(layout)) {
      layout = value;
      requestLayout();
    }
  }

  void show(EventRow value, RowLayout place) {
    item = value;
    layout = place;
    value.tint().apply(this);
    time.setText(value.time());
    title.setText(value.title());
    calendar.setText(value.calendar());
    setAccessibleText(value.description());
    requestLayout();
  }

  /** The title comes first when there is not enough room for all. */
  @Override
  protected void layoutChildren() {
    double height = getHeight();
    double left = RowLayout.PADDING;
    double right = layout.width() - RowLayout.PADDING;
    surface.resizeRelocate(left, INSET, Math.max(0, right - left), height - 2 * INSET);
    left += GAP;
    right -= GAP;
    double timeWidth = Math.min(Math.ceil(time.prefWidth(-1)), Math.max(0, right - left));
    time.resizeRelocate(left, 0, timeWidth, height);
    left += timeWidth + GAP;
    double titleWidth = Math.ceil(title.prefWidth(-1));
    double calendarWidth = Math.ceil(calendar.prefWidth(-1));
    boolean withCalendar = left + titleWidth + GAP + calendarWidth <= right;
    calendar.setVisible(withCalendar);
    calendar.resizeRelocate(right - calendarWidth, 0, calendarWidth, height);
    double end = withCalendar ? right - calendarWidth - GAP : right;
    title.resizeRelocate(left, 0, Math.max(0, Math.min(titleWidth, end - left)), height);
  }
}
