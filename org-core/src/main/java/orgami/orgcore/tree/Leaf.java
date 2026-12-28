package orgami.orgcore.tree;

/** A node without children. The leaves of a document, in order, make up its text. */
public sealed interface Leaf extends Node
    permits Token, TimestampNode, Comment, FixedWidth, HorizontalRule, Paragraph, BlankLines {}
