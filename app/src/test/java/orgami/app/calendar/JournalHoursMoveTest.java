package orgami.app.calendar;

import java.time.LocalDateTime;
import java.util.function.Supplier;
import orgami.app.i18n.Messages;
import orgami.app.journal.DayHours;

/**
 * The same in the grid that the Journal has. It has seven days here, as some of the cases go from
 * one day to another; the one day of the page is in {@code JournalHoursTest}.
 */
class JournalHoursMoveTest extends TimeGridMoveTest {
  @Override
  TimeGridView grid(Messages messages, Supplier<LocalDateTime> clock) {
    return DayHours.grid(messages, clock);
  }

  @Override
  String imageName() {
    return "journal-hours-week";
  }
}
