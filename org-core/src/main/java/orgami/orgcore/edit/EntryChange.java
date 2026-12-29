package orgami.orgcore.edit;

import java.util.Objects;

/**
 * What happens to one entry. An entry of the old text is named by its place in {@code
 * Document.allEntries}, from 0. An entry that moves is removed at one place and added at another.
 */
public sealed interface EntryChange {
  /**
   * The own text of the entry changes.
   *
   * @param outline its structure after the change; equal to the one before when only text that has
   *     no structure changes, such as a line of a drawer
   */
  record Modified(int entry, EntryOutline outline) implements EntryChange {
    public Modified {
      Objects.requireNonNull(outline);
      requireIndex(entry);
    }
  }

  /** The entry disappears. Its child entries stay unless they are removed too. */
  record Removed(int entry) implements EntryChange {
    public Removed {
      requireIndex(entry);
    }
  }

  /**
   * An entry appears.
   *
   * @param position the entry of the old text that it comes before, or the number of entries if it
   *     is the last one
   * @param outline its structure
   */
  record Added(int position, EntryOutline outline) implements EntryChange {
    public Added {
      Objects.requireNonNull(outline);
      requireIndex(position);
    }
  }

  private static void requireIndex(int index) {
    if (index < 0) {
      throw new IllegalArgumentException("not an entry: " + index);
    }
  }
}
