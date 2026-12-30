package orgami.engine.links;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The names that lead to a place of the workspace by a symbolic link. No file of an index has one
 * of them, but a link of a text may. Immutable; whoever makes it has looked at the disk.
 *
 * @param places the place in the workspace by its other name, both in the form of the paths of the
 *     index
 */
public record OtherNames(Map<Path, Path> places) {
  public static final OtherNames NONE = new OtherNames(Map.of());

  public OtherNames {
    places = Map.copyOf(places);
  }

  /** Returns the path in the workspace of what a path leads to by one of these names, if so. */
  Optional<Path> place(Path path) {
    return name(path).map(name -> places.get(name).resolve(name.relativize(path)));
  }

  /** Returns the same path if it goes by none of these names. */
  Path follow(Path path) {
    return place(path).orElse(path);
  }

  /**
   * Returns those that surely lead to the same place after a move. A link whose place moves leads
   * nowhere, and one that moves itself may, as its target can be relative.
   */
  OtherNames after(FileMove move) {
    return new OtherNames(
        places.entrySet().stream()
            .filter(name -> !move.moves(name.getKey()) && !move.moves(name.getValue()))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
  }

  /** Writes a path of the workspace by the name that another path goes by, if that has it. */
  Path like(Path path, Path wanted) {
    return name(path)
        .filter(name -> wanted.startsWith(places.get(name)))
        .map(name -> name.resolve(places.get(name).relativize(wanted)))
        .orElse(wanted);
  }

  /** The nearest one, as a link may be in a folder that is reached by another one. */
  private Optional<Path> name(Path path) {
    return places.keySet().stream()
        .filter(path::startsWith)
        .max(Comparator.comparingInt(Path::getNameCount));
  }

  /** Describes the size only: names of files never reach a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "OtherNames[" + places.size() + "]";
  }
}
