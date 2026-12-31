package orgami.app.session;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;
import orgami.engine.diagnostics.Diagnostic;
import orgami.engine.index.FileIndex;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.WorkspacePreferences;
import orgami.engine.view.AgendaSource;
import orgami.store.FileSnapshot;
import orgami.store.PathPatterns;
import orgami.store.ReadOnlyReason;
import orgami.store.ScanProblem;

/** The files of the workspace and what the engine makes of them. Immutable. */
public final class WorkspaceContent {
  static final WorkspaceContent EMPTY =
      new WorkspaceContent(
          new Places(List.of(), List.of()),
          Collections.emptySortedMap(),
          List.of(),
          WorkspaceIndex.EMPTY,
          List.of(),
          WorkspaceIndex.EMPTY,
          List.of(),
          (_, _, _, _) -> List.of(),
          Set.of());

  private final Places places;
  private final SortedMap<Path, FileSnapshot> files;
  private final List<ScanProblem> problems;
  private final WorkspaceIndex index;
  private final List<Diagnostic> diagnostics;
  private final WorkspaceIndex listed;
  private final List<FileOutline> listedFiles;
  private final AgendaSource agenda;
  private final Set<Path> reread;
  private final int entries;

  WorkspaceContent(
      Places places,
      SortedMap<Path, FileSnapshot> files,
      List<ScanProblem> problems,
      WorkspaceIndex index,
      List<Diagnostic> diagnostics,
      WorkspaceIndex listed,
      List<FileOutline> listedFiles,
      AgendaSource agenda,
      Set<Path> reread) {
    this.places = places;
    this.files = files;
    this.problems = problems;
    this.index = index;
    this.diagnostics = diagnostics;
    this.listed = listed;
    this.listedFiles = List.copyOf(listedFiles);
    this.agenda = agenda;
    this.reread = Set.copyOf(reread);
    this.entries = index.files().stream().mapToInt(file -> file.outline().entries().size()).sum();
  }

  /** Returns the folders that are open, whether they exist or not. */
  public List<Path> roots() {
    return places.roots();
  }

  /** Returns every file, those that could not be read included. */
  public SortedMap<Path, FileSnapshot> files() {
    return files;
  }

  /** Returns the folders that could not be looked into. */
  public List<ScanProblem> problems() {
    return problems;
  }

  /** Whether a file is an archive. */
  public boolean isArchive(Path file) {
    FileSnapshot known = files.get(file);
    return known != null
        && known.readOnlyReasons().stream().anyMatch(ReadOnlyReason.Archive.class::isInstance);
  }

  /** Returns the index of every file that could be read as an Org file, archives included. */
  public WorkspaceIndex index() {
    return index;
  }

  /** Returns what the engine found worth knowing, without any text. */
  public List<Diagnostic> diagnostics() {
    return diagnostics;
  }

  /**
   * Returns the index of the files that contribute to lists and calendars: those of the areas that
   * are agendas, and those that no area claims. An archive never does.
   */
  public WorkspaceIndex listed() {
    return listed;
  }

  /**
   * Returns the outlines of {@link #listed} in the order of the workspace: that of the folders in
   * the preferences, then of the paths.
   */
  public List<FileOutline> listedFiles() {
    return listedFiles;
  }

  /**
   * Returns the outlines of {@link #listed} and of some other files, archives included if they are
   * among them, in the order of {@link #listedFiles}. A file that is unknown is left out.
   */
  public List<FileOutline> listedFilesAnd(Set<Path> others) {
    return others.stream().allMatch(file -> listed.file(file).isPresent())
        ? listedFiles
        : places.inOrder(
            index.files().stream()
                .map(FileIndex::outline)
                .filter(file ->
                    others.contains(file.file().path())
                        || listed.file(file.file().path()).isPresent()));
  }

  /** Returns the agenda of {@link #listedFiles}. */
  public AgendaSource agenda() {
    return agenda;
  }

  /** Returns the files that were parsed for this state; the others are shared with the former. */
  public Set<Path> reread() {
    return reread;
  }

  public int entryCount() {
    return entries;
  }

  /** Returns the area that a file belongs to: the first one of the preferences that claims it. */
  public Optional<WorkspacePreferences.Area> area(Path file) {
    return places.area(file);
  }

  /** Returns the folder that a file was found in. */
  public Optional<Path> root(Path file) {
    return places.root(file);
  }

  /** Returns the outline of a file, if it could be read as an Org file. */
  public Optional<FileOutline> outline(Path file) {
    return index.file(file).map(FileIndex::outline);
  }

  /** Whether some file cannot be written for a reason that the user may not expect. */
  public boolean hasReadOnlyFiles() {
    return files.values().stream()
        .flatMap(file -> file.readOnlyReasons().stream())
        .anyMatch(reason -> !(reason instanceof ReadOnlyReason.Archive));
  }

  /** Describes the sizes only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "WorkspaceContent[files=" + files.size() + ", entries=" + entries + "]";
  }

  /** The folders and the areas of the preferences. */
  record Places(List<Path> roots, List<Claim> claims) {
    /** An area with its patterns compiled. */
    record Claim(WorkspacePreferences.Area area, PathPatterns patterns) {}

    static Places of(List<Path> roots, List<WorkspacePreferences.Area> areas) {
      List<Claim> claims = new ArrayList<>();
      areas.forEach(area -> claims.add(new Claim(area, new PathPatterns(area.paths()))));
      return new Places(List.copyOf(roots), List.copyOf(claims));
    }

    /** The innermost one, as one folder may be inside another. */
    Optional<Path> root(Path file) {
      return roots.stream()
          .filter(file::startsWith)
          .max((a, b) -> Integer.compare(a.getNameCount(), b.getNameCount()));
    }

    Optional<WorkspacePreferences.Area> area(Path file) {
      return root(file)
          .map(root -> root.relativize(file))
          .flatMap(relative ->
              claims.stream()
                  .filter(claim -> claim.patterns().match(relative))
                  .map(Claim::area)
                  .findFirst());
    }

    /** The index gives the files in the order of the paths, which this sort keeps. */
    List<FileOutline> inOrder(WorkspaceIndex listed) {
      return inOrder(listed.files().stream().map(FileIndex::outline));
    }

    /**
     * @param files in the order of the paths
     */
    List<FileOutline> inOrder(Stream<FileOutline> files) {
      return files
          .sorted(
              Comparator.comparingInt(
                  file -> roots.indexOf(root(file.file().path()).orElseThrow())))
          .toList();
    }

    boolean isListed(FileSnapshot file) {
      return area(file.path()).map(WorkspacePreferences.Area::agenda).orElse(true)
          && file.readOnlyReasons().stream().noneMatch(ReadOnlyReason.Archive.class::isInstance);
    }

    WorkspaceIndex listed(Map<Path, FileSnapshot> files, WorkspaceIndex index) {
      return WorkspaceIndex.of(
          index.files().stream()
              .filter(file -> isListed(files.get(file.outline().file().path())))
              .toList());
    }
  }

  static SortedMap<Path, FileSnapshot> sorted(Map<Path, FileSnapshot> files) {
    return Collections.unmodifiableSortedMap(new TreeMap<>(files));
  }
}
