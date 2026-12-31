package orgami.engine.git;

import java.time.Instant;
import java.util.List;

/**
 * A commit, without its files.
 *
 * @param id the whole identifier
 * @param parents none for the first commit, two or more for a merge
 * @param instant when it was written (the date of the author, which a rebase keeps)
 * @param author the name only; text of the user
 * @param subject the first paragraph of the message on one line; text of the user
 * @param isMark whether it was made to mark a version in orgami: its message ends with {@link
 *     #MARK} among its trailers. Nothing tells who wrote that line, so a commit made by hand that
 *     has it is a mark too.
 */
public record Commit(
    String id,
    List<String> parents,
    Instant instant,
    String author,
    String subject,
    boolean isMark) {
  static final String MARK_KEY = "Marked-with";
  static final String MARK_VALUE = "orgami";

  /** The trailer of a version that is marked in orgami, a paragraph after the words of the user. */
  public static final String MARK = MARK_KEY + ": " + MARK_VALUE;

  public Commit {
    parents = List.copyOf(parents);
  }

  public boolean isMerge() {
    return parents.size() > 1;
  }

  /** Without the texts of the user. */
  @Override
  public String toString() {
    return "Commit[" + id + "]";
  }
}
