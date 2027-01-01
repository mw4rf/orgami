package orgami.app.shell;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import orgami.app.calendar.CalendarChanges;
import orgami.app.controls.RowDrag;
import orgami.app.i18n.Messages;
import orgami.app.journal.JournalPage;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.write.SelectedEntry;
import orgami.app.write.TimeBlock;

/**
 * Drags the lines of the Journal onto a day of the row of its week, where they are scheduled. Used
 * on the JavaFX Application Thread.
 */
final class DayDrops implements RowDrag {
  private final JournalPage page;
  private final CalendarChanges changes;
  private final EntryActions actions;
  private final Messages messages;

  /** The day under the pointer. */
  private Optional<LocalDate> day = Optional.empty();

  DayDrops(JournalPage page, CalendarChanges changes, EntryActions actions, Messages messages) {
    this.page = page;
    this.changes = changes;
    this.actions = actions;
    this.messages = messages;
  }

  @Override
  public Optional<String> obstacle(EntryRow row) {
    return TimeBlocks.obstacle(row, changes, messages);
  }

  @Override
  public void refused(EntryRow row, String obstacle) {
    actions.refuse(EntryDates.SET_DATE, new SelectedEntry(row.entry()), obstacle);
  }

  @Override
  public void move(List<EntryRow> rows, double sceneX, double sceneY, boolean fine) {
    mark(page.weekDayAt(sceneX, sceneY));
  }

  @Override
  public void drop(List<EntryRow> rows) {
    Optional<LocalDate> wanted = day;
    mark(Optional.empty());
    wanted.ifPresent(on ->
        actions.drop(
            rows.stream().map(EntryRow::entry).distinct().toList(),
            new TimeBlock(on, Optional.empty())));
  }

  @Override
  public void cancel() {
    mark(Optional.empty());
  }

  private void mark(Optional<LocalDate> wanted) {
    day = wanted;
    page.markWeekDay(wanted);
  }
}
