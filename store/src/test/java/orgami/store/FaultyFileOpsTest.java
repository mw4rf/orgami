package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;

/** Without a fault, the wrapper is a {@link FileOps} like the others. */
class FaultyFileOpsTest extends FileOpsContract {
  private static final Path DIRECTORY = Path.of("/files").toAbsolutePath();
  private static final Path FILE = DIRECTORY.resolve("file");

  private final MemoryFileOps memory = new MemoryFileOps(() -> Instant.EPOCH);

  FaultyFileOpsTest() {
    memory.putDirectory(DIRECTORY);
  }

  @Override
  FileOps ops() {
    return new FaultyFileOps(memory, call -> Action.PASS);
  }

  @Override
  Path directory() {
    return DIRECTORY;
  }

  @Override
  void putLink(Path link, Path target) {
    memory.putLink(link, target);
  }

  @Test
  void failureHasNoneHalfOrAllOfTheEffect() throws FileOpsException {
    assertEquals("", appended(Action.FAIL_WITHOUT_EFFECT, FileOpsException.class));
    assertEquals("ab", appended(Action.FAIL_HALFWAY, FileOpsException.class));
    assertEquals("abcd", appended(Action.FAIL_AFTER_EFFECT, FileOpsException.class));
    assertEquals("", appended(Action.STOP_BEFORE, FaultyFileOps.Stopped.class));
    assertEquals("ab", appended(Action.STOP_HALFWAY, FaultyFileOps.Stopped.class));
  }

  private String appended(Action action, Class<? extends Throwable> thrown)
      throws FileOpsException {
    memory.putFile(FILE, new byte[0]);
    FaultyFileOps ops =
        new FaultyFileOps(memory, FaultyFileOps.when(call -> call.kind() == Kind.APPEND, action));
    byte[] bytes = "abcd".getBytes(StandardCharsets.UTF_8);

    Throwable error = assertThrows(thrown, () -> ops.append(FILE, bytes));

    assertFalse(String.valueOf(error.getMessage()).contains("abcd"));
    return new String(memory.read(FILE), StandardCharsets.UTF_8);
  }

  @Test
  void stoppedProgramDoesNothingMore() throws FileOpsException {
    memory.putFile(FILE, new byte[0]);
    FaultyFileOps ops =
        new FaultyFileOps(
            memory, FaultyFileOps.when(call -> call.index() == 0, Action.STOP_BEFORE));

    assertThrows(FaultyFileOps.Stopped.class, () -> ops.isWritable(FILE));
    assertThrows(FaultyFileOps.Stopped.class, () -> ops.delete(FILE));

    assertEquals(List.of(FILE), memory.list(DIRECTORY));
    assertEquals(List.of(new Call(0, Kind.IS_WRITABLE, List.of(FILE))), ops.calls());
  }

  @Test
  void failureStrikesEveryChosenCallAndOnlyThose() throws FileOpsException {
    Path other = DIRECTORY.resolve("other");
    memory.putFile(FILE, new byte[0]);
    memory.putFile(other, new byte[0]);
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            FaultyFileOps.when(call -> call.path().equals(FILE), Action.FAIL_WITHOUT_EFFECT));

    assertThrows(FileOpsException.class, () -> ops.read(FILE));
    assertThrows(FileOpsException.class, () -> ops.move(FILE, other));
    assertFalse(ops.isWritable(FILE));
    ops.read(other);

    assertEquals(new Call(1, Kind.MOVE, List.of(FILE, other)), ops.calls().get(1));
  }
}
