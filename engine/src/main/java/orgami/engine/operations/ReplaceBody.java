package orgami.engine.operations;

import java.util.Objects;
import java.util.Optional;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.Span;

/**
 * Gives a text of a file another content, as it was typed in an editor (plan/FIDELITY.md, F19).
 *
 * <p>The text of an entry starts after its headline, its planning line, its property drawer, and
 * the drawer of its log if that comes directly after them. Other drawers are a part of it. It is
 * whole lines, up to the next headline: blank lines at the end belong to it.
 *
 * @param extent what was edited
 * @param before the text that {@link #body} gave when it was opened; the operation refuses if the
 *     file has another one now
 * @param after the new text, with either line endings, which become those of the file. In a file
 *     with both kinds they stay as given. A missing newline at the end is added. An empty text
 *     leaves only the blank lines that were at the end of the old one; if there was nothing else,
 *     these go away too.
 */
public record ReplaceBody(Extent extent, String before, String after) implements Operation {
  /** What is edited as one text. */
  public enum Extent {
    /** The text of an entry, without its child entries. */
    SECTION,
    /** The text of an entry with its child entries. */
    SUBTREE,
    /** The text before the first headline, with the keyword lines and properties of the file. */
    BEFORE_FIRST_HEADLINE,
    /** The whole file, without its byte order mark. */
    WHOLE_FILE
  }

  /**
   * Why the new text cannot be saved.
   *
   * @param offset where, in {@link ReplaceBody#after}
   */
  public record Problem(Refusal reason, int offset) {}

  public ReplaceBody {
    Objects.requireNonNull(extent);
    Objects.requireNonNull(before);
    Objects.requireNonNull(after);
  }

  /**
   * Returns the text to edit. Its lines end with {@code \n}, except in a file with both kinds of
   * line endings, which it then has.
   *
   * @param entry its place in {@code allEntries}; not used before the first headline and for a file
   */
  public static String body(OrgFile file, int entry, Extent extent) {
    return BodyEdit.body(file, entry, extent);
  }

  /** Returns where {@link #body} is in the file, whose line endings the text has there. */
  public static Span span(OrgFile file, int entry, Extent extent) {
    return BodyEdit.span(file, entry, extent);
  }

  @Override
  public String name() {
    return "edit-body";
  }

  @Override
  public Reach reach() {
    return switch (extent) {
      case SECTION -> Reach.ENTRY;
      case SUBTREE -> Reach.SUBTREE;
      case BEFORE_FIRST_HEADLINE, WHOLE_FILE -> Reach.WHOLE_FILE;
    };
  }

  /**
   * A refusal gives the start of the text in the file; {@link #problem} says where in the new one.
   */
  @Override
  public Outcome plan(Situation situation) {
    return edit(situation).plan(before, after);
  }

  /** Returns what an editor shows when {@link #plan} refuses. */
  public Optional<Problem> problem(Situation situation) {
    return edit(situation).problem(before, after);
  }

  private BodyEdit edit(Situation situation) {
    int entry = reach() == Reach.WHOLE_FILE ? -1 : situation.target();
    return new BodyEdit(situation.file(), situation.preferences(), entry, extent);
  }

  /** Describes the sizes only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "ReplaceBody[extent="
        + extent
        + ", before="
        + before.length()
        + ", after="
        + after.length()
        + "]";
  }
}
