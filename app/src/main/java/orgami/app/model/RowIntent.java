package orgami.app.model;

import java.util.List;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.platform.SystemEvent;
import orgami.app.platform.SystemReminder;

/**
 * What the user asks for in a list. The list does nothing itself: it hands the intent to a {@link
 * Handler}, and shows the result when it receives another {@link AgendaList}.
 */
public sealed interface RowIntent {
  /** Shows the entry in full: a double click, or Enter. */
  record Open(EntryRow row) implements RowIntent {}

  /** Finishes open tasks, reopens finished ones: the mark on the left, or the command. */
  record ToggleDone(List<EntryRow> rows) implements RowIntent {
    public ToggleDone {
      rows = List.copyOf(rows);
    }
  }

  /** Chooses another keyword: a click on the badge. */
  record ChooseState(EntryRow row) implements RowIntent {}

  /** Shows what can be done with the entry: the secondary button on the row. */
  record ShowMenu(EntryRow row) implements RowIntent {}

  /** Changes a date: a click on it. */
  record ChangeDate(EntryRow row, DateMark.Kind kind) implements RowIntent {}

  /**
   * Orders the rows of the list differently, without a change of any file.
   *
   * @param criterion as {@code sort} in a view (plan/CONFIG.md §7); empty for the order of the view
   */
  record Sort(int block, String criterion) implements RowIntent {}

  /**
   * Lists the entries of other days in a block that has a period, without a change of any file.
   *
   * @param dates as a query writes them; empty for those of the view
   */
  record ChangePeriod(int block, String dates) implements RowIntent {}

  /** Asks for the first and the last day of a period of its own. */
  record ChooseDays(int block) implements RowIntent {}

  /** Shows what there is to know of an event of the calendar of the system, which is no entry. */
  record ShowEvent(SystemEvent event) implements RowIntent {}

  /** The same for a reminder of the system. */
  record ShowReminder(SystemReminder reminder) implements RowIntent {}

  /** Folds the group of reminders of the system that can be, or unfolds it. */
  record FoldReminders(boolean open) implements RowIntent {}

  /** Receives the intents, on the JavaFX Application Thread. */
  @FunctionalInterface
  interface Handler {
    void handle(RowIntent intent);
  }
}
