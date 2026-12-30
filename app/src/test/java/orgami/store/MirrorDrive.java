package orgami.store;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.InstantSource;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.stream.Stream;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;

/**
 * A copy in memory of the folders of a test, at the same paths, on which a whole session works:
 * calls fail and folders are on other volumes as a test wants. It is in the package of the store,
 * whose drives no program can reach. The folders on the disk stay as they were.
 */
public final class MirrorDrive {
  private static final Instant START = Instant.parse("2026-01-02T03:04:05.678Z");

  private final MemoryFileOps memory;
  private volatile FaultyFileOps.Script script = _ -> Action.PASS;
  private final FaultyFileOps ops;

  public MirrorDrive(Path... folders) throws IOException {
    long[] ticks = {0};
    InstantSource clock = () -> START.plusMillis(ticks[0]++);
    memory = new MemoryFileOps(clock);
    ops = new FaultyFileOps(memory, call -> script.at(call));
    for (Path folder : folders) {
      // On Windows, the temporary folder may be on another drive than the working directory.
      memory.putRoot(folder.getRoot());
      memory.putDirectory(folder);
      if (Files.exists(folder)) {
        try (Stream<Path> all = Files.walk(folder)) {
          for (Path path : all.toList()) {
            if (Files.isDirectory(path)) {
              memory.putDirectory(path);
            } else {
              memory.putFile(path, Files.readAllBytes(path));
            }
          }
        }
      }
    }
  }

  /** Writes a file as another program. */
  public void write(Path file, String text) {
    memory.putFile(file, text.getBytes(StandardCharsets.UTF_8));
  }

  /** Has what is below a folder be another volume. */
  public void putVolume(Path folder) {
    memory.putVolume(folder);
  }

  /** Has a file or a folder get no other name: what a command writes before stays. */
  public void refuseNames() {
    script =
        call ->
            call.kind() == Kind.RENAME || call.kind() == Kind.LINK
                ? Action.FAIL_WITHOUT_EFFECT
                : Action.PASS;
  }

  /** Has files stay where they are. */
  public void refuseRemoving(Path... files) {
    List<Path> kept = List.of(files);
    script =
        call ->
            call.kind() == Kind.DELETE && kept.contains(call.path())
                ? Action.FAIL_WITHOUT_EFFECT
                : Action.PASS;
  }

  /** Has another program write a file just after orgami has replaced it, before it looks again. */
  public void overwriteOnceReplaced(Path file, String text) {
    boolean[] replaced = {false};
    script =
        call -> {
          if (replaced[0]) {
            heal();
            write(file, text);
          } else {
            replaced[0] = call.kind() == Kind.MOVE && call.paths().contains(file);
          }
          return Action.PASS;
        };
  }

  /** Has nothing be made in a folder. */
  public void refuseCreating(Path folder) {
    script =
        call ->
            (call.kind() == Kind.CREATE || call.kind() == Kind.CREATE_DIRECTORY)
                    && call.path().startsWith(folder)
                ? Action.FAIL_WITHOUT_EFFECT
                : Action.PASS;
  }

  /** Nothing fails any more. */
  public void heal() {
    script = _ -> Action.PASS;
  }

  public Workspace open(WorkspaceSettings settings, SyntaxResolver resolver, Executor executor) {
    return new Workspace(ops, settings, resolver, executor);
  }

  /** Every file and folder below a folder, with its text, by its path with slashes. */
  public Map<String, String> tree(Path folder) {
    Map<String, String> tree = new TreeMap<>();
    try {
      add(folder, folder, tree);
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
    return tree;
  }

  private void add(Path top, Path path, Map<String, String> tree) throws FileOpsException {
    String name = top.relativize(path).toString().replace('\\', '/');
    if (memory.stat(path).type() == FileStat.Type.DIRECTORY) {
      tree.put(name, "");
      for (Path one : memory.list(path)) {
        add(top, one, tree);
      }
    } else {
      tree.put(name, new String(memory.read(path), StandardCharsets.UTF_8));
    }
  }
}
