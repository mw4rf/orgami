package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.InstanceLock.Acquired;
import orgami.store.InstanceLock.Acquired.Held;
import orgami.store.InstanceLock.Acquired.Taken;
import orgami.store.InstanceLock.Owner;

class InstanceLockTest {
  private static final Path APPLICATION = Path.of("/app");
  private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");

  private final Map<Long, Instant> running = new HashMap<>();
  private Instant now = WriteSequence.CLOCK.instant();
  private final MemoryFileOps memory = new MemoryFileOps(() -> now);

  InstanceLockTest() {
    memory.putDirectory(APPLICATION);
  }

  private Acquired acquire(FileOps ops, long pid) throws FileOpsException {
    running.putIfAbsent(pid, START.plusSeconds(100 * pid));
    return InstanceLock.acquire(
        ops,
        APPLICATION,
        () -> now,
        new InstanceLock.Processes() {
          @Override
          public Owner self() {
            return new Owner(pid, Optional.of(running.get(pid)));
          }

          @Override
          public Optional<Owner> find(long other) {
            return Optional.ofNullable(running.get(other))
                .map(start -> new Owner(other, Optional.of(start)));
          }
        });
  }

  private Acquired acquire(long pid) throws FileOpsException {
    return acquire(memory, pid);
  }

  @Test
  void secondInstanceWaitsForTheFirstToEnd() throws FileOpsException {
    Taken first = assertInstanceOf(Taken.class, acquire(1));
    assertEquals(new Held(OptionalLong.of(1)), acquire(2));
    assertEquals(new Held(OptionalLong.of(1)), acquire(1), "nor twice in one process");
    assertEquals(1, memory.list(APPLICATION).size());

    first.lock().release();
    first.lock().release();
    assertEquals(List.of(), memory.list(APPLICATION));
    assertInstanceOf(Taken.class, acquire(2));
  }

  @Test
  void lockOfAProcessThatEndedOrWhoseNumberIsReusedIsStale() throws FileOpsException {
    acquire(1);
    running.remove(1L);
    assertInstanceOf(Taken.class, acquire(2));
    assertEquals(1, memory.list(APPLICATION).size(), "the stale one is removed");

    running.put(2L, START.plusSeconds(10_000));
    assertInstanceOf(Taken.class, acquire(3));
  }

  @Test
  void lockCutShortIsHeldForAMoment() throws FileOpsException {
    for (String content : List.of("", "12", "12 34", "x y\n")) {
      memory.putFile(APPLICATION.resolve("instance-0000000007.lock"), WriteSequence.bytes(content));
      assertEquals(new Held(OptionalLong.empty()), acquire(1));
      now = now.plus(InstanceLock.GRACE).plusMillis(1);
      Taken taken = assertInstanceOf(Taken.class, acquire(1));
      assertEquals(
          List.of(APPLICATION.resolve("instance-0000000008.lock")), memory.list(APPLICATION));
      taken.lock().release();
    }
  }

  /** Two instances find the same stale lock: whatever the interleaving, one at most gets in. */
  @Test
  void neverTwoInstancesWhateverTheInterleaving() throws FileOpsException {
    int calls = 30;
    int both = 0;
    for (int at = 0; at < calls; at++) {
      for (boolean stale : new boolean[] {false, true}) {
        MemoryFileOps drive = new MemoryFileOps(() -> now);
        drive.putDirectory(APPLICATION);
        if (stale) {
          drive.putFile(
              APPLICATION.resolve("instance-0000000001.lock"), WriteSequence.bytes("999 1\n"));
        }
        int index = at;
        Acquired[] second = new Acquired[1];
        FaultyFileOps ops =
            new FaultyFileOps(
                drive,
                call -> {
                  if (call.index() == index) {
                    try {
                      second[0] = acquire(drive, 2);
                    } catch (FileOpsException e) {
                      throw new AssertionError(e);
                    }
                  }
                  return Action.PASS;
                });
        Acquired first = acquire(ops, 1);
        if (second[0] != null) {
          both++;
          assertTrue(!(first instanceof Taken && second[0] instanceof Taken), "two at call " + at);
        }
      }
    }
    assertTrue(both > 8, "interleaved: " + both);
  }

  @Test
  void failureHoldsNoLock() throws FileOpsException {
    for (Kind kind : List.of(Kind.CREATE, Kind.APPEND, Kind.FORCE)) {
      FaultyFileOps ops =
          new FaultyFileOps(
              memory, FaultyFileOps.when(call -> call.kind() == kind, Action.FAIL_WITHOUT_EFFECT));
      assertThrows(FileOpsException.class, () -> acquire(ops, 1));
      assertEquals(List.of(), memory.list(APPLICATION));
    }
  }

  @Test
  void realProcessIsRecognised(@TempDir Path directory) throws FileOpsException {
    FileOps ops = new RealFileOps();
    InstanceLock.Processes system = InstanceLock.Processes.SYSTEM;
    Taken taken =
        assertInstanceOf(Taken.class, InstanceLock.acquire(ops, directory, Instant::now, system));
    assertEquals(
        new Held(OptionalLong.of(ProcessHandle.current().pid())),
        InstanceLock.acquire(ops, directory, Instant::now, system));
    taken.lock().release();
    assertEquals(List.of(), ops.list(directory));
  }
}
