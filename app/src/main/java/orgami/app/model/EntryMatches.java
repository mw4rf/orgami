package orgami.app.model;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import orgami.app.model.ListItem.EntryRow;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.store.EntryRef;
import orgami.store.GateTarget.Reference;
import orgami.store.GateTarget.Reference.ByContent;

/**
 * Which entry of the files as they are now is an entry of the files as they were. Immutable.
 *
 * <p>A file that did not change has the same entries. In one that was read again, an entry is found
 * as {@link EntryRef} finds it: by its identifier, else by its place in the outline and its text. A
 * list may be less strict than a write, so an entry whose text has changed is still found by its
 * place, and one whose title has changed too if nothing else in the file has moved. To write to an
 * entry, take an {@link EntryRef} of it.
 */
public final class EntryMatches {
  /** For lists made from the same files. */
  public static final EntryMatches SAME_FILES = new EntryMatches(Map.of(), entry -> entry);

  /** The entries of the files that were read again; those that are gone have no value. */
  private final Map<OrgFile, Map<EntryInfo, EntryInfo>> changed;

  private final UnaryOperator<EntryInfo> next;

  private EntryMatches(
      Map<OrgFile, Map<EntryInfo, EntryInfo>> changed, UnaryOperator<EntryInfo> next) {
    this.changed = changed;
    this.next = next;
  }

  /** Puts another entry in the place of what each one has become, for instance one in sight. */
  public EntryMatches then(UnaryOperator<EntryInfo> after) {
    return new EntryMatches(changed, entry -> after.apply(next.apply(entry)));
  }

  /**
   * Compares what a list shows with the files as they are now. Not on the JavaFX Application
   * Thread; it takes time for the files that changed only.
   */
  public static EntryMatches between(AgendaList shown, Collection<FileOutline> files) {
    List<EntryInfo> entries = new ArrayList<>();
    for (ListItem item : shown.items()) {
      if (item instanceof EntryRow row) {
        entries.add(row.entry());
      }
    }
    return between(entries, files);
  }

  /** Does the same for entries that are shown elsewhere than in a list. */
  public static EntryMatches between(Collection<EntryInfo> entries, Collection<FileOutline> files) {
    Background.requireBackground();
    Map<Path, FileOutline> now = new HashMap<>();
    files.forEach(file -> now.put(file.file().path(), file));
    Map<OrgFile, List<EntryInfo>> rows = new IdentityHashMap<>();
    entries.forEach(entry -> rows.computeIfAbsent(entry.file(), _ -> new ArrayList<>()).add(entry));
    Map<OrgFile, Map<EntryInfo, EntryInfo>> changed = new IdentityHashMap<>();
    rows.forEach((file, inFile) -> {
      FileOutline after = now.get(file.path());
      if (after == null) {
        changed.put(file, Map.of());
      } else if (after.file() != file) {
        changed.put(file, matches(inFile, file.document(), after));
      }
    });
    return new EntryMatches(changed, entry -> entry);
  }

  private static Map<EntryInfo, EntryInfo> matches(
      List<EntryInfo> rows, Document before, FileOutline after) {
    int[] places = places(before, after.file().document());
    Map<Entry, Integer> indexes = new IdentityHashMap<>();
    List<Entry> all = before.allEntries();
    for (int i = 0; i < all.size(); i++) {
      indexes.put(all.get(i), i);
    }
    Map<EntryInfo, EntryInfo> found = new IdentityHashMap<>();
    for (EntryInfo row : rows) {
      int place = places[indexes.get(row.entry())];
      if (place >= 0) {
        found.put(row, after.entries().get(place));
      }
    }
    return found;
  }

  /** Returns for each entry of a document its index in another one, or -1. */
  static int[] places(Document before, Document after) {
    List<Reference> old = references(before);
    List<Reference> now = references(after);
    int[] places = new int[old.size()];
    Arrays.fill(places, -1);
    boolean[] taken = new boolean[now.size()];

    // What the store would find; then the same text under the same path, among its namesakes.
    match(old, now, reference -> reference, places, taken);
    match(old, now, EntryMatches::pathAndText, places, taken);
    // The entries under one path, whatever their text.
    Map<List<String>, List<Integer>> pathsNow = byPath(now);
    byPath(old)
        .forEach((path, entries) -> {
          List<Integer> namesakes = pathsNow.getOrDefault(path, List.of());
          // With one more or one less of the same name, nothing tells which one it is.
          if (namesakes.size() == entries.size()) {
            for (int k = 0; k < entries.size(); k++) {
              int at = namesakes.get(k);
              if (places[entries.get(k)] < 0 && !taken[at]) {
                places[entries.get(k)] = at;
                taken[at] = true;
              }
            }
          }
        });
    if (places.length == taken.length) {
      List<Entry> entries = before.allEntries();
      List<Entry> entriesNow = after.allEntries();
      // An entry that was promoted or demoted has another path, and so may those around it.
      for (int i = 0; i < places.length; i++) {
        if (places[i] < 0
            && !taken[i]
            && title(before, entries.get(i)).equals(title(after, entriesNow.get(i)))) {
          places[i] = i;
          taken[i] = true;
        }
      }
      for (int i = 0; i < places.length; i++) {
        if (places[i] < 0 && !taken[i] && entries.get(i).level() == entriesNow.get(i).level()) {
          places[i] = i;
          taken[i] = true;
        }
      }
    }
    return places;
  }

  private static String title(Document document, Entry entry) {
    return entry.headline().title().map(document.source()::text).orElse("");
  }

  /** Matches what has the same key and is not matched yet, in order, as there may be several. */
  private static void match(
      List<Reference> old,
      List<Reference> now,
      Function<Reference, Object> key,
      int[] places,
      boolean[] taken) {
    Map<Object, Deque<Integer>> free = new HashMap<>();
    for (int i = 0; i < taken.length; i++) {
      if (!taken[i]) {
        free.computeIfAbsent(key.apply(now.get(i)), _ -> new ArrayDeque<>()).add(i);
      }
    }
    for (int i = 0; i < places.length; i++) {
      Deque<Integer> found = places[i] < 0 ? free.get(key.apply(old.get(i))) : null;
      if (found != null && !found.isEmpty()) {
        places[i] = found.poll();
        taken[places[i]] = true;
      }
    }
  }

  private static Object pathAndText(Reference reference) {
    return reference instanceof ByContent content
        ? List.of(content.path(), content.textHash())
        : reference;
  }

  private static Map<List<String>, List<Integer>> byPath(List<Reference> references) {
    Map<List<String>, List<Integer>> paths = new HashMap<>();
    for (int i = 0; i < references.size(); i++) {
      if (references.get(i) instanceof ByContent content) {
        paths.computeIfAbsent(content.path(), _ -> new ArrayList<>()).add(i);
      }
    }
    return paths;
  }

  private static List<Reference> references(Document document) {
    return EntryRef.captureAll(document).stream().map(EntryRef::reference).toList();
  }

  /** Returns what an entry has become, or nothing if it is gone. */
  public Optional<EntryInfo> now(EntryInfo before) {
    Map<EntryInfo, EntryInfo> matches = changed.get(before.file());
    return (matches == null ? Optional.of(before) : Optional.ofNullable(matches.get(before)))
        .map(next);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "EntryMatches[changed files=" + changed.size() + "]";
  }
}
