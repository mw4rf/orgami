package orgami.app.controls;

import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.ReminderRow;

/**
 * The node of a reminder of the system. It is read and not selected: its circle is no box, and a
 * click anywhere shows the rest of it. Its surface is that of the reminders in the calendar.
 */
final class ReminderLine extends ListLine {
  private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");
  static final double GAP = 10;

  /** Where the circle is. */
  static final double MARK_X = RowLayout.PADDING + GAP;

  private static final double INSET = 2;

  /** Behind the texts, so that the stylesheet can make the colour pale. */
  private final Region surface = new Region();

  private final ReminderMark mark = new ReminderMark();
  private final Label time = new Label();
  private final Label title = new Label();
  private final Label lateness = new Label();
  private final CalendarLabels calendar = new CalendarLabels("system-reminder-calendar");
  private ReminderRow item;
  private RowLayout layout;

  ReminderLine(Messages messages) {
    super("system-reminder-line");
    surface.getStyleClass().add("system-reminder-surface");
    surface.setMouseTransparent(true);
    time.getStyleClass().add("system-reminder-time");
    title.getStyleClass().add("system-reminder-title");
    lateness.getStyleClass().add("system-reminder-lateness");
    setAccessibleRoleDescription(messages.text("calendar.item.reminder"));
    getChildren().addAll(surface, mark, time, title, lateness);
    getChildren().addAll(calendar.nodes());
  }

  ReminderRow item() {
    return item;
  }

  void place(RowLayout value) {
    if (!value.equals(layout)) {
      layout = value;
      requestLayout();
    }
  }

  void show(ReminderRow value, RowLayout place) {
    item = value;
    layout = place;
    value.tint().apply(this);
    mark.show(value.reminder());
    pseudoClassStateChanged(DONE, value.reminder().done());
    time.setText(value.time());
    title.setText(value.title());
    lateness.setText(value.lateness());
    calendar.show(value.calendar(), value.calendars());
    setAccessibleText(value.description());
    requestLayout();
  }

  /** The title comes first when there is not enough room for all, then the lateness. */
  @Override
  protected void layoutChildren() {
    double height = getHeight();
    double left = RowLayout.PADDING;
    double right = layout.width() - RowLayout.PADDING;
    surface.resizeRelocate(left, INSET, Math.max(0, right - left), height - 2 * INSET);
    left += GAP;
    right -= GAP;
    mark.resizeRelocate(
        left, Math.round((height - ReminderMark.SIZE) / 2), ReminderMark.SIZE, ReminderMark.SIZE);
    left += ReminderMark.SIZE + GAP;
    double timeWidth =
        time.getText().isEmpty()
            ? 0
            : Math.min(Math.ceil(time.prefWidth(-1)), Math.max(0, right - left));
    time.resizeRelocate(left, 0, timeWidth, height);
    left += timeWidth == 0 ? 0 : timeWidth + GAP;
    double titleWidth = Math.ceil(title.prefWidth(-1));
    double late = lateness.getText().isEmpty() ? 0 : GAP + Math.ceil(lateness.prefWidth(-1));
    boolean withLateness = late > 0 && left + titleWidth + late <= right;
    double calendarWidth = calendar.width();
    double end = right;
    boolean withCalendar =
        (late == 0 || withLateness) && left + titleWidth + late + GAP + calendarWidth <= right;
    calendar.place(right, height, withCalendar);
    if (withCalendar && calendarWidth > 0) {
      end -= calendarWidth + GAP;
    }
    lateness.setVisible(withLateness);
    lateness.resizeRelocate(end - late + GAP, 0, Math.max(0, late - GAP), height);
    if (withLateness) {
      end -= late;
    }
    title.resizeRelocate(left, 0, Math.max(0, Math.min(titleWidth, end - left)), height);
  }
}
