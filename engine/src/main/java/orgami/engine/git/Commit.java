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
 */
public record Commit(
    String id, List<String> parents, Instant instant, String author, String subject) {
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
