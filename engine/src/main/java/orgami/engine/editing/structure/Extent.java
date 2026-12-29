package orgami.engine.editing.structure;

/** What the text of an editor is in its file. */
public enum Extent {
  /** The whole file. */
  FILE,
  /** An entry with those it contains: the first line is its headline, whose level cannot change. */
  SUBTREE,
  /** The text of an entry, or that before the first headline: it can have no headline. */
  SECTION
}
