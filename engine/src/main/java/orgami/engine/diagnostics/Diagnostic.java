package orgami.engine.diagnostics;

import java.nio.file.Path;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.text.TextPosition;

/**
 * Something worth knowing about a file. It never leads to a change of the file, and has nothing of
 * its content: only where to look.
 *
 * @param span the text concerned
 * @param start the place of the first character; lines and columns are counted from 0
 * @param end the place after the last character
 */
public record Diagnostic(Kind kind, Path file, Span span, TextPosition start, TextPosition end) {
  /** Returns the diagnostic on a part of a file. */
  public static Diagnostic at(Kind kind, OrgFile file, Span span) {
    SourceText source = file.document().source();
    return new Diagnostic(
        kind, file.path(), span, source.positionAt(span.start()), source.positionAt(span.end()));
  }

  /** What was found (plan/CONFIG.md §13). */
  public enum Kind {
    /**
     * A {@code #+SETUPFILE:} line. Emacs reads settings from the file it names and orgami does not,
     * so the two may disagree on this file.
     */
    SETUP_FILE_IGNORED("setup-file-ignored"),

    /**
     * A word that looks like a task keyword and is none in its file. It stays title text (DEC-009).
     */
    PROBABLE_KEYWORD("probable-keyword"),

    /** The value of a property that does not match its type. It stays text, as written. */
    INVALID_PROPERTY("invalid-property"),

    /**
     * The {@code :ID:} of an entry or a file that another one has too; each of them is reported.
     */
    DUPLICATE_ID("duplicate-id"),

    /** A tag of a headline that neither the preferences nor the file declare. */
    UNKNOWN_TAG("unknown-tag"),

    /**
     * A line of a body in the form of a planning line. It is text: its dates are plain timestamps
     * (plan/ORG-FORMAT.md §3).
     */
    PLANNING_IN_BODY("planning-in-body"),

    /** A day name in a timestamp that is not the one of the date in the language in use. */
    DAY_NAME_MISMATCH("day-name-mismatch");

    private final String name;

    Kind(String name) {
      this.name = name;
    }

    /** Returns the key of the text that explains it to the user. */
    public String key() {
      return "diagnostic." + name;
    }
  }
}
