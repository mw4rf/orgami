package orgami.engine.agenda;

import java.time.LocalDate;
import java.util.List;

/**
 * A day of the agenda.
 *
 * @param occurrences in the order of {@link Occurrence#EMACS_ORDER}, possibly none
 */
public record AgendaDay(LocalDate date, List<Occurrence> occurrences) {
  public AgendaDay {
    occurrences = List.copyOf(occurrences);
  }
}
