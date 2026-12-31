package orgami.app.history;

import java.time.LocalDate;
import java.util.Objects;

/** The time that the page {@link ChangesPage} tells the changes of. */
public sealed interface ChangesPeriod {
  /** Since what the last exchange with another machine brought, that included. */
  record SinceExchange() implements ChangesPeriod {}

  record Today() implements ChangesPeriod {}

  record Yesterday() implements ChangesPeriod {}

  /** Today and the six days before. */
  record SevenDays() implements ChangesPeriod {}

  /** Since the start of a day. */
  record Since(LocalDate day) implements ChangesPeriod {
    public Since {
      Objects.requireNonNull(day);
    }
  }
}
