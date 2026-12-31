package orgami.engine.history;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import orgami.engine.history.EntryMerge.Choice;
import orgami.engine.history.EntryMerge.Conflict;
import orgami.engine.history.EntryMerge.Version;
import orgami.engine.history.MergeText.Taken;
import orgami.orgcore.edit.BodyOutline;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.tree.Document;

/**
 * The entries of the three texts of a merge, each one once ({@link Node}), with what becomes of it
 * as far as no choice is needed.
 */
final class MergeTree {
  /** Said of an entry that a text does not have. */
  static final int NONE = Integer.MIN_VALUE;

  private static final int TOP = EntryPairs.TOP;

  /** One of the three texts. */
  enum Origin {
    ANCESTOR,
    MINE,
    THEIRS;

    Origin other() {
      return this == MINE ? THEIRS : MINE;
    }
  }

  /** What becomes of an entry. The first one of a tree is the text before the first headline. */
  static final class Node {
    /** Its place in each of the texts, by {@link Origin}. */
    private final int[] at = {NONE, NONE, NONE};

    private Taken body = Taken.SAME;
    private Taken blanks = Taken.SAME;
    private Taken place = Taken.SAME;

    /** The number of its conflict, or {@link #NONE}. */
    private int conflict = NONE;

    /** The conflict about an entry above it with which it was removed, or {@link #NONE}. */
    private int follows = NONE;

    int at(Origin origin) {
      return at[origin.ordinal()];
    }

    boolean isIn(Origin origin) {
      return at(origin) != NONE;
    }

    Taken body() {
      return body;
    }

    Taken blanks() {
      return blanks;
    }

    Taken place() {
      return place;
    }

    OptionalInt conflict() {
      return conflict == NONE ? OptionalInt.empty() : OptionalInt.of(conflict);
    }

    OptionalInt follows() {
      return follows == NONE ? OptionalInt.empty() : OptionalInt.of(follows);
    }

    /** The side that has an entry which the other removed. */
    Optional<Origin> keeper() {
      return isIn(Origin.ANCESTOR) && isIn(Origin.MINE) != isIn(Origin.THEIRS)
          ? Optional.of(isIn(Origin.MINE) ? Origin.MINE : Origin.THEIRS)
          : Optional.empty();
    }
  }

  private final Side[] sides;
  private final Moves[] moves;
  private final Set<String> repeatedIdentifiers = new HashSet<>();
  private final List<Node> nodes = new ArrayList<>();

  /** For each text the node of each of its entries, that of the top first. */
  private final int[][] nodeOf = new int[3][];

  private final List<Conflict> conflicts = new ArrayList<>();
  private final int mergedByThemselves;

  MergeTree(Document ancestor, Document mine, Document theirs) {
    EntryPairs toMine = EntryPairs.between(ancestor, mine);
    EntryPairs toTheirs = EntryPairs.between(ancestor, theirs);
    this.sides = new Side[] {toMine.earlierSide(), toMine.laterSide(), toTheirs.laterSide()};
    this.moves = new Moves[] {null, new Moves(toMine), new Moves(toTheirs)};
    for (Document document : List.of(ancestor, mine, theirs)) {
      repeatedIdentifiers.addAll(repeatedIdentifiers(document));
    }
    for (int i = 0; i < 3; i++) {
      nodeOf[i] = new int[sides[i].count() + 1];
      Arrays.fill(nodeOf[i], NONE);
    }
    addNodes(toMine, toTheirs);
    nodes.forEach(this::merge);
    List<Node> open = inOrder().stream().filter(this::isConflict).toList();
    if (!open.isEmpty()) {
      DocumentOutline outlineOfMine = DocumentOutline.of(mine);
      DocumentOutline outlineOfTheirs = DocumentOutline.of(theirs);
      for (Node node : open) {
        node.conflict = conflicts.size();
        conflicts.add(conflict(node, outlineOfMine, outlineOfTheirs));
      }
    }
    int count = 0;
    for (Node node : nodes) {
      node.follows = conflictAbove(node);
      count += isMergedByItself(node) ? 1 : 0;
    }
    this.mergedByThemselves = count;
  }

  Side side(Origin origin) {
    return sides[origin.ordinal()];
  }

  Node top() {
    return nodes.getFirst();
  }

  Node node(Origin origin, int entry) {
    return nodes.get(nodeOf[origin.ordinal()][entry + 1]);
  }

  /** Returns the node of the entry in which another one is in one of the texts. */
  Node parent(Node node, Origin origin) {
    return node(origin, side(origin).parent(node.at(origin)));
  }

  MergeText text(Node node, Origin origin) {
    return MergeText.of(side(origin), node.at(origin));
  }

  List<Conflict> conflicts() {
    return conflicts;
  }

  int mergedByThemselves() {
    return mergedByThemselves;
  }

  /** Returns the identifiers that one of the texts has more than once. */
  Set<String> repeatedIdentifiers() {
    return repeatedIdentifiers;
  }

