package orgami.engine.operations;

/** Where a refiled entry goes among those of its new parent, as {@code org-reverse-note-order}. */
public enum RefilePlace {
  /** Before them, after the text of the parent. */
  FIRST,
  /** After them, as Org does by default. */
  LAST
}
