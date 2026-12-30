package orgami.store;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;

/**
 * A drive in memory whose calls fail as a test wants, for what is built on the store. It is in the
 * package of the store, whose drives no program can reach.
 */
public final class FaultyDrive {
  /** The folder of the Org files, all directly in it. */
  public static final Path ORG = Path.of("/org").toAbsolutePath();

  private static final Path APPLICATION = Path.of("/app").toAbsolutePath();
  private static final Instant START = Instant.parse("2026-01-02T03:04:05.678Z");

  /** How one call fails. */
  public enum Fault {
    WITHOUT_EFFECT(Action.FAIL_WITHOUT_EFFECT),
    HALFWAY(Action.FAIL_HALFWAY),
    AFTER_EFFECT(Action.FAIL_AFTER_EFFECT);

    private final Action action;

    Fault(Action action) {
      this.action = action;
    }

    private boolean isFor(Kind kind) {
      return switch (this) {
        case WITHOUT_EFFECT -> true;
        case HALFWAY -> kind == Kind.APPEND;
        case AFTER_EFFECT -> kind.mutates() || kind == Kind.FORCE || kind == Kind.FORCE_DIRECTORY;
      };
    }
  }

  /** What is wrong with a drive until it is healed. */
  public enum Trouble {
    /** Nothing more can be stored. What is there can be read, renamed and deleted. */
    FULL,
    READ_ONLY,
    NOTHING_IS_FLUSHED,
    GONE;

    private Action at(Kind kind) {
      boolean flushes = kind == Kind.FORCE || kind == Kind.FORCE_DIRECTORY;
      return switch (this) {
        case FULL ->
            switch (kind) {
              case APPEND -> Action.FAIL_HALFWAY;
              case CREATE, CREATE_DIRECTORY -> Action.FAIL_WITHOUT_EFFECT;
              default -> Action.PASS;
            };
        case READ_ONLY -> kind.mutates() ? Action.FAIL_WITHOUT_EFFECT : Action.PASS;
        case NOTHING_IS_FLUSHED -> flushes ? Action.FAIL_WITHOUT_EFFECT : Action.PASS;
        case GONE -> Action.FAIL_WITHOUT_EFFECT;
      };
    }
  }

  /** What a test does to the calls. */
  private interface Script {
    Action at(int index, Kind kind);
  }

  private final MemoryFileOps memory;
  private final FaultyFileOps ops;
  private Script script = (_, _) -> Action.PASS;
  private Consumer<Integer> before = _ -> {};

  /** Each one is another process, and those before have ended. */
  private final long process;

  private FaultyDrive(MemoryFileOps memory, long process) {
    this.memory = memory;
    this.process = process;
    this.ops =
        new FaultyFileOps(
            memory,
            call -> {
              before.accept(call.index());
              return script.at(call.index(), call.kind());
            });
  }

  /**
   * @param files texts by name
   */
  public static FaultyDrive of(Map<String, String> files) {
    // Each file has a time of its own, as on a real drive.
    long[] ticks = {0};
    InstantSource clock = () -> START.plusMillis(ticks[0]++);
    MemoryFileOps memory = new MemoryFileOps(clock);
    memory.putDirectory(APPLICATION);
    memory.putDirectory(ORG);
    files.forEach(
        (name, text) -> memory.putFile(ORG.resolve(name), text.getBytes(StandardCharsets.UTF_8)));
    return new FaultyDrive(memory, 1);
  }

  /** The drive as the next start would find it if the program ended now. */
  public FaultyDrive afterAStop() {
    return new FaultyDrive(memory.copy(), process + 1);
  }

  /** The same after a power cut: every state that it may leave. */
  public List<FaultyDrive> afterAPowerCut() {
    return memory.afterPowerLoss().stream()
        .map(left -> new FaultyDrive(left, process + 1))
        .toList();
  }

  // --- Faults ----------------------------------------------------------------

  /** How many calls were made. */
  public int calls() {
    return ops.calls().size();
  }

