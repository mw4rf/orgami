package orgami.engine.view;

import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.Dependencies;
import orgami.engine.operations.Dependencies.Blocker;
import orgami.engine.operations.Dependencies.Cause;
import orgami.engine.preferences.AgendaPreferences.DimBlocked;
import orgami.engine.preferences.Preferences;

/**
 * How lists and the calendar show the tasks that have to wait, as {@code
 * org-agenda-dim-blocked-tasks} says: only if the preferences make some wait. Immutable.
 */
public final class BlockedTasks {
  private final DimBlocked wanted;
  private final Dependencies dependencies;

  public BlockedTasks(Preferences preferences) {
    this.wanted = preferences.agenda().dimBlocked();
    this.dependencies = new Dependencies(preferences.todo());
  }

  /** How an entry is shown. */
  public enum Look {
    PLAIN,
    DIMMED,
    HIDDEN
  }

  /**
   * Returns how a line of the agenda is shown. A line {@code %%(…)} of an entry is no task: it is
   * never pale nor left out, as in Org, which gives it no {@code org-hd-marker} to ask about. A
   * date of a task is one, computed or not.
   */
  public Look look(AgendaItem item) {
    return switch (item.kind()) {
      case SEXP, DIARY -> Look.PLAIN;
      default -> look(item.entry());
    };
  }

  /**
   * Returns how an entry is shown. One that waits for its checkboxes is never left out, as for Org
   * (oracle {@code tasks/checkboxes.org.*hide.blocked}).
   */
  public Look look(EntryInfo entry) {
    if (wanted == DimBlocked.NO) {
      return Look.PLAIN;
    }
    Optional<Blocker> blocker = dependencies.ofTask(entry);
    if (blocker.isEmpty()) {
      return Look.PLAIN;
    }
    return wanted == DimBlocked.HIDE && blocker.get().cause() != Cause.CHECKBOX
        ? Look.HIDDEN
        : Look.DIMMED;
  }
}
