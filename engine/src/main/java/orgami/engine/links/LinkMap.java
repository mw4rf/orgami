package orgami.engine.links;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import orgami.engine.index.WorkspaceIndex;

/**
 * The files of a workspace that link to each other, and how often. A link to an entry or from one
 * counts for its file; one inside a file does not count. Immutable, and a pure function of the
 * links.
 *
 * @param files those that have a link, by their path
 * @param edges the pairs of files with a link in either direction, each pair once, in the order of
 *     the files
 * @param unlinked how many other files the workspace has
 */
public record LinkMap(List<Path> files, List<Edge> edges, int unlinked) {
  /**
   * Two files with links between them.
   *
   * @param from the place of the first one in {@link LinkMap#files}
   * @param to that of the second one, which is greater
   * @param links how many links there are, both directions together
   */
  public record Edge(int from, int to, int links) {}

  public static final LinkMap EMPTY = new LinkMap(List.of(), List.of(), 0);

  public LinkMap {
    files = List.copyOf(files);
    edges = List.copyOf(edges);
  }

  /**
   * @param backlinks those of the same state as the index
   */
  public static LinkMap of(WorkspaceIndex index, Backlinks backlinks) {
    Map<Path, Map<Path, Integer>> pairs = new HashMap<>();
    TreeSet<Path> linked = new TreeSet<>();
    backlinks
        .all()
        .forEach(link -> {
          Path one = link.link().file();
          Path other = link.destination().file();
          int order = one.compareTo(other);
          if (order != 0) {
            linked.add(one);
            linked.add(other);
            pairs
                .computeIfAbsent(order < 0 ? one : other, _ -> new HashMap<>())
                .merge(order < 0 ? other : one, 1, Integer::sum);
          }
        });
    List<Path> files = List.copyOf(linked);
    Map<Path, Integer> places = places(files);
    List<Edge> edges = new ArrayList<>();
    for (Path file : files) {
      pairs.getOrDefault(file, Map.of()).entrySet().stream()
          .map(pair -> new Edge(places.get(file), places.get(pair.getKey()), pair.getValue()))
          .sorted((a, b) -> Integer.compare(a.to(), b.to()))
          .forEach(edges::add);
    }
    return new LinkMap(files, edges, index.files().size() - files.size());
  }

  private static Map<Path, Integer> places(List<Path> files) {
    Map<Path, Integer> places = new HashMap<>();
    for (int i = 0; i < files.size(); i++) {
      places.put(files.get(i), i);
    }
    return places;
  }

  /**
   * Returns the files that are at most some links away from one, in either direction, with all
   * links between them; nothing if the file has none.
   */
  public LinkMap around(Path center, int distance) {
    Objects.checkIndex(distance, Integer.MAX_VALUE);
    int start = files.indexOf(center);
    if (start < 0) {
      return new LinkMap(List.of(), List.of(), unlinked);
    }
    boolean[] near = new boolean[files.size()];
    near[start] = true;
    for (int step = 0; step < distance; step++) {
      boolean[] next = near.clone();
      for (Edge edge : edges) {
        next[edge.from()] |= near[edge.to()];
        next[edge.to()] |= near[edge.from()];
      }
      near = next;
    }
    int[] places = new int[near.length];
    List<Path> kept = new ArrayList<>();
    for (int i = 0; i < near.length; i++) {
      if (near[i]) {
        places[i] = kept.size();
        kept.add(files.get(i));
      }
    }
    boolean[] all = near;
    return new LinkMap(
        kept,
        edges.stream()
            .filter(edge -> all[edge.from()] && all[edge.to()])
            .map(edge -> new Edge(places[edge.from()], places[edge.to()], edge.links()))
            .toList(),
        unlinked);
  }

  /** Returns how many links each file has with others, those to it and those from it. */
  public int[] links() {
    int[] links = new int[files.size()];
    for (Edge edge : edges) {
      links[edge.from()] += edge.links();
      links[edge.to()] += edge.links();
    }
    return links;
  }

  /** Returns how many links there are in all. */
  public int total() {
    return Arrays.stream(links()).sum() / 2;
  }

  /** Describes the sizes only: names of files never reach a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkMap[files=" + files.size() + ", edges=" + edges.size() + "]";
  }
}
