package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.FileLoader.LoadResult;

/**
 * SAFETY S7: another program changes the file before every single call of a write, from its reading
 * to its reading back, and after the last one. Its change must be there in the end, alone or with
 * ours on top of it, except in the window that the tests state exactly.
 */
class ExternalChangeTest {
  private static final String BASE = "* Base\nbody\n";
  private static final String OURS = "* Ours\n";
  private static final String THEIRS = "* Theirs\nanother body\n";

  /** As long as {@link #BASE}. */
  private static final String SAME_SIZE = "* Same\nsize\n";

  private static final Set<PosixFilePermission> MODE = PosixFilePermissions.fromString("rw-r--r--");

  /** The end of the calls before the move: those of the recheck, which nothing separates. */
  private static final List<Kind> LAST_LOOK =
      List.of(Kind.REAL_PATH, Kind.STAT, Kind.READ, Kind.REAL_PATH, Kind.STAT);

  /**
   * The calls of a write that nothing disturbs, from the reading of the file to the journal, by the
   * coordinator itself. {@link WriteCoordinatorTest} states them one by one.
   */
  private static final List<Call> CALLS = undisturbed();

  private static final int MOVE =
      IntStream.range(0, CALLS.size())
          .filter(i ->
              CALLS.get(i).kind() == Kind.MOVE
                  && CALLS.get(i).path().startsWith(new MemoryWorld().root()))
          .findFirst()
          .orElseThrow();
  private static final int RECHECK = MOVE - LAST_LOOK.size();
  private static final int RECHECK_READ = RECHECK + 2;