  static Set<String> repeatedIdentifiers(Document document) {
    Map<String, Integer> counts = countIdentifiers(document);
    counts.values().removeIf(count -> count < 2);
    return counts.keySet();
  }

  /** Returns how often each identifier is in a text, before the first headline too. */
  static Map<String, Integer> countIdentifiers(Document document) {
    DocumentOutline outline = DocumentOutline.of(document);
    Map<String, Integer> counts = new HashMap<>();
    IntStream.rangeClosed(TOP, outline.entries().size() - 1)
        .boxed()
        .flatMap(entry -> identifiers(outline, entry).stream())
        .forEach(id -> counts.merge(id, 1, Integer::sum));
    return counts;
  }

  /** Org reads the name of a property without case, and {@code +} adds to a value. */
  private static List<String> identifiers(DocumentOutline outline, int entry) {
    BodyOutline body = entry == TOP ? outline.zerothSection() : outline.entries().get(entry).body();
    return body.properties().stream()
        .filter(property ->
            property.key().equalsIgnoreCase("ID") || property.key().equalsIgnoreCase("ID+"))
        .map(property -> property.value().strip())
        .filter(id -> !id.isEmpty())
        .toList();
  }

  // Which entries are the same.

  private void addNodes(EntryPairs toMine, EntryPairs toTheirs) {
    for (int entry = TOP; entry < side(Origin.ANCESTOR).count(); entry++) {
      Node node = new Node();
      nodes.add(node);
      assign(node, Origin.ANCESTOR, entry);
      toMine.laterOf(entry).ifPresent(at -> assign(node, Origin.MINE, at));
      toTheirs.laterOf(entry).ifPresent(at -> assign(node, Origin.THEIRS, at));
    }
    Map<Object, Deque<Integer>> added = new HashMap<>();
    for (int entry : toMine.added()) {
      Node node = new Node();
      nodes.add(node);
      assign(node, Origin.MINE, entry);
      added
          .computeIfAbsent(
              likeness(Origin.MINE, entry, side(Origin.MINE).parent(entry)),
              _ -> new ArrayDeque<>())
          .addLast(entry);
    }
    // In the order of the text: the parent of an entry comes first.
    for (int entry : toTheirs.added()) {
      Node parent = node(Origin.THEIRS, side(Origin.THEIRS).parent(entry));
      Integer same =
          added
              .getOrDefault(
                  likeness(Origin.THEIRS, entry, parent.at(Origin.MINE)), new ArrayDeque<>())
              .pollFirst();
      Node node = same == null ? new Node() : node(Origin.MINE, same);
      if (same == null) {
        nodes.add(node);
      }
      assign(node, Origin.THEIRS, entry);
    }
  }

  /**
   * Returns what makes two entries the same that each side added: the identifier, or the text and
   * the entry in which they are.
   *
   * @param parent where mine has that entry, or {@link #NONE}
   */
  private Object likeness(Origin origin, int entry, int parent) {
    Optional<String> id = side(origin).id(entry);
    return id.isPresent()
        ? id.get()
        : new Added(parent, MergeText.of(side(origin), entry).bodyWithoutEnd());
  }

  private record Added(int parent, String body) {}

  private void assign(Node node, Origin origin, int entry) {
    node.at[origin.ordinal()] = entry;
    // Nearly always the last one; the others were added by mine.
    int index = nodes.getLast() == node ? nodes.size() - 1 : NONE;
    nodeOf[origin.ordinal()][entry + 1] =
        index != NONE ? index : nodeOf[Origin.MINE.ordinal()][node.at(Origin.MINE) + 1];
  }

  // What becomes of each.

  private void merge(Node node) {
    if (!node.isIn(Origin.MINE) || !node.isIn(Origin.THEIRS)) {
      Taken only = node.isIn(Origin.MINE) ? Taken.MINE : Taken.THEIRS;
      node.body = only;
      node.blanks = only;
      node.place = only;
      return;
    }
    MergeText mine = text(node, Origin.MINE);
    MergeText theirs = text(node, Origin.THEIRS);
    if (node.isIn(Origin.ANCESTOR)) {
      MergeText ancestor = text(node, Origin.ANCESTOR);
      node.body = MergeText.body(ancestor.body(), mine.body(), theirs.body());
      node.blanks =
          MergeText.taken(ancestor.blanks(), mine.blanks(), theirs.blanks(), String::equals);
    } else {
      node.body = MergeText.alike(mine.body(), theirs.body()) ? Taken.ALIKE : Taken.CONFLICT;
      node.blanks = Taken.MINE;
    }
    if (node.blanks == Taken.CONFLICT) {
      node.blanks = Taken.MINE;
    }
    node.place = place(node);
  }

