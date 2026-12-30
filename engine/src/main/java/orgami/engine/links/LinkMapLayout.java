package orgami.engine.links;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.function.BooleanSupplier;
import java.util.stream.IntStream;
import orgami.engine.links.LinkMap.Edge;

/**
 * Where the points of a {@link LinkMap} are in its picture. Files that link to each other attract
 * each other, and all repel each other (Fruchterman and Reingold; far points count as one, as in
 * the method of Barnes and Hut). Files that no way of links joins are laid out apart, and the
 * groups are then put side by side, the largest in the middle. Immutable, and always the same for
 * the same map: the first places come from a fixed seed. About one unit is between two points.
 *
 * <p>Not for the thread of the interface: 2,000 points take a while.
 */
public final class LinkMapLayout {
  private static final long SEED = 20_260_101L;

  /** A square of points counts as one from this many times its width. */
  private static final double FAR = 1.0;

  /** How strong the force towards the middle of a group is, which keeps its ends near. */
  private static final double GRAVITY = 0.12;

  /** What is free around a group. */
  private static final double APART = 0.7;

  private static final int DEEPEST = 40;
  private static final double NEAREST = 1e-3;

  public static final LinkMapLayout EMPTY = new LinkMapLayout(new double[0], new double[0]);

  private final double[] x;
  private final double[] y;

  private LinkMapLayout(double[] x, double[] y) {
    this.x = x;
    this.y = y;
  }

  /**
   * Lays out a map from nothing.
   *
   * @param dropped asked now and then; what is returned after it said yes is not finished
   */
  public static LinkMapLayout of(LinkMap map, BooleanSupplier dropped) {
    int count = map.files().size();
    double[] x = new double[count];
    double[] y = new double[count];
    List<Group> groups = groups(map);
    for (Group group : groups) {
      layOut(group, x, y, dropped);
    }
    Ground ground = new Ground();
    for (Group group : groups) {
      ground.put(group, x, y, 0, 0);
    }
    return new LinkMapLayout(x, y);
  }

  private static void layOut(Group group, double[] x, double[] y, BooleanSupplier dropped) {
    int count = group.points().length;
    Random random = new Random(SEED);
    double width = Math.sqrt(count);
    for (int point : group.points()) {
      x[point] = (random.nextDouble() - 0.5) * width;
      y[point] = (random.nextDouble() - 0.5) * width;
    }
    new Forces(group, x, y).run(count <= 500 ? 400 : 250, Math.max(1, width / 5), dropped);
  }

  /**
   * Lays out a map that has changed a little: the points that were there move little, for whoever
   * is looking at them. The picture is not the one that {@link #of} gives.
   *
   * @param old the map that the places before are of
   */
  public static LinkMapLayout following(
      LinkMap map, LinkMap old, LinkMapLayout before, BooleanSupplier dropped) {
    Map<Path, Integer> places = new HashMap<>();
    for (int i = 0; i < old.files().size(); i++) {
      places.put(old.files().get(i), i);
    }
    List<Path> files = map.files();
    if (files.stream().noneMatch(places::containsKey)) {
      return of(map, dropped);
    }
    double[] x = new double[files.size()];
    double[] y = new double[files.size()];
    boolean[] known = new boolean[files.size()];
    for (int i = 0; i < x.length; i++) {
      Optional<Integer> place = Optional.ofNullable(places.get(files.get(i)));
      if (place.isPresent()) {
        x[i] = before.x[place.get()];
        y[i] = before.y[place.get()];
        known[i] = true;
      }
    }
    // A new one starts beside a file that it has a link with.
    Random random = new Random(SEED);
    for (boolean more = true; more; ) {
      more = false;
      for (Edge edge : map.edges()) {
        more |= startBeside(edge.from(), edge.to(), x, y, known, random);
        more |= startBeside(edge.to(), edge.from(), x, y, known, random);
      }
    }
    Ground ground = new Ground();
    List<Group> groups = groups(map);
    for (Group group : groups) {
      // One way of links joins its points: either all have a place now or none has.
      if (known[group.points()[0]]) {
        new Forces(group, x, y).run(60, 0.3, dropped);
        ground.put(group, x, y, middle(group, x), middle(group, y));
      }
    }
    for (Group group : groups) {
      if (!known[group.points()[0]]) {
        layOut(group, x, y, dropped);
        ground.put(group, x, y, 0, 0);
      }
    }
    return new LinkMapLayout(x, y);
  }

