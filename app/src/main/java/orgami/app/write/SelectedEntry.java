package orgami.app.write;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import orgami.engine.index.EntryInfo;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.store.EntryRef;

/**
 * An entry that the user has selected, as it is displayed. Whatever shows entries, a list or an
 * outline, designates them to the inspector and to the {@link Writer} with this. Immutable.
 */
public record SelectedEntry(EntryInfo info) {
  public SelectedEntry {
    Objects.requireNonNull(info);
  }

  public OrgFile file() {
    return info.file();
  }

  public Path path() {
    return file().path();
  }

  /** Whether it has a keyword, and so can be done. */
  public boolean isTask() {
    return info.keyword().isPresent();
  }

  /** Returns the place of the entry in {@code Document.allEntries}. */
  public int index() {
    List<Entry> all = file().document().allEntries();
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i) == info.entry()) {
        return i;
      }
    }
    throw new IllegalStateException("the entry is not in its file");
  }

  OptionalInt place() {
    return OptionalInt.of(index());
  }

  /**
   * Returns what finds the entry again in the file as it is when it is written.
   *
   * @param byContent whether its identifier must not be used, as it is what changes
   */
  EntryRef reference(boolean byContent) {
    Document document = file().document();
    return byContent
        ? EntryRef.captureByContent(document, index())
        : EntryRef.capture(document, index());
  }

  /** Describes the place only. */
  @Override
  public String toString() {
    return "SelectedEntry[" + path() + "]";
  }
}