  /** The ways in which a call that was made can fail. */
  public List<Fault> faults(int call) {
    List<Fault> faults = new ArrayList<>();
    for (Fault fault : Fault.values()) {
      if (fault.isFor(ops.calls().get(call).kind())) {
        faults.add(fault);
      }
    }
    return faults;
  }

  /** Says what a call was, for the story of a failure. */
  public String describe(int call) {
    Call made = ops.calls().get(call);
    return call + " " + made.kind() + " " + made.path();
  }

  /** Has one call fail. */
  public void fail(int call, Fault fault) {
    script = (index, _) -> index == call ? fault.action : Action.PASS;
  }

  /** Has the replacing of a file fail, and leaves the file as it is. */
  public void keep(String name) {
    script = (index, _) -> isReplacing(index, name) ? Action.FAIL_WITHOUT_EFFECT : Action.PASS;
  }

  /** Does the same, and has a later call fail too. */
  public void keep(String name, int call, Fault fault) {
    script =
        (index, _) -> {
          if (index == call) {
            return fault.action;
          }
          return isReplacing(index, name) ? Action.FAIL_WITHOUT_EFFECT : Action.PASS;
        };
  }

  /** Has the folder of a file fail to be flushed once the file is replaced. */
  public void doNotFlush(String name) {
    script =
        (index, kind) ->
            kind == Kind.FORCE_DIRECTORY && index > 0 && isReplacing(index - 1, name)
                ? Action.FAIL_WITHOUT_EFFECT
                : Action.PASS;
  }

  private boolean isReplacing(int index, String name) {
    Call call = ops.calls().get(index);
    return call.kind() == Kind.MOVE && call.paths().getLast().equals(ORG.resolve(name));
  }

  /** Returns the first call from one on that puts a new content in the place of a file. */
  public int replacing(String name, int from) {
    int call = from;
    while (!isReplacing(call, name)) {
      call++;
    }
    return call;
  }

  /** Puts the drive in trouble from a call on. */
  public void trouble(int from, Trouble trouble) {
    script = (index, kind) -> index < from ? Action.PASS : trouble.at(kind);
  }

  /** Nothing fails any more. */
  public void heal() {
    script = (_, _) -> Action.PASS;
  }

  /** Runs something before each call, with its place. */
  public void beforeEachCall(Consumer<Integer> look) {
    before = look;
  }

  // --- The files -------------------------------------------------------------

  /** The Org files by name, without the files of a write that is under way. */
  public Map<String, String> texts() {
    Map<String, String> texts = new TreeMap<>();
    try {
      for (Path file : memory.list(ORG)) {
        if (!TempFileName.matches(file)) {
          texts.put(
              file.getFileName().toString(), new String(memory.read(file), StandardCharsets.UTF_8));
        }
      }
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
    return texts;
  }

  /** Whether a file of a write is left. */
  public boolean hasTemporaryFile() {
    try {
      return memory.list(ORG).stream().anyMatch(TempFileName::matches);
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  // --- The store -------------------------------------------------------------

  /** Opens the folder. All is done by the thread that asks for it. */
  public Workspace workspace(SyntaxResolver resolver) {
    return new Workspace(
        ops,
        new WorkspaceSettings(
            List.of(ORG), List.of("**/*.org"), List.of(), List.of("**/*.org_archive"), 1 << 20),
        resolver,
        Runnable::run);
  }

  public WriteCoordinator coordinator(Workspace workspace, WritePolicy policy) {
    Executor here = Runnable::run;
    Instant now = START.plusSeconds(60 * process);
    return new WriteCoordinator(
        workspace,
        APPLICATION,
        new Retention(30, 200),
        policy,
        here,
        () -> now,
        new InstanceLock.Processes() {
          @Override
          public InstanceLock.Owner self() {
            return new InstanceLock.Owner(process, Optional.of(START.minusSeconds(60)));
          }

          @Override
          public Optional<InstanceLock.Owner> find(long other) {
            return other == process ? Optional.of(self()) : Optional.empty();
          }
        });
  }
}
