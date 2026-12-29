package orgami.engine.diagnostics;

import java.util.List;
import orgami.engine.diagnostics.Diagnostic.Kind;
import orgami.engine.settings.OrgFile;

/** The diagnostics that need one file only. */
public final class FileDiagnostics {
  private FileDiagnostics() {}

  /** Returns what there is to say about a file, kind by kind, each in text order. */
  public static List<Diagnostic> of(OrgFile file) {
    return file.settings().setupFiles().stream()
        .map(value -> new Diagnostic(Kind.SETUP_FILE_IGNORED, file.path(), value))
        .toList();
  }
}
