package orgami.engine.git;

import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * How the working tree and its branch are at a moment.
 *
 * @param head the commit checked out; empty before the first one
 * @param branch empty if a commit is checked out instead of a branch
 * @param upstream the short name of the branch followed, {@code origin/main} for example
 * @param toSend how many commits the branch followed does not have; empty if there is none, or it
 *     was never received
 * @param toReceive how many commits of the branch followed, as last received, are not here; empty
 *     as {@code toSend} is
 * @param unfinished whether a merge, a rebase or the like waits for its end
 * @param files the files asked about that differ from the last commit, by the path they were asked
 *     with
 */
public record RepositoryState(
    Optional<String> head,
    Optional<String> branch,
    Optional<String> upstream,
    OptionalInt toSend,
    OptionalInt toReceive,
    boolean unfinished,
    Map<Path, Uncommitted> files) {
  public RepositoryState {
    files = Map.copyOf(files);
  }

  /** Without the names of the branches and of the files. */
  @Override
  public String toString() {
    return "RepositoryState[" + files.size() + " files]";
  }
}
