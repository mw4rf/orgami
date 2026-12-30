package orgami.store;

import java.util.List;

/** The answer to the question what is in the trash. */
public sealed interface TrashList {
  /**
   * @param files files and folders, the last one put there first
   * @param unreadable how many places have something of which nobody can tell what it was: it stays
   *     where it is
   */
  record Found(List<TrashedFile> files, int unreadable) implements TrashList {
    public Found {
      files = List.copyOf(files);
    }
  }

  /** The trash cannot be looked at. */
  record Unavailable(Refusal reason) implements TrashList {}
}
