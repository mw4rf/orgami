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
    SETUP_FILE_IGNORED,

    /**
     * A word that looks like a task keyword and is none in its file. It stays title text (DEC-009).
     */
    PROBABLE_KEYWORD,

    /** The value of a property that does not match its type. It stays text, as written. */
    INVALID_PROPERTY,

    /**
     * The {@code :ID:} of an entry or a file that another one has too; each of them is reported.
     */
    DUPLICATE_ID,

    /** A tag of a headline that neither the preferences nor the file declare. */
    UNKNOWN_TAG
  }
}
