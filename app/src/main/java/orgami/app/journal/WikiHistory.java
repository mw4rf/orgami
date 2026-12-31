package orgami.app.journal;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Predicate;
import orgami.engine.links.FileMove;

/**
 * The pages that were shown in the Wiki, in the order of the visits, and the one that is shown. A
 * page that is gone to while others are ahead takes their place, as in a browser. It is of one
 * window and ends with it.
 */
final class WikiHistory {
  /** The first ones are forgotten beyond this. */
  private static final int MOST = 100;

  /**
   * One visit.
   *
   * @param top where in the text of the file the top of the page was when it was left; nothing for
   *     its start
   */
  private record Visit(Path file, OptionalInt top) {
    @Override
    public String toString() {
      return "Visit";
    }
  }

  private final List<Visit> visits = new ArrayList<>();
  private int at = -1;

  /** Another page is shown. */
  void visit(Path file) {
    if (current().filter(file::equals).isPresent()) {
      return;
    }
    visits.subList(at + 1, visits.size()).clear();
    visits.add(new Visit(file, OptionalInt.empty()));
    if (visits.size() > MOST) {
      visits.removeFirst();
    }
    at = visits.size() - 1;
  }

  /** Remembers how far the current page was scrolled. */
  void leave(OptionalInt top) {
    if (at >= 0) {
      visits.set(at, new Visit(visits.get(at).file(), top));
    }
  }

  /** The page that is shown, or was last. */
  Optional<Path> current() {
    return at < 0 ? Optional.empty() : Optional.of(visits.get(at).file());
  }

  /** Where the current page was when it was left. */
  OptionalInt top() {
    return at < 0 ? OptionalInt.empty() : visits.get(at).top();
  }

  /**
   * Goes to the page before or after the current one, over those that are not there any more.
   *
   * @param direction -1 or 1
   * @return whether there was one
   */
  boolean step(int direction, Predicate<Path> exists) {
    int wanted = next(direction, exists);
    if (wanted < 0) {
      return false;
    }
    at = wanted;
    return true;
  }

  boolean canStep(int direction, Predicate<Path> exists) {
    return next(direction, exists) >= 0;
  }

  private int next(int direction, Predicate<Path> exists) {
    Optional<Path> now = current();
    for (int i = at + direction; i >= 0 && i < visits.size(); i += direction) {
      Path file = visits.get(i).file();
      // What was between two visits of a page may be gone: it would be no step.
      if (exists.test(file) && !now.equals(Optional.of(file))) {
        return i;
      }
    }
    return -1;
  }

  /** A file has another path. */
  void moved(FileMove move) {
    visits.replaceAll(visit -> new Visit(move.follow(visit.file()), visit.top()));
  }
}
