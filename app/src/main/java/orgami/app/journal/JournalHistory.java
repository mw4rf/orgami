package orgami.app.journal;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The places that were shown in the Journal, in the order of the visits, and the one that is shown.
 * A place that is gone to while others are ahead takes their place, as in a browser. It is of one
 * window and ends with it.
 */
public final class JournalHistory {
  /** The first ones are forgotten beyond this. */
  static final int MOST = 200;

  /**
   * What the Journal shows.
   *
   * @param date the day, or one of the days of a longer time
   */
  public record JournalPlace(JournalLevel level, LocalDate date) {}

  private final List<JournalPlace> visits = new ArrayList<>();
  private int at = -1;

  /** A place is shown; nothing happens if it is the current one. */
  void visit(JournalPlace place) {
    if (current().filter(place::equals).isPresent()) {
      return;
    }
    visits.subList(at + 1, visits.size()).clear();
    visits.add(place);
    if (visits.size() > MOST) {
      visits.removeFirst();
    }
    at = visits.size() - 1;
  }

  /** The current place has gone on to another date by itself, as days that scroll do. */
  void follow(LocalDate date) {
    if (at >= 0) {
      visits.set(at, new JournalPlace(visits.get(at).level(), date));
    }
  }

  /** The place that is shown, or was last. */
  Optional<JournalPlace> current() {
    return at < 0 ? Optional.empty() : Optional.of(visits.get(at));
  }

  /**
   * Makes the place before or after the current one the current one.
   *
   * @param direction -1 or 1
   * @return that place, or nothing if there is none
   */
  Optional<JournalPlace> step(int direction) {
    if (!canStep(direction)) {
      return Optional.empty();
    }
    at += direction;
    return current();
  }

  boolean canStep(int direction) {
    int wanted = at + direction;
    return at >= 0 && wanted >= 0 && wanted < visits.size();
  }
}
