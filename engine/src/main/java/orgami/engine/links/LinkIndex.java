package orgami.engine.links;

import java.nio.file.Path;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.orgcore.text.OrgCharacters;

/**
 * What links can lead to in a workspace: for each file, tables of its identifiers, titles, targets
 * and names. Immutable, and a pure function of the {@link WorkspaceIndex} it is made of.
 *
 * <p>Whoever holds a {@link WorkspaceIndex} holds this beside it, and calls {@link #update} with
 * each new one: only the files whose {@link FileIndex} is another object are read again. Making it
 * reads the text of these files, so not on the thread of the interface.
 */
public final class LinkIndex {
  public static final LinkIndex EMPTY = new LinkIndex(WorkspaceIndex.EMPTY, Map.of());

  private final WorkspaceIndex workspace;

  /** By the index of the file, which has no equality but identity. */
  private final Map<FileIndex, FileTargets> targets;

  /** By their path without what {@link #alike} does not look at. */
  private final Map<String, List<Path>> paths;

  private LinkIndex(WorkspaceIndex workspace, Map<FileIndex, FileTargets> targets) {
    this.workspace = workspace;
    this.targets = targets;
    this.paths =
        workspace.files().stream()
            .map(file -> file.outline().file().path())
            .collect(Collectors.groupingBy(LinkIndex::plain));
  }

  public static LinkIndex of(WorkspaceIndex workspace) {
    return EMPTY.update(workspace);
  }

  /** Returns the index of another state of the workspace, sharing what did not change. */
  public LinkIndex update(WorkspaceIndex changed) {
    Map<FileIndex, FileTargets> all = new HashMap<>();
    for (FileIndex file : changed.files()) {
      FileTargets known = targets.get(file);
      all.put(file, known == null ? FileTargets.of(file.outline()) : known);
    }
    return new LinkIndex(changed, Map.copyOf(all));
  }

  /** Returns the index that this one is made of. */
  public WorkspaceIndex workspace() {
    return workspace;
  }

  /**
   * Returns the files whose path is another one only by the letter case or by the composition of
   * accents, in the order of the paths. An accent that is missing makes another name.
   */
  List<Path> alike(Path file) {
    return paths.getOrDefault(plain(file), List.of());
  }

  private static String plain(Path file) {
    // Another letter case may have its accents composed otherwise.
    String composed = Normalizer.normalize(file.toString(), Normalizer.Form.NFC);
    return Normalizer.normalize(OrgCharacters.foldCase(composed), Normalizer.Form.NFC);
  }

  Optional<FileTargets> targets(Path file) {
    return workspace.file(file).map(targets::get);
  }

  /** What has an identifier: an entry, or a whole file. */
  record Holder(Path file, Optional<EntryInfo> entry) {}

  /**
   * Returns what has an identifier as written, in the order of the paths. One access to a table per
   * file, as for {@link WorkspaceIndex#withId}.
   */
  List<Holder> withId(String id) {
    String key = OrgCharacters.foldCase(id);
    return workspace.files().stream()
        .flatMap(file ->
            targets.get(file).ids(key).stream()
                .filter(spot -> spot.text().equals(id))
                .map(spot -> new Holder(file.outline().file().path(), spot.entry())))
        .distinct()
        .toList();
  }

  /** Returns what has an identifier in one file, whatever its letter case. */
  List<Holder> withIdInAnyCase(Path file, String id) {
    return targets(file).stream()
        .flatMap(found -> found.ids(OrgCharacters.foldCase(id)).stream())
        .map(spot -> new Holder(file, spot.entry()))
        .distinct()
        .toList();
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkIndex[files=" + targets.size() + "]";
  }
}
