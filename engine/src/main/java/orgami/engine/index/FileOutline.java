package orgami.engine.index;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.Settings;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;

/** The entries of one file with their meaning. Immutable, and a pure function of the file. */
public final class FileOutline {
  private final FileContext context;
  private final List<EntryInfo> entries;

  private FileOutline(FileContext context, List<EntryInfo> entries) {
    this.context = context;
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
    return new FileOutline(context, entries);
  }

  public OrgFile file() {
    return context.file();
  }

  /** Returns every entry at any depth, in text order. */
  public List<EntryInfo> entries() {
    return entries;
  }

  /** Returns the value of a property of the drawer before the first headline. */
  public Optional<String> property(String name) {
    return context.properties().value(Settings.propertyKey(name));
  }

  /** Returns the names of the properties of that drawer, in upper case, in text order. */
  public Set<String> propertyKeys() {
    return context.properties().keys();
  }

  /** Returns the value that the whole file gives to its entries, if they inherit the property. */
  public Optional<String> inheritedProperty(String name) {
    return LocalProperties.meaning(context.literal(Settings.propertyKey(name)));
  }

  /** Returns where the value of {@link #property} is, as {@link EntryInfo#propertyPlace} does. */
  public Optional<Span> propertyPlace(String name) {
    return context.properties().place(Settings.propertyKey(name));
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FileOutline[entries=" + entries.size() + "]";
  }
}