  private static boolean startBeside(
      int point, int other, double[] x, double[] y, boolean[] known, Random random) {
    if (known[point] || !known[other]) {
      return false;
    }
    x[point] = x[other] + random.nextDouble() - 0.5;
    y[point] = y[other] + random.nextDouble() - 0.5;
    known[point] = true;
    return true;
  }

  private static double middle(Group group, double[] of) {
    return Arrays.stream(group.points()).mapToDouble(point -> of[point]).average().orElse(0);
  }

  /** Points that links join, and the lines between them. */
  private record Group(int[] points, List<Edge> edges) {}

  /** Returns the groups of a map from the largest. */
  private static List<Group> groups(LinkMap map) {
    int[] first = IntStream.range(0, map.files().size()).toArray();
    for (Edge edge : map.edges()) {
      int one = first(first, edge.from());
      int other = first(first, edge.to());
      first[Math.max(one, other)] = Math.min(one, other);
    }
    Map<Integer, List<Integer>> points = new LinkedHashMap<>();
    for (int i = 0; i < first.length; i++) {
      points.computeIfAbsent(first(first, i), _ -> new ArrayList<>()).add(i);
    }
    Map<Integer, List<Edge>> edges = new HashMap<>();
    for (Edge edge : map.edges()) {
      edges.computeIfAbsent(first(first, edge.from()), _ -> new ArrayList<>()).add(edge);
    }
    return points.entrySet().stream()
        .map(group ->
            new Group(
                group.getValue().stream().mapToInt(Integer::intValue).toArray(),
                edges.getOrDefault(group.getKey(), List.of())))
        .sorted(Comparator.comparingInt((Group group) -> -group.points().length))
        .toList();
  }

  private static int first(int[] first, int point) {
    int at = point;
    while (first[at] != at) {
      first[at] = first[first[at]];
      at = first[at];
    }
    return at;
  }

  /** Where the groups are: each has a circle that no other one enters. */
  private static final class Ground {
    private static final double STEP = 0.5;

    private record Circle(double x, double y, double radius) {}

    private final List<Circle> taken = new ArrayList<>();

    /** How far from the middle the last group without a place of its own was put. */
    private double reached;

    /** Moves a group to the free place that is nearest to the one wanted. */
    void put(Group group, double[] x, double[] y, double wantedX, double wantedY) {
      double middleX = middle(group, x);
      double middleY = middle(group, y);
      double radius = APART;
      for (int point : group.points()) {
        radius = Math.max(radius, Math.hypot(x[point] - middleX, y[point] - middleY) + APART);
      }
      // Those that all want the middle come from the largest: there is no use in starting again.
      boolean inMiddle = wantedX == 0 && wantedY == 0;
      double away = inMiddle ? reached : 0;
      Optional<Circle> found = Optional.empty();
      while (found.isEmpty()) {
        found = free(wantedX, wantedY, away, radius);
        away += found.isEmpty() ? STEP : 0;
      }
      if (inMiddle) {
        reached = away;
      }
      Circle circle = found.get();
      taken.add(circle);
      for (int point : group.points()) {
        x[point] += circle.x() - middleX;
        y[point] += circle.y() - middleY;
      }
    }

    private Optional<Circle> free(double x, double y, double away, double radius) {
      int places = Math.max(1, (int) (2 * Math.PI * away / STEP));
      for (int i = 0; i < places; i++) {
        double angle = 2 * Math.PI * i / places;
        Circle circle =
            new Circle(x + away * StrictMath.cos(angle), y + away * StrictMath.sin(angle), radius);
        if (isFree(circle)) {
          return Optional.of(circle);
        }
      }
      return Optional.empty();
    }

