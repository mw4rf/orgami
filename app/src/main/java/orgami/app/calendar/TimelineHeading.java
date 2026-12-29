package orgami.app.calendar;

import java.time.LocalDate;
import javafx.css.PseudoClass;
import javafx.scene.control.Label;
import orgami.app.i18n.Messages;
import orgami.app.model.DateWords;

/** The heading of a day in a timeline: its name and date, and how many entries it has. */
final class TimelineHeading extends TimelineLine {
  private static final PseudoClass TODAY = PseudoClass.getPseudoClass("today");
  private static final double GAP = 4;

  private final Messages messages;
  private final Label name = new Label();
  private final Label count = new Label();
  private LocalDate date;

  TimelineHeading(Messages messages) {
    super("timeline-heading", "cursor");
    this.messages = messages;
    name.getStyleClass().add("timeline-day");
    count.getStyleClass().add("timeline-count");
    for (Label label : new Label[] {name, count}) {
      label.setManaged(false);
      label.setMouseTransparent(true);
    }
    // JavaFX has no role for a heading.
    setAccessibleRoleDescription(messages.text("timeline.heading.role"));
    getChildren().addAll(name, count);
  }

  LocalDate date() {
    return date;
  }

  void show(TimelineDay day, LocalDate today) {
    date = day.date();
    name.setText(new DateWords(messages, today).title(date));
    count.setText(
        day.items().isEmpty()
            ? messages.text("calendar.day.empty")
            : messages.count("count.entries", day.items().size()));
    pseudoClassStateChanged(TODAY, date.equals(today));
    setAccessibleText(messages.text("calendar.day.name", name.getText(), count.getText()));
    requestLayout();
  }

  @Override
  protected void layoutChildren() {
    double height = getHeight();
    double left = PADDING - name.getPadding().getLeft();
    double right = getWidth() - PADDING;
    double nameWidth = Math.min(Math.ceil(name.prefWidth(-1)), Math.max(0, right - left));
    double nameHeight = Math.ceil(name.prefHeight(-1));
    // Nearer to the entries of the day than to those of the day before.
    double top = Math.max(0, Math.round((height - nameHeight) * 0.75));
    name.resizeRelocate(left, top, nameWidth, nameHeight);
    double countWidth = Math.ceil(count.prefWidth(-1));
    double x = left + nameWidth + GAP;
    count.setVisible(x + countWidth <= right);
    count.resizeRelocate(x, top, countWidth, nameHeight);
  }
}
