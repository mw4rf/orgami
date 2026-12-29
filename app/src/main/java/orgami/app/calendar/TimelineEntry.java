package orgami.app.calendar;

import javafx.scene.AccessibleRole;
import orgami.app.i18n.Messages;

/** An entry in a timeline: its time in a column, then the chip of the other calendar views. */
final class TimelineEntry extends TimelineLine {
  private static final double GAP = 1;

  private final Messages messages;
  private final ChipText time = new ChipText("timeline-time");
  private final EntryChip chip;
  private GridItem item;
  private double timeWidth;

  TimelineEntry(Messages messages) {
    super("timeline-entry", "selected");
    this.messages = messages;
    chip = new EntryChip(messages);
    // The line says it all.
    chip.setAccessibleRole(AccessibleRole.NODE);
    getChildren().addAll(time, chip);
  }

  GridItem item() {
    return item;
  }

  /** Takes another item that looks the same: no text changes. */
  void replace(GridItem value) {
    item = value;
  }

  void show(GridItem value) {
    item = value;
    time.setText(value.time().isEmpty() ? wholeDay(value) : value.time());
    DayArrangement.Place place =
        value.isDeadline() ? DayArrangement.Place.DEADLINES : DayArrangement.Place.ALL_DAY;
    chip.show(value.at(""), place, false, false);
    setAccessibleText(value.description());
    setAccessibleRoleDescription(chip.getAccessibleRoleDescription());
    requestLayout();
  }

  /** What stands in the column of the times of an entry without one. */
  private String wholeDay(GridItem value) {
    return messages.text(
        value.isDeadline()
            ? "timeline.deadline"
            : value.isClosed() ? "timeline.closed" : "calendar.all-day");
  }

  void setTimeWidth(double value) {
    if (timeWidth != value) {
      timeWidth = value;
      requestLayout();
    }
  }

  @Override
  void mark(boolean value, int position) {
    super.mark(value, position);
    chip.mark(value, position);
  }

  @Override
  protected void layoutChildren() {
    double height = getHeight();
    time.resizeRelocate(PADDING, 0, timeWidth, height);
    double left = PADDING + timeWidth;
    chip.place(left, GAP, Math.max(0, getWidth() - PADDING - left), height - 2 * GAP);
  }
}