    private boolean isFree(Circle circle) {
      // The last ones are the most likely to be in the way.
      for (int i = taken.size() - 1; i >= 0; i--) {
        Circle other = taken.get(i);
        double dx = circle.x() - other.x();
        double dy = circle.y() - other.y();
        double both = circle.radius() + other.radius();
        if (dx * dx + dy * dy < both * both) {
          return false;
        }
      }
      return true;
    }
  }

  public int size() {
    return x.length;
  }

  /** Returns the place of a file of the map from the left. */
  public double x(int file) {
    return x[file];
  }

  /** Returns the place of a file of the map from the top. */
  public double y(int file) {
    return y[file];
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "LinkMapLayout[points=" + x.length + "]";
  }

  /** The points of a group on their way. */
  private static final class Forces {
    private final Group group;
    private final double[] allX;
    private final double[] allY;
    private final int count;
    private final int[] from;
    private final int[] to;
    private final double[] x;
    private final double[] y;
    private final double[] moveX;
    private final double[] moveY;
    private final Squares squares;

    Forces(Group group, double[] allX, double[] allY) {
      this.group = group;
      this.allX = allX;
      this.allY = allY;
      this.count = group.points().length;
      // The points of a group are in the order of the map.
      this.from =
          group.edges().stream()
              .mapToInt(edge -> Arrays.binarySearch(group.points(), edge.from()))
              .toArray();
      this.to =
          group.edges().stream()
              .mapToInt(edge -> Arrays.binarySearch(group.points(), edge.to()))
              .toArray();
      this.x = new double[count];
      this.y = new double[count];
      this.moveX = new double[count];
      this.moveY = new double[count];
      this.squares = new Squares(count);
    }

    /**
     * @param reach how far a point may move in the first step; it shrinks to almost nothing
     */
    void run(int steps, double reach, BooleanSupplier dropped) {
      double middleX = middle(group, allX);
      double middleY = middle(group, allY);
      for (int i = 0; i < count; i++) {
        x[i] = allX[group.points()[i]] - middleX;
        y[i] = allY[group.points()[i]] - middleY;
      }
      for (int step = 0; step < steps && !dropped.getAsBoolean(); step++) {
        double left = 1 - (double) step / steps;
        step(Math.max(0.01, reach * left * left));
      }
      for (int i = 0; i < count; i++) {
        allX[group.points()[i]] = x[i] + middleX;
        allY[group.points()[i]] = y[i] + middleY;
      }
    }

    private void step(double reach) {
      Arrays.fill(moveX, 0);
      Arrays.fill(moveY, 0);
      squares.build(x, y);
      for (int i = 0; i < count; i++) {
        squares.repel(i, x, y, moveX, moveY);
        moveX[i] -= x[i] * GRAVITY;
        moveY[i] -= y[i] * GRAVITY;
      }
      for (int i = 0; i < from.length; i++) {
        double dx = x[to[i]] - x[from[i]];
        double dy = y[to[i]] - y[from[i]];
        double pull = Math.sqrt(dx * dx + dy * dy);
        moveX[from[i]] += dx * pull;
        moveY[from[i]] += dy * pull;
        moveX[to[i]] -= dx * pull;
        moveY[to[i]] -= dy * pull;
      }
      for (int i = 0; i < count; i++) {
        double length = Math.sqrt(moveX[i] * moveX[i] + moveY[i] * moveY[i]);
        double part = length > reach ? reach / length : 1;
        x[i] += moveX[i] * part;
        y[i] += moveY[i] * part;
      }
    }
  }

  /** The points in squares of squares, each of which knows its middle and how many it has. */
  private static final class Squares {
    private static final int NONE = -1;

    /** Four for each square, which are other squares or {@link #NONE}. */
    private int[] inner;

    /** The point of a square that has only one place, or {@link #NONE}. */
    private int[] point;

    private int[] weight;
    private double[] sumX;
    private double[] sumY;
    private double[] width;
    private int used;
    private final int[] waiting = new int[4 * DEEPEST + 8];

    Squares(int points) {
      grow(Math.max(16, 3 * points));
    }

