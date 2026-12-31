package orgami.engine.operations;

import java.util.Objects;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;

/**
 * How entries are refiled where the command does not say it.
 *
 * @param place among the entries of the new parent
 * @param log what is recorded, unless a {@code #+STARTUP:} line of the file says it
 */
public record RefileRules(RefilePlace place, LogMode log) {
  public RefileRules {
    Objects.requireNonNull(place);
    Objects.requireNonNull(log);
  }

  /** Returns what the preferences say, as {@code org-reverse-note-order} and its likes do. */
  public static RefileRules of(Preferences preferences) {
    return new RefileRules(
        switch (preferences.refile().position()) {
          case FIRST_CHILD -> RefilePlace.FIRST;
          case LAST_CHILD -> RefilePlace.LAST;
        },
        preferences.log().refile());
  }
}
