package orgami.app.model;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.app.write.ClockChanges;
import orgami.app.write.SelectedEntry;
import orgami.app.write.StructureChanges;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.RefileHeadings;
import orgami.engine.preferences.RefilePreferences;
import orgami.engine.preferences.RefilePreferences.ShownPath;
import orgami.store.FileSnapshot;

/**
 * The headings that entries can be moved under, as {@code refile.targets} says: those of the first
 * level of their own files if it says nothing, as for Org. Neither the entries themselves nor what
 * they contain are among them, and a file that cannot be written has none. Immutable.
 */
public final class RefileTargets {
  /**
   * A heading.
   *
   * @param name what {@code refile.show_path} says: its file, the titles above it and its own
   */
  public record Target(EntryInfo heading, String name, String folded) {
    /** Returns what designates it as long as neither it nor what it is in gets another title. */
    public CapturePlace place() {
      return new CapturePlace(
          heading.file().path(),
          Stream.concat(heading.outlinePath().stream(), Stream.of(heading.title())).toList());
    }

    /** Describes nothing of the content (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Target[length=" + name.length() + "]";
    }
  }

  private final List<Target> targets;
  private final String separator;

  private RefileTargets(List<Target> targets, String separator) {
    this.separator = separator;
    this.targets = List.copyOf(targets);
  }

  /** Looks at every entry: not for the JavaFX Application Thread. */
  public static RefileTargets of(
      WorkspaceContent content, RefilePreferences preferences, List<SelectedEntry> entries) {
    return of(content, preferences, entries, FileNames.SEPARATOR);
  }

  static RefileTargets of(
      WorkspaceContent content,
      RefilePreferences preferences,
      List<SelectedEntry> entries,
      String separator) {
    Background.requireBackground();
    // Two targets of the preferences may give the same heading.
    Set<EntryInfo> headings = new LinkedHashSet<>();
    if (preferences.targets().isEmpty()) {
      for (Path path : entries.stream().map(SelectedEntry::path).distinct().toList()) {
        writable(content, path).ifPresent(file -> headings.addAll(headings(file, 1, preferences)));
      }
    }
    int deepest =
        preferences.targets().stream()
            .mapToInt(target ->
                switch (target.scope()) {
                  case WORKSPACE -> target.maxLevel();
                })
            .max()
            .orElse(0);
    if (deepest > 0) {
      for (Path path : content.files().keySet()) {
        writable(content, path)
            .ifPresent(file -> headings.addAll(headings(file, deepest, preferences)));
      }
    }
    // The files may have been read again since the entries were, which makes other objects of them.
    Set<EntryInfo> moved = Collections.newSetFromMap(new IdentityHashMap<>());
    entries.forEach(entry -> moved.add(ClockChanges.now(content.index(), entry, entry).info()));
    List<Target> targets = new ArrayList<>();
    for (EntryInfo heading : headings) {
      if (!StructureChanges.isWithin(Optional.of(heading), moved)) {
        List<String> steps = new ArrayList<>();
        if (preferences.showPath() == ShownPath.FILE_AND_PATH) {
          steps.add(FileNames.of(content.roots(), heading.file().path()));
        }
        if (preferences.showPath() != ShownPath.TITLE) {
          steps.addAll(heading.outlinePath());
        }
        steps.add(heading.title());
        String name = String.join(CapturePlaces.STEP, steps);
        targets.add(new Target(heading, name, CapturePlaces.folded(name, separator)));
      }
    }
    return new RefileTargets(targets, separator);
  }

  private static List<EntryInfo> headings(
      FileOutline file, int maxLevel, RefilePreferences preferences) {
    return RefileHeadings.of(file, maxLevel, preferences.doneHeadings());
  }

  private static Optional<FileOutline> writable(WorkspaceContent content, Path path) {
    return Optional.ofNullable(content.files().get(path))
        .map(FileSnapshot::readOnlyReasons)
        .filter(List::isEmpty)
        .flatMap(_ -> content.outline(path));
  }

  public boolean isEmpty() {
    return targets.isEmpty();
  }

  /**
   * Returns the headings whose name has every word of a text, whatever its letter case and its
   * accents: first those that were chosen last, then the others in the order of the files.
   */
  public List<Target> matching(String text, Collection<CapturePlace> recent) {
    List<String> words = List.of(CapturePlaces.folded(text.strip(), separator).split("\\s+"));
    List<Target> found =
        targets.stream()
            .filter(target -> words.stream().allMatch(target.folded()::contains))
            .toList();
    if (recent.isEmpty()) {
      return found;
    }
    List<Target> ordered = new ArrayList<>();
    Set<CapturePlace> left = new HashSet<>(recent);
    for (CapturePlace place : recent) {
      found.stream()
          .filter(target -> left.contains(place) && target.place().equals(place))
          .forEach(ordered::add);
    }
    found.stream().filter(target -> !left.contains(target.place())).forEach(ordered::add);
    return ordered;
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "RefileTargets[" + targets.size() + "]";
  }
}
