package orgami.engine.diagnostics;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.index.FileIndex;
import orgami.engine.index.IdHolder;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.preferences.Preferences;
import orgami.engine.query.TagGroups;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.Span;

/**
 * The diagnostics of a set of files, without the kinds that the preferences turn off. Immutable.
 * What concerns one file is kept with it, so that after a change only the files that changed are
 * examined again.
 */
public final class WorkspaceDiagnostics {
  /** What was found in one file; the candidates depend on the other files. */
  private record Examined(
      FileIndex file, List<Diagnostic> found, Map<String, List<Diagnostic>> candidates) {
    private static Examined of(FileIndex file, Preferences preferences) {
      return new Examined(
          file,
          FileDiagnostics.of(file.outline(), preferences),
          UndeclaredKeywords.candidates(file.outline(), preferences.diagnostics().notKeywords()));
    }
  }

  private final Preferences preferences;
  private final Map<Path, Examined> files;
  private final List<Diagnostic> all;

  private WorkspaceDiagnostics(
      WorkspaceIndex index, Preferences preferences, Map<Path, Examined> previous) {
    this.preferences = preferences;
    this.files = new HashMap<>();
    List<Diagnostic> found = new ArrayList<>();
    for (FileIndex file : index.files()) {
      Path path = file.outline().file().path();
      Examined known = previous.get(path);
      Examined examined =
          known != null && known.file() == file ? known : Examined.of(file, preferences);
      files.put(path, examined);
      found.addAll(examined.found());
    }
    Collection<List<Diagnostic>> words =
        UndeclaredKeywords.repeated(files.values().stream().map(Examined::candidates).toList())
            .values();
    words.forEach(found::addAll);
    for (IdHolder holder : index.duplicateIds()) {
      OrgFile file = files.get(holder.file()).file().outline().file();
      found.add(Diagnostic.at(Kind.DUPLICATE_ID, file, holder.span()));
    }
    // What one file says of a group adds to what the others do.
    Set<String> endless =
        TagGroups.of(index.files().stream().map(FileIndex::outline).toList(), preferences)
            .endless();
    if (!endless.isEmpty()) {
      for (FileIndex examined : index.files()) {
        OrgFile file = examined.outline().file();
        for (Span parent : new TagLineWords(file).parents(endless)) {
          found.add(Diagnostic.at(Kind.GROUP_CONTAINS_ITSELF, file, parent));
        }
      }
    }
    // None of them is wanted, whatever found it and wherever it would be shown or counted.
    List<String> off = preferences.diagnostics().off();
    found.removeIf(diagnostic -> off.contains(diagnostic.kind().word()));
    found.sort(
        Comparator.comparing((Diagnostic diagnostic) -> diagnostic.file().toString())
            .thenComparing(diagnostic -> diagnostic.span().start())
            .thenComparing(Diagnostic::kind));
    this.all = Collections.unmodifiableList(found);
  }

  /**
   * @param preferences those under which the files were indexed
   */
  public static WorkspaceDiagnostics of(WorkspaceIndex index, Preferences preferences) {
    return new WorkspaceDiagnostics(index, preferences, Map.of());
  }

  /**
   * Returns the diagnostics of another state of the files under the same preferences, reading only
   * those that changed.
   */
  public WorkspaceDiagnostics update(WorkspaceIndex index) {
    return new WorkspaceDiagnostics(index, preferences, files);
  }

  /** Returns every diagnostic, in the order of the paths, then of the text. */
  public List<Diagnostic> all() {
    return all;
  }
}
