package orgami.store;

import java.nio.file.Path;

/**
 * Has the file that takes the place of another one keep the time at which that one was made, which
 * its user goes by. Nothing else depends on it: what fails here changes nothing and is told
 * nowhere, and the new file then has the time at which it was made itself.
 */
final class CreationTime {
  private CreationTime() {}

  /**
   * Hands the creation time on. Before the new file takes the name of the other: once it has it,
   * the file is the user's and nothing more is done to it.
   */
  static void keep(FileOps ops, Path replaced, Path temp) {
    try {
      ops.setCreated(temp, ops.created(replaced));
    } catch (FileOpsException e) {
      // Not all systems and volumes let it be set. The write goes on.
    }
  }
}
