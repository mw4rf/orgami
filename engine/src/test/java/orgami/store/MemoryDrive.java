package orgami.store;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

/**
 * Files in memory and the coordinator that writes them, for what is built on the store. It is in
 * the package of the store, whose drive in memory no program can reach.
 */
public final class MemoryDrive {
  /** The folder of the Org files, all directly in it. */
  public static final Path ORG = Path.of("/org").toAbsolutePath();

  private static final Path APPLICATION = Path.of("/app").toAbsolutePath();

  private final MemoryFileOps memory = new MemoryFileOps(() -> Instant.EPOCH);
  private final WriteCoordinator coordinator;

  /**
   * @param files texts by name
   */
  public MemoryDrive(Map<String, String> files, WorkspaceSettings settings, SyntaxResolver syntax) {
    memory.putDirectory(APPLICATION);
    memory.putDirectory(ORG);
    files.forEach(
        (name, text) -> memory.putFile(ORG.resolve(name), text.getBytes(StandardCharsets.UTF_8)));
    coordinator =
        new WriteCoordinator(
            new Workspace(memory, settings, syntax, Runnable::run),
            APPLICATION,
            new Retention(30, 200),
            WritePolicy.ALWAYS,
            Runnable::run,
            () -> Instant.EPOCH,
            InstanceLock.Processes.SYSTEM);
  }

  /** All is done by the thread that asks for it. */
  public WriteCoordinator coordinator() {
    return coordinator;
  }

  /** Every file of the folder, by its name. */
  public Map<String, String> texts() {
    Map<String, String> texts = new TreeMap<>();
    try {
      for (Path file : memory.list(ORG)) {
        texts.put(
            file.getFileName().toString(), new String(memory.read(file), StandardCharsets.UTF_8));
      }
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
    return texts;
  }
}
