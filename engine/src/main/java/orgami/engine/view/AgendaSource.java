package orgami.engine.view;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import orgami.engine.index.FileOutline;

/** Gives the lines of the agenda. A pure function of its arguments. */
@FunctionalInterface
public interface AgendaSource {
  /**
   * Returns what the agenda lists, day after day, each day in the order of the agenda. Hidden
   * entries are not there.
   *
   * @param last included, not before {@code first}
   * @param today the day that has the reminders and the warnings, if it is one of the days
   */
  List<AgendaItem> items(
      Collection<FileOutline> files, LocalDate first, LocalDate last, LocalDate today);
}
