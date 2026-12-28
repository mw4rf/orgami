package orgami.orgcore.tree;

/** Called by {@link Trees#walk} on each node, parents before children, in text order. */
@FunctionalInterface
public interface NodeVisitor {
  /** Returns whether to visit the children of the node. */
  boolean enter(Node node);

  /** Called after the children of a container, whether or not they were visited. */
  default void leave(Container container) {}
}