    private void grow(int size) {
      int before = weight == null ? 0 : weight.length;
      inner = before == 0 ? new int[4 * size] : Arrays.copyOf(inner, 4 * size);
      point = before == 0 ? new int[size] : Arrays.copyOf(point, size);
      weight = before == 0 ? new int[size] : Arrays.copyOf(weight, size);
      sumX = before == 0 ? new double[size] : Arrays.copyOf(sumX, size);
      sumY = before == 0 ? new double[size] : Arrays.copyOf(sumY, size);
      width = before == 0 ? new double[size] : Arrays.copyOf(width, size);
    }

    private int square(double wide) {
      if (used == weight.length) {
        grow(2 * used);
      }
      Arrays.fill(inner, 4 * used, 4 * used + 4, NONE);
      point[used] = NONE;
      weight[used] = 0;
      sumX[used] = 0;
      sumY[used] = 0;
      width[used] = wide;
      return used++;
    }

    void build(double[] x, double[] y) {
      used = 0;
      double left = Double.MAX_VALUE;
      double top = Double.MAX_VALUE;
      double right = -Double.MAX_VALUE;
      double bottom = -Double.MAX_VALUE;
      for (int i = 0; i < x.length; i++) {
        left = Math.min(left, x[i]);
        right = Math.max(right, x[i]);
        top = Math.min(top, y[i]);
        bottom = Math.max(bottom, y[i]);
      }
      square(Math.max(1, Math.max(right - left, bottom - top)));
      for (int i = 0; i < x.length; i++) {
        add(i, x, y, left, top);
      }
    }

    private void add(int added, double[] x, double[] y, double left, double top) {
      int at = 0;
      double half = width[0] / 2;
      for (int depth = 0; ; depth++) {
        boolean empty = weight[at] == 0;
        int resident = point[at];
        weight[at]++;
        sumX[at] += x[added];
        sumY[at] += y[added];
        if (empty) {
          point[at] = added;
          return;
        }
        if (depth == DEEPEST) {
          // Points in one place stay together.
          return;
        }
        if (resident != NONE) {
          int child = quarter(x[resident], y[resident], left + half, top + half);
          int moved = square(half);
          inner[4 * at + child] = moved;
          point[moved] = resident;
          weight[moved] = 1;
          sumX[moved] = x[resident];
          sumY[moved] = y[resident];
          point[at] = NONE;
        }
        int child = quarter(x[added], y[added], left + half, top + half);
        if (inner[4 * at + child] == NONE) {
          int made = square(half);
          inner[4 * at + child] = made;
        }
        at = inner[4 * at + child];
        left += child % 2 == 1 ? half : 0;
        top += child >= 2 ? half : 0;
        half /= 2;
      }
    }

    private static int quarter(double x, double y, double middleX, double middleY) {
      return (x >= middleX ? 1 : 0) + (y >= middleY ? 2 : 0);
    }

    /** Adds what pushes a point away from all others. */
    void repel(int of, double[] x, double[] y, double[] moveX, double[] moveY) {
      int left = 0;
      waiting[left++] = 0;
      while (left > 0) {
        int at = waiting[--left];
        if (point[at] == of && weight[at] == 1) {
          continue;
        }
        double dx = x[of] - sumX[at] / weight[at];
        double dy = y[of] - sumY[at] / weight[at];
        double square = dx * dx + dy * dy;
        if (point[at] != NONE || width[at] * width[at] < FAR * FAR * square) {
          if (square < NEAREST) {
            // Two in one place part in a way that is theirs.
            dx = ((of * 31 + 7) % 17 - 8) * NEAREST;
            dy = ((of * 17 + 3) % 13 - 6) * NEAREST;
            square = NEAREST;
          }
          double push = weight[at] / square;
          moveX[of] += dx * push;
          moveY[of] += dy * push;
          continue;
        }
        for (int child = 4 * at; child < 4 * at + 4; child++) {
          if (inner[child] != NONE) {
            waiting[left++] = inner[child];
          }
        }
      }
    }
  }
}
