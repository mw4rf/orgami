package orgami.app.shell;

import java.util.List;
import java.util.Optional;
import orgami.app.calendar.CalendarChanges;
import orgami.app.controls.RowDrag;
import orgami.app.i18n.Messages;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.views.CalendarPage;
import orgami.app.write.SelectedEntry;
import orgami.app.write.TimeBlock;

/**
 * Drags the entries of a list onto the calendar beside it, where they are scheduled. Used on the
 * JavaFX Application Thread.
 */
final class TimeBlocks implements RowDrag {
  private final CalendarPage calendar;
  private final CalendarChanges changes;
  private final EntryActions actions;
  private final Messages messages;

  TimeBlocks(
      CalendarPage calendar, CalendarChanges changes, EntryActions actions, Messages messages) {
    this.calendar = calendar;
    this.changes = changes;
    this.actions = actions;
    this.messages = messages;
  }

  @Override
  public Optional<String> obstacle(EntryRow row) {
    return obstacle(row, changes, messages);
  }

  /** Why an entry cannot be dragged to any day, in words for the user. */
  static Optional<String> obstacle(EntryRow row, CalendarChanges changes, Messages messages) {
    SelectedEntry entry = new SelectedEntry(row.entry());
    return changes
        .obstacle(entry)
        .or(() -> TimeBlock.loss(entry).map(loss -> messages.text(loss.key())))
        .map(why -> messages.text("row.not-dragged", why));
  }

  @Override
  public void refused(EntryRow row, String obstacle) {
    calendar.refuse(obstacle);
  }

  @Override
  public void move(List<EntryRow> rows, double sceneX, double sceneY, boolean fine) {
    calendar.bring(rows, sceneX, sceneY, fine);
  }

  @Override
  public void drop(List<EntryRow> rows) {
    calendar
        .takeIn()
        .ifPresent(
            block -> actions.drop(rows.stream().map(EntryRow::entry).distinct().toList(), block));
  }

  @Override
  public void cancel() {
    calendar.sendAway();
    calendar.refuse("");
  }
}
