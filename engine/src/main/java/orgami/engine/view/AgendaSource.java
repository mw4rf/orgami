package orgami.engine.view;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import orgami.engine.index.FileOutline;
import orgami.engine.preferences.LogRecordKind;

/** Gives the lines of the agenda. A pure function of its arguments. */
@FunctionalInterface
public interface AgendaSource {
  /**
   * Returns what the agenda lists, day after day, each day in the order of the agenda, then what
   * has no day. Hidden entries are not there.
   *
   * @param files in the order in which items that are equal otherwise are listed
   * @param last included, not before {@code first}
   * @param today the day that has the reminders and the warnings, if it is one of the days
   */
  List<AgendaItem> items(List<FileOutline> files, LocalDate first, LocalDate last, LocalDate today);

  /**
   * Returns the same agenda with other records of the log: those of these kinds, whatever the
   * preferences say. A source that has no log returns itself.
   */
  default AgendaSource withLog(Set<LogRecordKind> kinds) {
    return this;
  }

  /**
   * Returns the same agenda with habits on all the days of their scheduled dates, whatever the
   * preferences say. A source that has no habit returns itself.
   */
  default AgendaSource withHabitsOnEveryDay() {
    return this;
  }

  /**
   * Returns the same agenda with all the repeats after today, whatever the preferences say. A
   * source that has no repeat returns itself.
   */
  default AgendaSource withEveryRepeat() {
    return this;
  }

  /**
   * Returns the same agenda with the entries listed for their scheduled dates also where they are
   * listed for their deadlines, whatever the preferences say. A source that lists no entry twice
   * returns itself.
   */
  default AgendaSource withScheduledBesideDeadline() {
    return this;
  }

  /**
   * Returns the same agenda without the inactive timestamps, whatever the preferences say. To leave
   * their lines out would not do: beside one, Emacs may take an active range for another. A source
   * that has none returns itself.
   */
  default AgendaSource withoutInactive() {
    return this;
  }
}
