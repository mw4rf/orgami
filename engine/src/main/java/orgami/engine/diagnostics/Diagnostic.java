package orgami.engine.diagnostics;

import java.nio.file.Path;
import orgami.orgcore.text.Span;

/**
 * Something worth knowing about a file. It never leads to a change of the file.
 *
 * @param span the text concerned
 */
public record Diagnostic(Kind kind, Path file, Span span) {
  /** What was found (plan/CONFIG.md §13). */
  public enum Kind {
    /**
     * A {@code #+SETUPFILE:} line. Emacs reads settings from the file it names and orgami does not,
     * so the two may disagree on this file.
     */
    SETUP_FILE_IGNORED
  }
}
