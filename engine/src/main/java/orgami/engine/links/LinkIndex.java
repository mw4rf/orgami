package orgami.engine.links;

import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.orgcore.text.OrgCharacters;

/**
 * What links can lead to in a workspace: for each file, tables of its custom identifiers, titles,
 * targets and names. Immutable, and a pure function of the {@link WorkspaceIndex} it is made of.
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

  /** By each name that {@link #named} looks for. */
  private final Map<String, List<Path>> names = new HashMap<>();

  private LinkIndex(WorkspaceIndex workspace, Map<FileIndex, FileTargets> targets) {
    this.workspace = workspace;
    this.targets = targets;
    this.paths =
        workspace.files().stream()
            .map(file -> file.outline().file().path())
            .collect(Collectors.groupingBy(LinkIndex::plain));
    for (FileIndex file : workspace.files()) {
      for (String name : targets.get(file).noteNames()) {
        names.computeIfAbsent(name, _ -> new ArrayList<>(1)).add(file.outline().file().path());
      }
    }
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

  /**
   * Returns the files that have a text as their title or as their name without {@code .org}, in the
   * order of the paths. Letter case, the blanks between the words and the composition of accents do
   * not matter.
   */
  List<Path> named(String name) {
    return names.getOrDefault(FileTargets.nameKey(name), List.of());
  }

  private static String plain(Path file) {
    // Another letter case may have its accents composed otherwise.
    String composed = Normalizer.normalize(file.toString(), Normalizer.Form.NFC);
    return Normalizer.normalize(OrgCharacters.foldCase(composed), Normalizer.Form.NFC);
  }

  Optional<FileTargets> targets(Path file) {
    return workspace.file(file).map(targets::get);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkIndex[files=" + targets.size() + "]";
  }
}
