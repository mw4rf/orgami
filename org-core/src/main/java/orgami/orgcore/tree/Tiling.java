package orgami.orgcore.tree;

import java.util.Optional;
import orgami.orgcore.text.Span;

/**
 * The check behind SAFETY S2: the children of every container tile it, so the leaves tile the text.
 * It knows nothing of the kinds of nodes and holds for any tree.
 */
public final class Tiling {
  private Tiling() {}

  /** How a tree fails to tile. */
  public enum Fault {
    /** A node below the root has an empty span. */
    EMPTY_NODE,
    /** Text that no child covers, in the middle or at the end of a container. */
    GAP,
    /** A child starts before the end of the previous one, or before its parent. */
    OVERLAP,
    /** A child ends after its parent. */
    OVERFLOW
  }

  /**
   * The first fault of a tree.
   *
   * @param container span of the container whose children are wrong
   * @param offset where the children go wrong
   */
  public record Defect(Fault fault, Span container, int offset) {}

  /**
   * Returns the first defect in text order. An empty root is accepted only without children, which
   * is the document of the empty text.
   */
  public static Optional<Defect> firstDefect(Node root) {
    Finder finder = new Finder();
    Trees.walk(root, finder);
    return Optional.ofNullable(finder.defect);
  }

  private static final class Finder implements NodeVisitor {
    private Defect defect;

    @Override
    public boolean enter(Node node) {
      if (defect == null && node instanceof Container container) {
        defect = check(container);
      }
      return defect == null;
    }

    private static Defect check(Container container) {
      Span span = container.span();
      int covered = span.start();
      for (Node child : container.children()) {
        int start = child.span().start();
        if (child.span().isEmpty()) {
          return new Defect(Fault.EMPTY_NODE, span, start);
        }
        if (start != covered) {
          return start > covered
              ? new Defect(Fault.GAP, span, covered)
              : new Defect(Fault.OVERLAP, span, start);
        }
        covered = child.span().end();
        if (covered > span.end()) {
          return new Defect(Fault.OVERFLOW, span, span.end());
        }
      }
      return covered < span.end() ? new Defect(Fault.GAP, span, covered) : null;
    }
  }
}
