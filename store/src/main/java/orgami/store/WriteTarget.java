package orgami.store;

import java.util.Objects;
import orgami.store.GateTarget.Extent;

/** What part of a file a {@link WriteRequest} is for. */
public sealed interface WriteTarget {
  /**
   * The entry the user acted on.
   *
   * @param ref captured when the user acted
   * @param extent what the change may affect; the gate refuses anything else
   */
  record Entry(EntryRef ref, Extent extent) implements WriteTarget {
    public Entry {
      Objects.requireNonNull(ref);
      Objects.requireNonNull(extent);
    }
  }

  /**
   * An existing file, without any entry designated: an entry added at the top level, a change of
   * the text before the first headline or of every entry.
   *
   * @param archive whether this is the archive operation, the only one that writes archive files
   *     (DEC-029)
   */
  record WholeFile(boolean archive) implements WriteTarget {}

  /**
   * A file that does not exist yet, in a directory that does. The operation is given an empty text.
   *
   * @param archive as for {@link WholeFile}
   */
  record NewFile(boolean archive) implements WriteTarget {}
}
