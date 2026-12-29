package orgami.engine.operations;

/**
 * Where a change that moves entries of a file leaves the others.
 *
 * @param first the first entry that moves
 * @param end the place after the last one
 * @param position the entry before which they go, or the number of entries
 * @param added how many entries come there
 */
record EntryShift(int first, int end, int position, int added) {
  /**
   * Returns the place that an entry then has in {@code Document.allEntries}.
   *
   * @param entry one that does not move
   */
  int of(int entry) {
    return entry - (entry >= end ? end - first : 0) + (entry >= position ? added : 0);
  }
}
