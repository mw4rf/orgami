package orgami.orgcore.tree;

/**
 * A part of a section. Whatever is not recognised as another element is a {@link Paragraph}: there
 * is no error element.
 */
public sealed interface Element extends Node
    permits PropertyDrawer,
        Drawer,
        Block,
        KeywordLine,
        Comment,
        PlainList,
        Table,
        FixedWidth,
        HorizontalRule,
        FootnoteDefinition,
        Clock,
        Paragraph,
        BlankLines {}
