package orgami.app.platform;

import java.util.Objects;
import java.util.Optional;

/**
 * A calendar, or a list of reminders, in which an item is found (DEC-053). Its names are shown and
 * go nowhere else: into no file, export, log or diagnostics, and so not into {@link #toString}.
 *
 * @param calendar its name
 * @param account that of the system which has it
 * @param color as {@code #rrggbb}
 */
public record FoundIn(String calendar, Optional<String> account, Optional<String> color) {
  public FoundIn {
    Objects.requireNonNull(calendar);
    account = SystemEvent.usable(account);
    Objects.requireNonNull(color);
  }

  /** Says nothing of its content: a log or a report may hold this. */
  @Override
  public String toString() {
    return "FoundIn[]";
  }
}
