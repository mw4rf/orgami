package orgami.engine.links;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import orgami.engine.Files;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.links.LinkMap.Edge;

class LinkMapTest {
  private static final Path ROOT = Path.of("/home/anna/org").toAbsolutePath();

  private static LinkMap map(Map<String, String> texts) {
    WorkspaceIndex index = WorkspaceIndex.EMPTY;
    for (var text : texts.entrySet()) {
      index =
          index.with(
              FileIndex.of(
                  Files.file(ROOT.resolve(text.getKey()).toString(), "", text.getValue())));
    }
    return LinkMap.of(
        index,
        Backlinks.of(
            new LinkResolver(
                LinkIndex.of(index), List.of(ROOT), Path.of("/home/anna").toAbsolutePath())));
  }

  private static List<String> names(LinkMap map) {
    return map.files().stream().map(file -> file.getFileName().toString()).toList();
  }

  private static final Map<String, String> CHAIN =
      Map.of(
          "a.org", "[[file:b.org]] [[file:b.org::*B]]\n[[*A]]\n* A\n",
          "b.org", "* B\n:PROPERTIES:\n:ID: b\n:END:\n[[file:a.org::*A][back]] [[file:c.org]]\n",
          "c.org", "text\n",
          "d.org", "[[file:c.org]]\n",
          "e.org", "* Alone\n[[*Alone]] [[file:none.org]] [[https://a.example]]\n",
          "f.org", "text\n");

  @Test
  void linksOfEntriesCountForTheirFiles() {
    LinkMap map = map(CHAIN);
    assertEquals(List.of("a.org", "b.org", "c.org", "d.org"), names(map));
    assertEquals(List.of(new Edge(0, 1, 3), new Edge(1, 2, 1), new Edge(2, 3, 1)), map.edges());
    assertEquals(2, map.unlinked());
    assertEquals(List.of(3, 4, 2, 1), Arrays.stream(map.links()).boxed().toList());
    assertEquals(5, map.total());
  }

  @Test
  void aroundAFileAreThoseThatAreNearInEitherDirection() {
    LinkMap map = map(CHAIN);
    assertEquals(List.of("d.org"), names(map.around(ROOT.resolve("d.org"), 0)));
    LinkMap one = map.around(ROOT.resolve("d.org"), 1);
    assertEquals(List.of("c.org", "d.org"), names(one));
    assertEquals(List.of(new Edge(0, 1, 1)), one.edges());
    assertEquals(List.of("b.org", "c.org", "d.org"), names(map.around(ROOT.resolve("d.org"), 2)));
    assertEquals(map, map.around(ROOT.resolve("d.org"), 3));
    assertEquals(List.of(), names(map.around(ROOT.resolve("e.org"), 3)));
  }

  /** Against a search from the file along one link after the other. */
  @Test
  void aroundIsWhatASearchFinds() {
    for (int seed = 0; seed < 200; seed++) {
      Random random = new Random(seed);
      LinkMap map = generated(random, 5 + random.nextInt(40), random.nextInt(60));
      if (map.files().isEmpty()) {
        continue;
      }
      int center = random.nextInt(map.files().size());
      TreeSet<Integer> found = new TreeSet<>(List.of(center));
      for (int distance = 1; distance <= 3; distance++) {
        List<Integer> edge = List.copyOf(found);
        for (Edge one : map.edges()) {
          if (edge.contains(one.from())) {
            found.add(one.to());
          }
          if (edge.contains(one.to())) {
            found.add(one.from());
          }
        }
        assertEquals(
            found.stream().map(map.files()::get).toList(),
            map.around(map.files().get(center), distance).files(),
            "seed " + seed);
      }
    }
  }

  // --- The picture -----------------------------------------------------------

  private static LinkMap generated(Random random, int files, int links) {
    TreeMap<Integer, Integer> pairs = new TreeMap<>();
    while (links > 0) {
      // Some files have many links, as in a real workspace.
      int one = (int) (files * Math.pow(random.nextDouble(), 2));
      int other = random.nextInt(files);
      if (one != other) {
        pairs.merge(Math.min(one, other) * files + Math.max(one, other), 1, Integer::sum);
        links--;
      }
    }
    TreeSet<Integer> linked = new TreeSet<>();
    pairs
        .keySet()
        .forEach(pair -> {
          linked.add(pair / files);
          linked.add(pair % files);
        });
    List<Integer> places = List.copyOf(linked);
    return new LinkMap(
        places.stream().map(place -> ROOT.resolve("%05d.org".formatted(place))).toList(),
        pairs.entrySet().stream()
            .map(pair ->
                new Edge(
                    Collections.binarySearch(places, pair.getKey() / files),
                    Collections.binarySearch(places, pair.getKey() % files),
                    pair.getValue()))
            .toList(),
        files - linked.size());
  }

  private static List<Double> places(LinkMapLayout layout) {
    List<Double> places = new ArrayList<>();
    for (int i = 0; i < layout.size(); i++) {
      places.add(layout.x(i));
      places.add(layout.y(i));
    }
    return places;
  }

  private static double distance(LinkMapLayout layout, int one, int other) {
    return Math.hypot(layout.x(one) - layout.x(other), layout.y(one) - layout.y(other));
  }

