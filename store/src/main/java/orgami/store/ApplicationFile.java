package orgami.store;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Optional;
import orgami.store.ReplaceOutcome.NotReplaced;
import orgami.store.ReplaceOutcome.Replaced;
import orgami.store.ReplaceOutcome.Unconfirmed;

/**
 * A TOML file of the application's own directory: the preferences, the state of the window
 * (plan/ARCHITECTURE.md §9). It is replaced as a whole or not at all, by the same steps as an Org
 * file. Org files have their own way, the {@link WriteCoordinator}: this class takes no name but
 * one that ends in {@code .toml}.
 *
 * <p>For one thread at a time.
 */
public final class ApplicationFile {
  private static final String EXTENSION = ".toml";

  private final FileOps ops;
  private final Path path;

  /**
   * Describes a file, which need not exist. Nothing is read or written yet.
   *
   * @throws IllegalArgumentException if the path is not absolute or does not end in {@code .toml}
   */
  public ApplicationFile(Path path) {
    this(new RealFileOps(), path);
  }

  ApplicationFile(FileOps ops, Path path) {
    if (!path.isAbsolute() || !path.getFileName().toString().endsWith(EXTENSION)) {
      throw new IllegalArgumentException("not a file of the application: " + path);
    }
    this.ops = ops;
    this.path = path;
  }

  public Path path() {
    return path;
  }

  /** Returns the content, or nothing if there is no such file. */
  public Optional<byte[]> read() throws IOException {
    try {
      return Optional.of(ops.read(path));
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return Optional.empty();
      }
      throw failure(e);
    }
  }

  /**
   * Replaces the content, or creates the file and the directories above it.
   *
   * @param expected what {@link #read} gave when the new content was made from it. If the file
   *     holds anything else, it is left alone.
   * @throws IOException if the file was not written, or if that could not be confirmed. The message
   *     holds paths, never content.
   */
  public void write(byte[] content, Optional<byte[]> expected) throws IOException {
    if (expected.isPresent()) {
      replace(content, expected.get());
    } else {
      create(content);
    }
  }

  /**
   * Removes the file, if there is one.
   *
   * @throws IOException if it may still be there, now or after a power cut
   */
  public void remove() throws IOException {
    try {
      ops.delete(path);
      ops.forceDirectory(path.getParent());
    } catch (FileOpsException e) {
      if (e.kind() != FileOpsException.Kind.NOT_FOUND) {
        throw failure(e);
      }
    }
  }

  private void replace(byte[] content, byte[] expected) throws IOException {
    switch (new AtomicReplace(ops).prepare(path, content)) {
      case NotReplaced(_, String reason, _) -> throw failure(reason);
      case AtomicReplace.Prepared prepared -> {
        boolean same;
        try {
          same = Arrays.equals(ops.read(path), expected);
        } catch (FileOpsException e) {
          prepared.discard();
          throw failure(e);
        }
        if (!same) {
          prepared.discard();
          throw failure(path + " was changed by another program");
        }
        switch (prepared.commit()) {
          case Replaced() -> {}
          case NotReplaced(_, String reason, _) -> throw failure(reason);
          case Unconfirmed(_, String reason) -> throw failure(reason);
        }
      }
    }
  }

  private void create(byte[] content) throws IOException {
    try {
      createDirectories(ops, path.getParent());
      Path temp = TempFileName.nextTo(path);
      ops.create(temp);
      try {
        ops.append(temp, content);
        ops.force(temp);
        // A move replaces what is there: another program may have made the file meanwhile.
        if (read().isPresent()) {
          throw failure(path + " was made by another program");
        }
        ops.move(temp, path);
      } catch (FileOpsException | IOException e) {
        delete(temp);
        throw e;
      }
      ops.forceDirectory(path.getParent());
    } catch (FileOpsException e) {
      throw failure(e);
    }
  }

  private void delete(Path temp) {
    try {
      ops.delete(temp);
    } catch (FileOpsException e) {
      // It stays, and its name says what it is.
    }
  }

  /** Makes a directory of the application and those above it, as far as they are missing. */
  static void createDirectories(FileOps ops, Path directory) throws FileOpsException {
    Deque<Path> missing = new ArrayDeque<>();
    Path at = directory;
    for (; at != null && !exists(ops, at); at = at.getParent()) {
      missing.push(at);
    }
    if (at != null && at.getParent() != null) {
      // The attempt that made it may have stopped or failed before it was flushed.
      ops.forceDirectory(at.getParent());
    }
    for (Path one : missing) {
      ops.createDirectory(one);
      ops.forceDirectory(one.getParent());
    }
  }

  private static boolean exists(FileOps ops, Path directory) throws FileOpsException {
    try {
      ops.realPath(directory);
      return true;
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return false;
      }
      throw e;
    }
  }

  private static IOException failure(String reason) {
    return new IOException(reason);
  }

  private static IOException failure(FileOpsException cause) {
    return new IOException(cause.getMessage(), cause);
  }
}
