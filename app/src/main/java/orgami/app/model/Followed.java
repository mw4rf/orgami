package orgami.app.model;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.app.write.Concern;
import orgami.app.write.Concern.Designated;
import orgami.engine.index.EntryInfo;
import orgami.store.EntryRef;

/**
 * The entries that a refused change was for, as their files change. Used on the JavaFX Application
 * Thread.
 */
public final class Followed {
  /** An entry, and all that it was known by. */
  public static final class One {
    private EntryInfo now;
    private final Set<EntryRef> references = new HashSet<>();

    /** The text of the file in which it was missing first; null as long as it is there. */
    private String missing;

    private boolean gone;

    private One(Designated entry) {
      now = entry.entry().info();
      references.add(entry.reference());
    }

    /** Returns the entry as it was found last. */
    public EntryInfo now() {
      return now;
    }

    public boolean isMissing() {
      return missing != null;
    }

    /** Takes what the entry has become. */
    public void become(Designated entry) {
      now = entry.entry().info();
      references.add(entry.reference());
    }

    /**
     * Takes note that the entry is not in its file any more.
     *
     * @param text that of the file
     */
    public void miss(String text) {
      missing = text;
    }

    private boolean is(Designated other) {
      return now.file().path().equals(other.entry().path())
          && references.contains(other.reference());
    }
  }

  private final String kind;
  private final List<One> entries;

  public Followed(Concern concern) {
    kind = concern.kind();
    entries = concern.entries().stream().map(One::new).toList();
  }

  public List<One> entries() {
    return entries;
  }

  /** Whether another change is the same kind of operation for the same entries. */
  public boolean isOf(Concern other) {
    if (!kind.equals(other.kind()) || entries.size() != other.entries().size()) {
      return false;
    }
    List<One> left = new ArrayList<>(entries);
    for (Designated entry : other.entries()) {
      Optional<One> same = left.stream().filter(one -> one.is(entry)).findFirst();
      if (same.isEmpty()) {
        return false;
      }
      left.remove(same.get());
    }
    return true;
  }

  /**
   * Whether a change that was made leaves nothing to say of this one: any change of its entry, or
   * the same one if it is for several entries or for none.
   */
  public boolean isSettledBy(Concern made) {
    return entries.size() == 1
        ? made.entries().stream().anyMatch(entries.getFirst()::is)
        : isOf(made);
  }

  /**
   * Takes note of a write of orgami.
   *
   * @return whether it has taken away the last of the entries. One that another program has taken
   *     away does not count: the user may not know it.
   */
  public boolean isGoneWith(Path file, String text) {
    if (entries.isEmpty()) {
      return false;
    }
    for (One one : entries) {
      if (one.now.file().path().equals(file) && text.equals(one.missing)) {
        one.gone = true;
      }
    }
    return entries.stream().allMatch(one -> one.gone);
  }
}
