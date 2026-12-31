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

    /**
     * A tag of a headline or of {@code #+FILETAGS:} that neither the preferences nor the file
     * declare.
     */
    UNKNOWN_TAG("unknown-tag"),

    /**
     * A line of a body in the form of a planning line. It is text: its dates are plain timestamps
     * (plan/ORG-FORMAT.md §3).
     */
    PLANNING_IN_BODY("planning-in-body"),

    /**
     * Dates of a planning line that the agenda of Emacs does not show, because their word, or the
     * first word of the line, is not in capitals. The commands of Org do read them (oracle {@code
     * agenda/letter-case.org}).
     */
    PLANNING_LETTER_CASE("planning-letter-case"),

    /**
     * A priority cookie whose letter is not a capital. The agenda of Emacs sorts the entry as if it
     * had none; for the commands of Org it is a priority below every capital letter.
     */
    PRIORITY_LETTER_CASE("priority-letter-case"),

    /** A day name in a timestamp that is not the one of the date in the language in use. */
    DAY_NAME_MISMATCH("day-name-mismatch"),

    /**
     * An expression of the Emacs diary, {@code %%(…)}, that is not one of those that orgami reads,
     * where the agenda of Emacs would evaluate it. Its days are not shown.
     */
    DIARY_EXPRESSION("diary-expression"),

    /**
     * An open entry with {@code STYLE} {@code habit} that Org refuses as a habit: it has no
     * scheduled date with a repeater of one day at least, or its limit is not longer than its
     * repeater (oracle {@code agenda/habits-refused.org.habits}). It is listed as any other entry.
     */
    UNREADABLE_HABIT("unreadable-habit"),

    /**
     * A regular expression among the tags of a group, {@code [ group : {p_.+} ]}. A search for the
     * group finds the tags that it matches in Emacs, and not here (oracle {@code
     * groups/expressions.org}).
     */
    TAG_EXPRESSION("tag-expression"),

    /**
     * The tag of a group that contains itself, directly or through other groups. It stands for
     * itself alone; in Emacs it finds all of them (oracle {@code groups/itself.org}).
     */
    GROUP_CONTAINS_ITSELF("group-contains-itself");

    private final String name;

    Kind(String name) {
      this.name = name;
    }

    /** Returns the name that the preferences and the documentation give it; it never changes. */
    public String word() {
      return name;
    }

    /** Returns the key of the text that explains it to the user. */
    public String key() {
      return "diagnostic." + name;
    }
  }
}
