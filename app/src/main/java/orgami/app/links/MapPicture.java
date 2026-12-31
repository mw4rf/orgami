package orgami.app.links;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import orgami.app.session.WorkspaceContent;
import orgami.engine.links.Backlinks;
import orgami.engine.links.LinkMap;
import orgami.engine.links.LinkMapLayout;

/**
 * The map of the links as the window draws it, or a part of it. Immutable.
 *
 * @param scope what it is of
 * @param map its points and its lines
 * @param layout where the points are
 * @param points what is said of each file of the map, in its order
 */
public record MapPicture(Scope scope, LinkMap map, LinkMapLayout layout, List<Point> points) {
  /**
   * A part of the map.
   *
   * @param center the file that it is around; empty for the whole workspace
   * @param distance how many links away from it the files are at most
   */
  public record Scope(Optional<Path> center, int distance) {
    public static final Scope WHOLE = new Scope(Optional.empty(), 0);

    /** Names no file: it may reach a log. */
    @Override
    public String toString() {
      return "Scope[distance=" + distance + "]";
    }
  }

  /**
   * A file.
   *
   * @param links how many links it has with others of the whole workspace
   */
  public record Point(Path file, String name, String place, int links) {
    /** Names no file: it may reach a log. */
    @Override
    public String toString() {
      return "Point[links=" + links + "]";
    }
  }

  public static final MapPicture EMPTY =
      new MapPicture(Scope.WHOLE, LinkMap.EMPTY, LinkMapLayout.EMPTY, List.of());

  public MapPicture {
    points = List.copyOf(points);
  }

  /**
   * Makes the picture of a state of the files.
   *
   * @param shown what is in sight: the points of the same part of the map stay about where they
   *     are; {@link #EMPTY} if nothing is
   * @param dropped asked meanwhile; what is returned after it said yes means nothing
   */
  public static MapPicture of(
      WorkspaceContent content,
      Backlinks backlinks,
      PlaceNames names,
      Scope scope,
      MapPicture shown,
      BooleanSupplier dropped) {
    LinkMap whole = LinkMap.of(content.index(), backlinks);
    LinkMap map = scope.center().map(file -> whole.around(file, scope.distance())).orElse(whole);
    LinkMapLayout layout;
    if (!shown.scope().equals(scope) || shown.map().files().isEmpty()) {
      layout = LinkMapLayout.of(map, dropped);
    } else if (shown.map().files().equals(map.files()) && shown.map().edges().equals(map.edges())) {
      layout = shown.layout();
    } else {
      layout = LinkMapLayout.following(map, shown.map(), shown.layout(), dropped);
    }
    int[] links = whole.links();
    Map<Path, Integer> places = new HashMap<>();
    for (int i = 0; i < links.length; i++) {
      places.put(whole.files().get(i), i);
    }
    return new MapPicture(
        scope,
        map,
        layout,
        map.files().stream()
            .map(file ->
                new Point(
                    file,
                    names.name(file, Optional.empty()),
                    PlaceNames.place(file, Optional.empty(), content),
                    links[places.get(file)]))
            .toList());
  }

  /** Returns the place of a file in the map, or -1. */
  public int indexOf(Path file) {
    return IntStream.range(0, points.size())
        .filter(i -> points.get(i).file().equals(file))
        .findFirst()
        .orElse(-1);
  }

  /** Describes the size only: names of files never reach a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "MapPicture[" + map + "]";
  }
}