  private static List<Call> undisturbed() {
    try {
      MemoryWorld world = scene(new MemoryWorld());
      FaultyFileOps ops = new FaultyFileOps(world.ops(), call -> Action.PASS);
      WriteCoordinator coordinator = coordinator(ops, world);
      int start = ops.calls().size();
      assertEquals(End.REPLACED, write(coordinator, world.file()));
      return ops.calls().subList(start, ops.calls().size());
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  /** A file system where another program can do what {@link FileOps} cannot. */
  private interface World {
    FileOps ops();

    /** The only root of the workspace; holds the files below. */
    Path root();

    default Path application() {
      return root().resolveSibling(root().getFileName() + "-app");
    }

    void rewriteInPlace(Path file, String content) throws FileOpsException;

    void putNewFile(Path file, String content) throws FileOpsException;

    void putLink(Path link, Path target) throws FileOpsException;

    void setModified(Path file, Instant modified) throws FileOpsException;

    default void changePermissions(Path file) throws FileOpsException {
      ops().setPermissions(file, PosixFilePermissions.fromString("rw-------"));
    }

    default Path file() {
      return root().resolve("notes.org");
    }

    default Path other() {
      return root().resolve("other.org");
    }

    /** A link to {@link #file}. */
    default Path link() {
      return root().resolve("link.org");
    }

    default void rename(Path from, Path to) throws FileOpsException {
      ops().move(from, to);
    }
  }

  private static <W extends World> W scene(W world) throws FileOpsException {
    world.putNewFile(world.file(), BASE);
    world.putNewFile(world.other(), "* Other\n");
    world.putLink(world.link(), world.file());
    return world;
  }

  private static final class MemoryWorld implements World {
    private Instant now = Instant.parse("2026-01-02T03:04:05Z");
    private final MemoryFileOps memory = new MemoryFileOps(() -> now = now.plusMillis(1));

    MemoryWorld() {
      memory.putDirectory(root());
    }

    @Override
    public FileOps ops() {
      return memory;
    }

    @Override
    public Path root() {
      return Path.of("/org").toAbsolutePath();
    }

    @Override
    public void rewriteInPlace(Path file, String content) throws FileOpsException {
      memory.rewriteFile(file, bytes(content));
    }

    @Override
    public void putNewFile(Path file, String content) {
      memory.putFile(file, bytes(content));
    }

    @Override
    public void putLink(Path link, Path target) {
      memory.putLink(link, target);
    }

    @Override
    public void setModified(Path file, Instant modified) throws FileOpsException {
      memory.setModified(file, modified);
    }
  }

  private record RealWorld(Path root) implements World {
    private interface Body {
      void run() throws IOException;
    }

    private static void call(Body body) {
      try {
        body.run();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    @Override
    public FileOps ops() {
      return new RealFileOps();
    }

    @Override
    public void rewriteInPlace(Path file, String content) {
      call(() -> Files.writeString(file, content));
    }

    @Override
    public void putNewFile(Path file, String content) {
      call(() -> {
        Path created = Files.writeString(root.resolve("new"), content);
        if (Systems.POSIX) {
          Files.setPosixFilePermissions(created, MODE);
        }
        Files.move(
            created, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      });
    }

    @Override
    public void putLink(Path link, Path target) {
      call(() -> {
        Files.deleteIfExists(link);
        Systems.link(link, target);
      });
    }

    /** On Windows, the attribute "read-only" is all there is of them. */
    @Override
    public void changePermissions(Path file) {
      call(() -> Systems.protect(file, !Systems.POSIX));
    }

    @Override
    public void setModified(Path file, Instant modified) {
      call(() -> Files.setLastModifiedTime(file, FileTime.from(modified)));
    }
  }

  /** What another program does at one moment. */
  private enum Script {
    REWRITE_IN_PLACE {
      @Override
      void play(World world) throws FileOpsException {
        world.rewriteInPlace(world.file(), THEIRS);
      }
    },
    /** What a save in place leaves for a moment. */
    EMPTY_IN_PLACE {
      @Override
      void play(World world) throws FileOpsException {
        world.rewriteInPlace(world.file(), "");
      }
    },
    RENAME_OVER {
      @Override
      void play(World world) throws FileOpsException {
        world.putNewFile(world.file(), THEIRS);
      }
    },
    /** The first save of an Emacs session: the file becomes the backup, a new one is written. */
    EMACS_FIRST_SAVE {
      @Override
      void play(World world) throws FileOpsException {
        MOVE_AWAY.play(world);
        world.putNewFile(world.file(), THEIRS);
      }
    },
    /** The middle of the same. */
    MOVE_AWAY {
      @Override
      void play(World world) throws FileOpsException {
        world.rename(world.file(), world.root().resolve("notes.org~"));
      }
    },
    DELETE {
      @Override
      void play(World world) throws FileOpsException {
        world.ops().delete(world.file());
      }
    },
    DELETE_AND_RECREATE {
      @Override
      void play(World world) throws FileOpsException {
        world.ops().delete(world.file());
        world.putNewFile(world.file(), THEIRS);
      }
    },
    CHANGE_PERMISSIONS {
      @Override
      void play(World world) throws FileOpsException {
        world.changePermissions(world.file());
      }
    },
    REPLACE_BY_LINK {
      @Override
      void play(World world) throws FileOpsException {
        world.ops().delete(world.file());
        world.putLink(world.file(), world.other());
      }
    },
    /** Another file, whose size and time are those of the old one, as some copies make. */
    NEW_FILE_SAME_SIZE_AND_TIME {
      @Override
      void play(World world) throws FileOpsException {
        Instant modified = world.ops().stat(world.file()).modified();
        world.putNewFile(world.file(), SAME_SIZE);
        world.setModified(world.file(), modified);
      }
    },
    /** The only one that the description of the file does not show. */
    IN_PLACE_SAME_SIZE_AND_TIME {
      @Override
      void play(World world) throws FileOpsException {
        Instant modified = world.ops().stat(world.file()).modified();
        world.rewriteInPlace(world.file(), SAME_SIZE);
        world.setModified(world.file(), modified);
      }
    };

    abstract void play(World world) throws FileOpsException;

    /** The calls just before which a change of this kind is lost. */
    Set<Integer> window() {
      return this == IN_PLACE_SAME_SIZE_AND_TIME
          ? Set.of(RECHECK_READ + 1, RECHECK_READ + 2, MOVE)
          : Set.of(MOVE);
    }
  }

  /** How our write ended. */
  private enum End {
    REFUSED,
    STOPPED_BY_RECHECK,
    REPLACED,
    NOT_CONFIRMED
  }

  private static WriteCoordinator coordinator(FileOps ops, World world) {
    Workspace workspace =
        new Workspace(ops, settings(world), SyntaxResolver.DEFAULTS, Runnable::run);
    WriteCoordinator coordinator =
        new WriteCoordinator(
            workspace,
            world.application(),
            Desk.RETENTION,
            WritePolicy.ALWAYS,
            Runnable::run,
            Instant::now,
            new Desk.Session(1));
    assertEquals(Optional.empty(), coordinator.started().join().obstacle());
    return coordinator;
  }

  private static End write(WriteCoordinator coordinator, Path path) {
    WriteResult result =
        coordinator.submit(WriteRequest.wholeFile("add", path, Desk.entry(OURS))).join();
    return switch (result) {
      case WriteResult.Refused refused -> End.REFUSED;
      case WriteResult.ChangedOnDisk changed -> End.STOPPED_BY_RECHECK;
      case WriteResult.Written written -> End.REPLACED;
      case WriteResult.ReplacedNotConfirmed open -> End.NOT_CONFIRMED;
      default -> throw new AssertionError(result);
    };
  }

  private static WorkspaceSettings settings(World world) {
    return new WorkspaceSettings(
        List.of(world.root()), List.of("**/*.org"), List.of(), List.of(), 1000);
  }

  /** What another program sees under a name: a link and where it leads, a content, permissions. */
  private record View(Optional<Path> real, String content, Set<PosixFilePermission> permissions) {
    static View of(World world, Path path) throws FileOpsException {
      try {
        Path real = world.ops().realPath(path);
        return new View(
            Optional.of(real), text(world.ops(), real), world.ops().stat(real).permissions());
      } catch (FileOpsException e) {
        assertEquals(FileOpsException.Kind.NOT_FOUND, e.kind());
        return new View(Optional.empty(), "", Set.of());
      }
    }

    /** Whether nothing of an earlier view is lost: it is still there, or with ours added. */
    boolean keeps(View theirs) {
      return equals(theirs)
          || (theirs.real.isPresent()
              && equals(new View(theirs.real, theirs.content + OURS, theirs.permissions)));
    }
  }

  private record Outcome(End end, View theirs, View last) {
    boolean lost() {
      return !last.keeps(theirs);
    }
  }

  private interface Deed {
    void play(World world) throws FileOpsException;
  }

  /** Writes while another program acts just before a call, or after the last one. */
  private static Outcome run(World world, Path path, Deed deed, int moment)
      throws FileOpsException {
    View[] theirs = new View[1];
    int[] start = {Integer.MAX_VALUE};
    FaultyFileOps ops =
        new FaultyFileOps(
            world.ops(),
            call -> {
              if (call.index() - start[0] == moment) {
                theirs[0] = act(world, path, deed);
              }
              return Action.PASS;
            });
    WriteCoordinator coordinator = coordinator(ops, world);
    start[0] = ops.calls().size();
    End end = write(coordinator, path);
    if (theirs[0] == null) {
      theirs[0] = act(world, path, deed);
    }
    assertTrue(
        world.ops().list(world.root()).stream().noneMatch(TempFileName::matches),
        "a temp file is left");
    return new Outcome(end, theirs[0], View.of(world, path));
  }

  private static View act(World world, Path path, Deed deed) {
    try {
      deed.play(world);
      return View.of(world, path);
    } catch (FileOpsException e) {
      throw new AssertionError(e);
    }
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static String text(FileOps ops, Path file) throws FileOpsException {
    return new String(ops.read(file), StandardCharsets.UTF_8);
  }

  // In memory: every moment.

  @Test
  void nothingComesBetweenTheRecheckAndTheMove() {
    assertEquals(LAST_LOOK, CALLS.subList(RECHECK, MOVE).stream().map(Call::kind).toList());
    assertEquals(
        List.of(Kind.FORCE, Kind.STAT, Kind.SET_CREATED),
        CALLS.subList(RECHECK - 3, RECHECK).stream().map(Call::kind).toList());
  }

  @ParameterizedTest
  @EnumSource
  void changeIsLostInTheWindowOnly(Script script) throws FileOpsException {
    Set<Integer> lost = new TreeSet<>();
    for (int moment = 0; moment <= CALLS.size(); moment++) {
      MemoryWorld world = scene(new MemoryWorld());
      Outcome outcome = run(world, world.file(), script::play, moment);
      if (outcome.lost()) {
        lost.add(moment);
        // What was read is what the backup holds: the change is not in it.
        assertEquals(End.REPLACED, outcome.end());
        assertEquals(BASE + OURS, outcome.last().content());
      }
      if (moment >= RECHECK && moment <= RECHECK_READ) {
        assertEquals(End.STOPPED_BY_RECHECK, outcome.end(), script + " before call " + moment);
      }
    }
    assertEquals(script.window(), lost);
  }

  @Test
  void linkSentElsewhereIsLostNowhere() throws FileOpsException {
    for (int moment = 0; moment <= CALLS.size(); moment++) {
      MemoryWorld world = scene(new MemoryWorld());
      Outcome outcome = run(world, world.link(), w -> w.putLink(w.link(), w.other()), moment);

      assertTrue(!outcome.lost(), "before call " + moment);
      // Our change goes to the file it was computed from, or nowhere.
      assertTrue(
          Set.of(BASE, BASE + OURS).contains(text(world.ops(), world.file())),
          "before call " + moment);
    }
  }

  @Test
  void linkSentElsewhereAndBackDoesNotMisleadTheRecheck() throws FileOpsException {
    MemoryWorld world = scene(new MemoryWorld());
    FileSnapshot base =
        ((LoadResult.Loaded)
                new FileLoader(world.ops(), settings(world), SyntaxResolver.DEFAULTS)
                    .load(world.link(), Optional.empty()))
            .snapshot();

    assertEquals(Recheck.Result.UNCHANGED, Recheck.of(world.ops(), base, world.file()));
    assertEquals(Recheck.Result.CHANGED, Recheck.of(world.ops(), base, world.other()));
  }

  @Test
  void recheckTellsWhyAndNeverAllowsInDoubt() throws FileOpsException {
    MemoryWorld world = scene(new MemoryWorld());
    FileLoader loader = new FileLoader(world.ops(), settings(world), SyntaxResolver.DEFAULTS);
    FileSnapshot base =
        ((LoadResult.Loaded) loader.load(world.file(), Optional.empty())).snapshot();

    for (int failing = 0; failing < 5; failing++) {
      int index = failing;
      FaultyFileOps ops =
          new FaultyFileOps(
              world.ops(),
              FaultyFileOps.when(call -> call.index() == index, Action.FAIL_WITHOUT_EFFECT));
      assertEquals(Recheck.Result.UNKNOWN, Recheck.of(ops, base, world.file()));
    }
    assertEquals(
        Recheck.Result.CHANGED,
        Recheck.of(world.ops(), loader.unreadable(world.file(), "test"), world.file()));
    world.ops().delete(world.file());
    assertEquals(Recheck.Result.GONE, Recheck.of(world.ops(), base, world.file()));
  }

  /** Even when the content and the description are the right ones. */
  @Test
  void recheckComparesTheFileToReplaceAndTheOneThatWasRead() throws FileOpsException {
    MemoryWorld world = scene(new MemoryWorld());
    FileSnapshot base =
        ((LoadResult.Loaded)
                new FileLoader(world.ops(), settings(world), SyntaxResolver.DEFAULTS)
                    .load(world.file(), Optional.empty()))
            .snapshot();
    world.putNewFile(world.other(), BASE);
    assertEquals(Recheck.Result.CHANGED, Recheck.of(world.ops(), base, world.other()));

    FileSnapshot elsewhere =
        new FileSnapshot(
            base.path(), Optional.of(world.other()), base.stat(), base.content(), List.of());
    assertEquals(Recheck.Result.CHANGED, Recheck.of(world.ops(), elsewhere, world.file()));
  }

  @ParameterizedTest
  @EnumSource
  void changeMadeAfterTheWriteIsNoticed(Script script) throws FileOpsException {
    MemoryWorld world = scene(new MemoryWorld());
    assertEquals(End.REPLACED, write(coordinator(world.ops(), world), world.file()));
    Workspace workspace =
        new Workspace(world.ops(), settings(world), SyntaxResolver.DEFAULTS, Runnable::run);
    workspace.refresh().join();
    script.play(world);

    // Only the complete reading finds a change that kept size and time.
    WorkspaceSnapshot seen =
        script == Script.IN_PLACE_SAME_SIZE_AND_TIME
            ? workspace.verify().join()
            : workspace.refresh().join();

    View present = View.of(world, world.file());
    Optional<FileSnapshot> file = Optional.ofNullable(seen.files().get(world.file()));
    if (script == Script.REPLACE_BY_LINK) {
      // The workspace knows that file by its own name, and drops the link.
      assertEquals(Optional.empty(), file);
      return;
    }
    assertEquals(present.real(), file.flatMap(FileSnapshot::realPath));
    if (file.isPresent()) {
      assertEquals(present.content(), file.get().writable().orElseThrow().source().text());
      assertEquals(present.permissions(), file.get().stat().orElseThrow().permissions());
    }
  }

  // Real files: before the recheck, and after the write.

  @TempDir Path temporary;

  private RealWorld realScene(String name) throws IOException, FileOpsException {
    return scene(new RealWorld(Files.createDirectory(temporary.toRealPath().resolve(name))));
  }

  @ParameterizedTest
  @EnumSource
  void realChangeIsKept(Script script) throws Exception {
    RealWorld before = realScene("before");
    Outcome stopped = run(before, before.file(), script::play, RECHECK);
    assertEquals(End.STOPPED_BY_RECHECK, stopped.end());
    assertEquals(stopped.theirs(), stopped.last());

    RealWorld after = realScene("after");
    Outcome overwritten = run(after, after.file(), script::play, CALLS.size());
    assertEquals(End.REPLACED, overwritten.end());
    assertEquals(overwritten.theirs(), overwritten.last());
  }

  /**
   * A program that rewrites the file in two parts, and keeps it open in between: what it writes
   * goes to the file it opened, even when that one has lost its name to ours. On Windows an open
   * file keeps its name, and nothing is lost.
   */
  @Test
  void saveInTwoPartsIsLostOnlyIfTheWholeWriteFitsInBetween() throws Exception {
    List<Integer> lost = new ArrayList<>();
    for (int second : IntStream.rangeClosed(1, CALLS.size()).toArray()) {
      // The first part is there before our reading: nothing changes until the second.
      RealWorld world = realScene("early-" + second);
      try (Saving saving = new Saving(world.file())) {
        saving.write("* Theirs\n");
        run(world, world.file(), w -> saving.write("another body\n"), second);
      }
      if (!text(world.ops(), world.file()).startsWith(THEIRS)) {
        lost.add(second);
      }
    }
    assertEquals(
        Systems.POSIX ? IntStream.rangeClosed(MOVE, CALLS.size()).boxed().toList() : List.of(),
        lost);

    // The first part comes after our reading: the recheck sees it, whenever the second comes.
    RealWorld world = realScene("late");
    try (Saving saving = new Saving(world.file())) {
      Outcome outcome = run(world, world.file(), w -> saving.write("* Theirs\n"), RECHECK);
      assertEquals(End.STOPPED_BY_RECHECK, outcome.end());
      saving.write("another body\n");
    }
    assertEquals(THEIRS, text(world.ops(), world.file()));
  }

  private static final class Saving implements AutoCloseable {
    private final FileChannel channel;
    private boolean begun;

    Saving(Path file) throws IOException {
      channel = FileChannel.open(file, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
    }

    void write(String part) {
      try {
        if (!begun) {
          channel.truncate(0);
          begun = true;
        }
        channel.write(ByteBuffer.wrap(bytes(part)));
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }

    @Override
    public void close() throws IOException {
      channel.close();
    }
  }
}
