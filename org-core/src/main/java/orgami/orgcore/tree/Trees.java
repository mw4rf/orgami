package orgami.orgcore.tree;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

/**
 * Queries on any tree of nodes. None is recursive, so the depth of a tree is limited by memory
 * only.
 */
public final class Trees {
  private Trees() {}

  public static void walk(Node root, NodeVisitor visitor) {
    record Open(Container container, Iterator<? extends Node> children) {}

    Deque<Open> open = new ArrayDeque<>();
    Node node = root;
    while (true) {
      boolean inside = visitor.enter(node);
      if (node instanceof Container container) {
        open.push(
            new Open(
                container, inside ? container.children().iterator() : Collections.emptyIterator()));
      }
      while (!open.isEmpty() && !open.peek().children().hasNext()) {
        visitor.leave(open.pop().container());
      }
      if (open.isEmpty()) {
        return;
      }
      node = open.peek().children().next();
    }
  }

  /** Returns the leaves of a tree in order. */
  public static List<Leaf> leaves(Node root) {
    List<Leaf> leaves = new ArrayList<>();
    walk(
        root,
        node -> {
          if (node instanceof Leaf leaf) {
            leaves.add(leaf);
          }
          return true;
        });
    return Collections.unmodifiableList(leaves);
  }

  /** Returns every node of one kind in a tree, the root included, in text order. */
  public static <T extends Node> List<T> all(Node root, Class<T> kind) {
    List<T> found = new ArrayList<>();
    walk(
        root,
        node -> {
          if (kind.isInstance(node)) {
            found.add(kind.cast(node));
          }
          return true;
        });
    return Collections.unmodifiableList(found);
  }

  /**
   * Returns the nodes that contain the character at an offset, from the root to a leaf; nothing if
   * the root does not contain it.
   */
  public static List<Node> path(Node root, int offset) {
    List<Node> path = new ArrayList<>();
    Optional<? extends Node> next = Optional.of(root).filter(node -> node.span().contains(offset));
    while (next.isPresent()) {
      Node node = next.get();
      path.add(node);
      next =
          node instanceof Container container
              ? container.children().stream()
                  .filter(child -> child.span().contains(offset))
                  .findFirst()
              : Optional.empty();
    }
    return Collections.unmodifiableList(path);
  }
}
