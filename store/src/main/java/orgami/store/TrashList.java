package orgami.store;

import java.util.List;

/** The answer to the question what is in the trash. */
public sealed interface TrashList {
  /**
   * @param files the last one put there first
   */
  record Found(List<TrashedFile> files) implements TrashList {
    public Found {
      files = List.copyOf(files);
    }
  }

  /** The trash cannot be looked at. */
  record Unavailable(Refusal reason) implements TrashList {}
}
