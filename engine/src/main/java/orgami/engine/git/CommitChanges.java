package orgami.engine.git;

import java.util.List;

/**
 * A commit and files that it changed. Of a merge these are the files that differ from each of its
 * parents: what the merge itself made, not what it brought.
 */
public record CommitChanges(Commit commit, List<Change> changes) {
  public CommitChanges {
    changes = List.copyOf(changes);
  }
}
