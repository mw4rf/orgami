package orgami.engine.index;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Entry;

/** The entries of one file with their meaning. Immutable, and a pure function of the file. */
public final class FileOutline {
  private final OrgFile file;
  private final List<EntryInfo> entries;

  private FileOutline(OrgFile file, List<EntryInfo> entries) {
    this.file = file;
    this.entries = List.copyOf(entries);
  }

  public static FileOutline of(OrgFile file) {
    FileContext context = FileContext.of(file);
    List<EntryInfo> entries = new ArrayList<>();
    // The entries that contain the next one or its siblings, the innermost first.
    Deque<EntryInfo> open = new ArrayDeque<>();
    for (Entry entry : file.document().allEntries()) {
      while (!open.isEmpty() && open.peek().entry().level() >= entry.level()) {
        open.pop();
      }
      EntryInfo info = new EntryInfo(context, entry, Optional.ofNullable(open.peek()));
      entries.add(info);
      open.push(info);
    }
    return new FileOutline(file, entries);
  }

  public OrgFile file() {
    return file;
  }

  /** Returns every entry at any depth, in text order. */
  public List<EntryInfo> entries() {
    return entries;
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FileOutline[entries=" + entries.size() + "]";
  }
}