  @Test
  void aMapHasTheSamePictureEachTime() {
    LinkMap map = generated(new Random(3), 200, 400);
    List<Double> once = places(LinkMapLayout.of(map, () -> false));
    assertEquals(once, places(LinkMapLayout.of(map, () -> false)));
    assertTrue(once.stream().allMatch(Double::isFinite));
  }

  @Test
  void filesWithALinkAreNearerThanOthersAndNoneAreInOnePlace() {
    LinkMap map = generated(new Random(5), 150, 200);
    LinkMapLayout layout = LinkMapLayout.of(map, () -> false);
    double linked =
        map.edges().stream()
            .mapToDouble(edge -> distance(layout, edge.from(), edge.to()))
            .average()
            .orElseThrow();
    double any = 0;
    double nearest = Double.MAX_VALUE;
    int count = 0;
    for (int i = 0; i < layout.size(); i++) {
      for (int j = 0; j < i; j++) {
        any += distance(layout, i, j);
        nearest = Math.min(nearest, distance(layout, i, j));
        count++;
      }
    }
    assertTrue(linked < any / count / 2, linked + " and " + any / count);
    assertTrue(nearest > 0.05, "nearest " + nearest);
  }

  /** Nothing to divide by, and two that stay about a unit apart. */
  @Test
  void onePairAndOnePointHaveAPictureToo() {
    assertEquals(0, LinkMapLayout.of(LinkMap.EMPTY, () -> false).size());
    LinkMap pair = generated(new Random(1), 2, 1);
    LinkMapLayout layout = LinkMapLayout.of(pair, () -> false);
    assertEquals(1, distance(layout, 0, 1), 0.3);
    LinkMap one = new LinkMap(List.of(ROOT.resolve("a.org")), List.of(), 0);
    assertTrue(Double.isFinite(LinkMapLayout.of(one, () -> false).x(0)));
  }

  @Test
  void aSmallChangeMovesThePointsALittle() {
    LinkMap old = generated(new Random(8), 100, 150);
    LinkMapLayout before = LinkMapLayout.of(old, () -> false);
    List<Path> files = new ArrayList<>(old.files());
    files.add(ROOT.resolve("zz.org"));
    List<Edge> edges = new ArrayList<>(old.edges());
    edges.add(new Edge(4, files.size() - 1, 1));
    edges.sort(Comparator.comparingInt(Edge::from).thenComparingInt(Edge::to));
    LinkMapLayout after =
        LinkMapLayout.following(new LinkMap(files, edges, 0), old, before, () -> false);

    double moved = 0;
    for (int i = 0; i < before.size(); i++) {
      moved += Math.hypot(before.x(i) - after.x(i), before.y(i) - after.y(i));
    }
    assertTrue(moved / before.size() < 0.5, "moved " + moved / before.size());
    assertTrue(distance(after, 4, files.size() - 1) < 3);
  }

  @Test
  void nobodyWaitsForALayoutThatIsDropped() {
    int[] asked = {0};
    LinkMap map = generated(new Random(2), 50, 80);
    LinkMapLayout.of(map, () -> ++asked[0] > 2);
    assertTrue(asked[0] <= 3 + map.files().size() / 2, "once more for each group at most");
  }

  /** Pairs of files that nothing joins. */
  private static LinkMap pairs(int count) {
    return new LinkMap(
        IntStream.range(0, 2 * count).mapToObj(i -> ROOT.resolve("p" + i + ".org")).toList(),
        IntStream.range(0, count).mapToObj(i -> new Edge(2 * i, 2 * i + 1, 1)).toList(),
        0);
  }

  @Test
  void groupsWithoutALinkAreSideBySide() {
    LinkMap map = pairs(100);
    LinkMapLayout layout = LinkMapLayout.of(map, () -> false);
    double farthest = 0;
    for (int i = 0; i < layout.size(); i++) {
      farthest = Math.max(farthest, Math.hypot(layout.x(i), layout.y(i)));
      for (int j = 0; j < i; j++) {
        if (i / 2 != j / 2) {
          assertTrue(distance(layout, i, j) > 1, "two groups are in one place");
        }
      }
    }
    assertTrue(farthest < 20, "as far as " + farthest);
  }

  @Test
  void aGroupThatGrowsLeavesTheOthersWhereTheyAre() {
    LinkMap old = pairs(5);
    LinkMapLayout before = LinkMapLayout.of(old, () -> false);
    LinkMap more = pairs(6);
    LinkMapLayout after = LinkMapLayout.following(more, old, before, () -> false);
    for (int i = 0; i < before.size(); i++) {
      assertEquals(before.x(i), after.x(i), 0.2);
      assertEquals(before.y(i), after.y(i), 0.2);
    }
  }

  /** Not a limit, but the numbers of the report of M10-T16. */
  @Test
  void costOfALayout() {
    for (LinkMap map :
        List.of(
            generated(new Random(1), 200, 500),
            generated(new Random(1), 2_000, 10_000),
            pairs(1_000))) {
      LinkMapLayout.of(map, () -> false);
      long start = System.nanoTime();
      LinkMapLayout.of(map, () -> false);
      System.out.println(
          "map of "
              + map.files().size()
              + " points and "
              + map.edges().size()
              + " lines: "
              + (System.nanoTime() - start) / 1_000_000
              + " ms");
    }
  }

  @Test
  void nothingNamesAFile() {
    LinkMap map = map(CHAIN);
    assertFalse((map + " " + LinkMapLayout.of(map, () -> false) + map.edges()).contains("org"));
  }
}
