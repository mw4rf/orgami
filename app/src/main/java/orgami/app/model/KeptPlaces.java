package orgami.app.model;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import orgami.engine.preferences.SidebarPreferences;

/**
 * The files that the user has pinned, in their order, and those opened last, the latest first. A
 * value; orgami keeps it in its own directory, never in an Org file. No file is twice in a list.
 */
public record KeptPlaces(List<Place> pinned, List<Place> recent) {
  /** How many files opened last are kept, unless more are wanted. */
  public static final int REMEMBERED = 10;

  /** How many are kept at the very most. */
  private static final int MOST = SidebarPreferences.MOST_RECENT;

  public static final KeptPlaces NONE = new KeptPlaces(List.of(), List.of());

  /** How a file is opened. */
  public enum Opening {
    /** In the note editor, as a note. */
    EDITOR("editor"),
    /** As an outline. */
    OUTLINE("outline");

    private final String word;

    Opening(String word) {
      this.word = word;
    }

    public String word() {
      return word;
    }

    public static Optional<Opening> of(String word) {
      return Stream.of(values()).filter(one -> one.word.equals(word)).findFirst();
    }
  }

  /**
   * A file with the way in which it is opened again.
   *
   * @param file absolute path
   */
  public record Place(Path file, Opening opening) {
    public Place {
      Objects.requireNonNull(file);
      Objects.requireNonNull(opening);
    }

    /** Names no file (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Place[" + opening + "]";
    }
  }

  public KeptPlaces {
    pinned = once(pinned.stream());
    recent = once(recent.stream()).stream().limit(MOST).toList();
  }

  private static List<Place> once(Stream<Place> places) {
    Set<Path> seen = new HashSet<>();
    return places.filter(place -> seen.add(place.file())).toList();
  }

  // --- Pinned files ----------------------------------------------------------

  public boolean isPinned(Path file) {
    return indexOf(file) >= 0;
  }

  /** Returns where a file is among the pinned, or -1. */
  public int indexOf(Path file) {
    return pinned.stream().map(Place::file).toList().indexOf(file);
  }

  /** Pins a file after the others; one that is pinned stays where it is. */
  public KeptPlaces pin(Place place) {
    return new KeptPlaces(Stream.concat(pinned.stream(), Stream.of(place)).toList(), recent);
  }

  public KeptPlaces unpin(Path file) {
    return new KeptPlaces(
        pinned.stream().filter(place -> !place.file().equals(file)).toList(), recent);
  }

  /**
   * Moves a pinned file before another one, or to the end.
   *
   * @param before nothing for the end; one that is not pinned changes nothing
   */
  public KeptPlaces movePinned(Path file, Optional<Path> before) {
    int from = indexOf(file);
    if (from < 0 || before.filter(other -> other.equals(file) || !isPinned(other)).isPresent()) {
      return this;
    }
    List<Place> others = new ArrayList<>(pinned);
    Place moved = others.remove(from);
    KeptPlaces without = new KeptPlaces(others, recent);
    others.add(before.map(without::indexOf).orElse(others.size()), moved);
    return new KeptPlaces(others, recent);
  }

  // --- Files opened last -----------------------------------------------------

  /** Puts a file that is opened before the others. */
  public KeptPlaces opened(Place place) {
    return opened(place, REMEMBERED);
  }

  /**
   * Puts a file that is opened before the others.
   *
   * @param shown how many of them the user has in sight; to have fewer in sight forgets none
   */
  public KeptPlaces opened(Place place, int shown) {
    int kept = Math.max(recent.size(), Math.max(shown, REMEMBERED));
    return new KeptPlaces(
        pinned,
        once(Stream.concat(Stream.of(place), recent.stream())).stream().limit(kept).toList());
  }

  // --- Files that change their place -----------------------------------------

  /** Follows a file, or a folder with all that is in it, that has another path now. */
  public KeptPlaces moved(Path from, Path to) {
    return map(file -> file.startsWith(from) ? to.resolve(from.relativize(file)) : file);
  }

  private KeptPlaces map(Function<Path, Path> change) {
    Function<Place, Place> one = place -> new Place(change.apply(place.file()), place.opening());
    return new KeptPlaces(pinned.stream().map(one).toList(), recent.stream().map(one).toList());
  }

  /** Forgets files. */
  public KeptPlaces without(Predicate<Path> lost) {
    Predicate<Place> stays = place -> !lost.test(place.file());
    return new KeptPlaces(
        pinned.stream().filter(stays).toList(), recent.stream().filter(stays).toList());
  }

  /** Describes the sizes only (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "KeptPlaces[pinned=" + pinned.size() + ", recent=" + recent.size() + "]";
  }
}
