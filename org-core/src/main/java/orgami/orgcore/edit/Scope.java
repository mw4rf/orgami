package orgami.orgcore.edit;

/** The part of a document that a {@link Region} belongs to. */
public sealed interface Scope {
  /**
   * The text of an entry without its child entries: {@code Entry.ownSpan}.
   *
   * @param index place of the entry in {@code Document.allEntries}, from 0
   */
  record EntryText(int index) implements Scope {
    public EntryText {
      if (index < 0) {
        throw new IllegalArgumentException("not an entry: " + index);
      }
    }
  }

  /** The parts that belong to no entry. */
  enum Place implements Scope {
    /** The text before the first headline, byte order mark included; it may be empty. */
    ZEROTH_SECTION,
    /**
     * The end of the file, for its final newline only. The region is the empty range at the end of
     * the text when the newline is added, and the range of the newline when it is removed.
     */
    END_OF_FILE
  }
}
