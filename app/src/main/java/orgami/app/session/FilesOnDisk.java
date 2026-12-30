package orgami.app.session;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import orgami.app.work.Background;
import orgami.engine.notes.Notes;
import orgami.engine.preferences.SidebarPreferences;
import orgami.store.FileLook;
import orgami.store.PathPatterns;

/**
 * What the sidebar shows of the disk and the workspace does not know. Immutable. It is looked up in
 * the background, and only read.
 *
 * @param noteFolders the folders that exist among those of the notes, at any depth
 * @param changed when each file was changed last; empty if nobody asked, and without the files that
 *     do not tell it
 */
public record FilesOnDisk(Set<Path> noteFolders, Map<Path, Instant> changed) {

  public FilesOnDisk {
    noteFolders = Set.copyOf(noteFolders);
    changed = Map.copyOf(changed);
  }

  /**
   * Looks at the disk. Not on the JavaFX Application Thread.
   *
   * @param times whether the times of the files are of use
   */
  public static FilesOnDisk look(SessionState state, boolean times) {
    Background.requireBackground();
    return new FilesOnDisk(
        showsTree(state.preferences().ui().sidebar()) ? noteFolders(state) : Set.of(),
        times ? changed(state) : Map.of());
  }

  private static boolean showsTree(SidebarPreferences sidebar) {
    return sidebar.notes() == SidebarPreferences.NotesLayout.TREE
        && sidebar.groups().contains(SidebarPreferences.Group.NOTES);
  }

  private static Map<Path, Instant> changed(SessionState state) {
    Map<Path, Instant> changed = new HashMap<>();
    for (Path file : state.content().files().keySet()) {
      // Nothing if it has just been removed; the next state is without it.
      FileLook.modified(file).ifPresent(time -> changed.put(file, time));
    }
    return changed;
  }

  /**
   * Returns the folders of the workspace, those without files included. Not on the JavaFX
   * Application Thread.
   */
  public static Set<Path> folders(SessionState state) {
    Background.requireBackground();
    return inside(state, state.content().roots());
  }

  private static Set<Path> noteFolders(SessionState state) {
    return inside(state, Notes.folders(state.content().roots(), state.preferences().notes()));
  }

  /**
   * Links in a folder are not followed: what is behind them is known by its files only. What cannot
   * be looked into is a problem of the workspace, which says so.
   */
  private static Set<Path> inside(SessionState state, Collection<Path> folders) {
    WorkspaceContent content = state.content();
    PathPatterns excluded = new PathPatterns(state.preferences().workspace().exclude());
    Set<Path> found = new TreeSet<>();
    Deque<Path> open = new ArrayDeque<>();
    folders.stream().filter(Files::isDirectory).forEach(open::add);
    while (!open.isEmpty()) {
      Path folder = open.remove();
      Optional<Path> root = content.root(folder);
      if (root.isEmpty() || isExcluded(root.get(), folder, excluded) || !found.add(folder)) {
        continue;
      }
      open.addAll(FileLook.foldersIn(folder));
    }
    return found;
  }

  /** As the scan of the workspace does: what is in an excluded folder is excluded with it. */
  private static boolean isExcluded(Path root, Path folder, PathPatterns excluded) {
    Path relative = root.relativize(folder);
    for (int length = 1; length <= relative.getNameCount() && !folder.equals(root); length++) {
      if (excluded.match(relative.subpath(0, length))) {
        return true;
      }
    }
    return false;
  }

  /** Describes the size only (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FilesOnDisk[noteFolders=" + noteFolders.size() + ", changed=" + changed.size() + "]";
  }
}
