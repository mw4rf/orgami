package orgami.store;

import java.util.List;
import java.util.Objects;

/** The entry that a change is for, as it was located in the old text (plan/SAFETY.md §5). */
public sealed interface GateTarget {
  /**
   * No entry was designated: a text before the first headline, an entry added at the top level, or
   * a change of every entry. Only for operations that the user does not start from an entry.
   */
  record WholeFile() implements GateTarget {}

  /**
   * An entry that the user acted on.
   *
   * @param entry its place in {@code Document.allEntries} of the old text, from 0
   * @param reference what the user acted on, captured before; the gate checks that it designates
   *     this entry and no other
   * @param extent what the change may affect
   */
  record Located(int entry, Reference reference, Extent extent) implements GateTarget {
    public Located {
      Objects.requireNonNull(reference);
      Objects.requireNonNull(extent);
      if (entry < 0) {
        throw new IllegalArgumentException("not an entry: " + entry);
      }
    }
  }

  /** What a change of an entry may affect, besides the statistics cookies of its ancestors. */
  enum Extent {
    /** The own text of the entry. */
    ENTRY,
    /** The entry and those it contains. */
    SUBTREE
  }

  /** One of the two forms of an entry reference. */
  sealed interface Reference {
    /** The {@code :ID:} of the entry. The entry must keep it. */
    record ById(String id) implements Reference {
      @Override
      public String toString() {
        return "ById[]";
      }
    }

    /**
     * The form for an entry without identifier, or whose identifier the change removes.
     *
     * @param path the titles from the root, that of the entry last
     * @param ordinal how many siblings with the same title come before it
     * @param textHash the hash of its own text, see {@code StructureDigest.Body}
     */
    record ByContent(List<String> path, int ordinal, String textHash) implements Reference {
      public ByContent {
        path = List.copyOf(path);
      }

      @Override
      public String toString() {
        return "ByContent[depth=" + path.size() + ", ordinal=" + ordinal + "]";
      }
    }
  }
}
