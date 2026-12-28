package orgami.orgcore.tree;

import orgami.orgcore.text.Span;

/**
 * A node of the document tree (plan/ORG-FORMAT.md §1): a kind and a span of the source text.
 *
 * <p>A node never holds text. Its text is {@code source.text(node.span())}. Invariant of every tree
 * the parser builds: the children of a node tile its span, in order, without gap or overlap, and no
 * node other than an empty document is empty. The constructors do not check it; {@link Tiling}
 * does.
 *
 * <p>Trees can be deep: use {@link Trees} rather than recursion, and do not compare trees with
 * {@code equals}, which is recursive; compare a {@link StructureDigest}.
 */
public sealed interface Node permits Container, Leaf, Element {
  Span span();
}