  private Taken place(Node node) {
    if (node == top()) {
      return Taken.SAME;
    }
    boolean both = parent(node, Origin.MINE) == parent(node, Origin.THEIRS);
    if (!node.isIn(Origin.ANCESTOR)) {
      return both ? Taken.ALIKE : Taken.CONFLICT;
    }
    boolean mine = hasOtherParent(node, Origin.MINE);
    boolean theirs = hasOtherParent(node, Origin.THEIRS);
    if (mine || theirs) {
      return mine && theirs
          ? both ? Taken.ALIKE : Taken.CONFLICT
          : mine ? Taken.MINE : Taken.THEIRS;
    }
    // Two orders of the same entries are no question: that of mine.
    if (!isSettled(node, Origin.MINE)) {
      return Taken.MINE;
    }
    return isSettled(node, Origin.THEIRS) ? Taken.SAME : Taken.THEIRS;
  }

  boolean hasOtherParent(Node node, Origin origin) {
    return !node.isIn(Origin.ANCESTOR) || parent(node, origin) != parent(node, Origin.ANCESTOR);
  }

  /** Whether an entry kept its place among those with the same parent. */
  boolean isSettled(Node node, Origin origin) {
    return node.isIn(Origin.ANCESTOR) && moves[origin.ordinal()].isSettled(node.at(origin));
  }

  private int level(Node node, Origin origin) {
    return side(origin).level(node.at(origin));
  }

  /** Whether an entry has another level than its parent took it to. */
  private boolean hasOwnLevel(Node node, Origin origin) {
    return node != top()
        && !hasOtherParent(node, origin)
        && level(node, origin) - level(parent(node, origin), origin)
            != level(node, Origin.ANCESTOR) - level(parent(node, Origin.ANCESTOR), Origin.ANCESTOR);
  }

  private boolean isConflict(Node node) {
    if (node.keeper().isPresent()) {
      Origin keeper = node.keeper().get();
      return !MergeText.alike(text(node, keeper).body(), text(node, Origin.ANCESTOR).body())
          || hasOtherParent(node, keeper)
          || hasOwnLevel(node, keeper);
    }
    return node.body == Taken.CONFLICT || node.place == Taken.CONFLICT;
  }

  private Conflict conflict(Node node, DocumentOutline mine, DocumentOutline theirs) {
    boolean removed = node.keeper().isPresent();
    boolean moved = !removed && node.place == Taken.CONFLICT;
    Set<Choice> choices = EnumSet.of(Choice.MINE, Choice.THEIRS);
    if (!removed
        && !moved
        && node != top()
        && identifiers(mine, node.at(Origin.MINE)).isEmpty()
        && identifiers(theirs, node.at(Origin.THEIRS)).isEmpty()) {
      choices.add(Choice.BOTH);
    }
    return new Conflict(
        node.conflict,
        version(node, Origin.ANCESTOR),
        version(node, Origin.MINE),
        version(node, Origin.THEIRS),
        removed || node.body == Taken.CONFLICT,
        moved,
        choices);
  }

  private Optional<Version> version(Node node, Origin origin) {
    return node.isIn(origin)
        ? Optional.of(new Version(node.at(origin), side(origin).own(node.at(origin))))
        : Optional.empty();
  }

  /** Returns the entries of mine in order, then those that only theirs has. */
  private List<Node> inOrder() {
    List<Node> all = new ArrayList<>();
    for (Origin origin : List.of(Origin.MINE, Origin.THEIRS)) {
      for (int entry = TOP; entry < side(origin).count(); entry++) {
        Node node = node(origin, entry);
        if (origin == Origin.MINE || !node.isIn(Origin.MINE)) {
          all.add(node);
        }
      }
    }
    return all;
  }

  /** Returns the conflict with which an entry stays or goes that one side removed. */
  private int conflictAbove(Node node) {
    if (node.keeper().isEmpty() || node.conflict != NONE) {
      return NONE;
    }
    Origin keeper = node.keeper().get();
    Node above = parent(node, keeper);
    while (above.keeper().isPresent()) {
      if (above.conflict != NONE) {
        return above.conflict;
      }
      above = parent(above, keeper);
    }
    return NONE;
  }

  private boolean isMergedByItself(Node node) {
    if (node.conflict != NONE || node.follows != NONE) {
      return false;
    }
    if (!node.isIn(Origin.MINE) && !node.isIn(Origin.THEIRS)) {
      return false;
    }
    return !node.isIn(Origin.MINE)
        || !node.isIn(Origin.THEIRS)
        || isOneSided(node.body)
        || isOneSided(node.place)
        || node.isIn(Origin.ANCESTOR)
            && hasOwnLevel(node, Origin.MINE) != hasOwnLevel(node, Origin.THEIRS);
  }

  private static boolean isOneSided(Taken taken) {
    return taken == Taken.MINE || taken == Taken.THEIRS;
  }

  /** Describes the sizes only. */
  @Override
  public String toString() {
    return "MergeTree[nodes=" + nodes.size() + ", conflicts=" + conflicts.size() + "]";
  }
}
