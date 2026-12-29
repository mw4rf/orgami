package orgami.engine.diagnostics;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.index.FileIndex;
import orgami.engine.index.IdHolder;
import orgami.engine.index.WorkspaceIndex;

/**
 * The diagnostics of a set of files. Immutable. What concerns one file is kept with it, so that
 * after a change only the files that changed are examined again.
 */
public final class WorkspaceDiagnostics {
  /** What was found in one file; the candidates depend on the other files. */
  private record Examined(
      FileIndex file, List<Diagnostic> found, Map<String, List<Diagnostic>> candidates) {
    private static Examined of(FileIndex file) {
      return new Examined(
          file, FileDiagnostics.of(file.outline()), UndeclaredKeywords.candidates(file.outline()));
    }
  }

  private final Map<Path, Examined> files;
  private final List<Diagnostic> all;

  private WorkspaceDiagnostics(WorkspaceIndex index, Map<Path, Examined> previous) {
    this.files = new HashMap<>();
    List<Diagnostic> found = new ArrayList<>();
    for (FileIndex file : index.files()) {
      Path path = file.outline().file().path();
      Examined known = previous.get(path);
      Examined examined = known != null && known.file() == file ? known : Examined.of(file);
      files.put(path, examined);
      found.addAll(examined.found());
    }
    Collection<List<Diagnostic>> words =
        UndeclaredKeywords.repeated(files.values().stream().map(Examined::candidates).toList())
            .values();
    words.forEach(found::addAll);
    for (List<IdHolder> holders : index.duplicateIds().values()) {
      for (IdHolder holder : holders) {
        found.add(new Diagnostic(Kind.DUPLICATE_ID, holder.file(), holder.span()));
      }
    }
    found.sort(
        Comparator.comparing((Diagnostic diagnostic) -> diagnostic.file().toString())
            .thenComparing(diagnostic -> diagnostic.span().start())
            .thenComparing(Diagnostic::kind));
    this.all = Collections.unmodifiableList(found);
  }

  public static WorkspaceDiagnostics of(WorkspaceIndex index) {
    return new WorkspaceDiagnostics(index, Map.of());
  }

  /** Returns the diagnostics of another state of the files, reading only those that changed. */
  public WorkspaceDiagnostics update(WorkspaceIndex index) {
    return new WorkspaceDiagnostics(index, files);
  }

  /** Returns every diagnostic, in the order of the paths, then of the text. */
  public List<Diagnostic> all() {
    return all;
  }
}
