package orgami.store;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The directory of the application in which the questions of ssh come: the sockets, each for one
 * run of git, and the script that ssh starts when orgami is run from its build. Nothing that is
 * asked or answered is ever here.
 *
 * <p>Invariants: only the owner can use the directory and what is in it; nothing is deleted but
 * sockets of this class, which their names tell, and of those only the ones of this process and of
 * processes that are gone.
 */
public final class QuestionFiles {
  private static final String SCRIPT = "askpass.sh";

  /** The number of the process, and a number in it. */
  private static final Pattern SOCKET = Pattern.compile("([0-9]{1,18})-[0-9]+\\.sock");

  /** Of the process: two objects may describe one directory. */
  private static final AtomicLong SOCKETS = new AtomicLong();

  private final FileOps ops;
  private final Path directory;

  /**
   * Describes the directory, which need not exist. Nothing is read or made yet.
   *
   * @throws IllegalArgumentException if the path is not absolute
   */
  public QuestionFiles(Path directory) {
    this(new RealFileOps(), directory);
  }

  QuestionFiles(FileOps ops, Path directory) {
    if (!directory.isAbsolute()) {
      throw new IllegalArgumentException("not an absolute path");
    }
    this.ops = ops;
    this.directory = directory;
  }

  /**
   * Returns a path where a socket can be made, in the directory, which exists then. Sockets that
   * another orgami left when it was killed are deleted.
   */
  public synchronized Path newSocket() throws IOException {
    try {
      ApplicationFile.createDirectories(ops, directory);
      for (Path file : ops.list(directory)) {
        Matcher name = SOCKET.matcher(file.getFileName().toString());
        if (name.matches() && !isAlive(Long.parseLong(name.group(1)))) {
          remove(file);
        }
      }
      Path socket =
          directory.resolve(
              ProcessHandle.current().pid() + "-" + SOCKETS.incrementAndGet() + ".sock");
      // One that a process of the same number left.
      remove(socket);
      return socket;
    } catch (FileOpsException e) {
      throw new IOException(e);
    }
  }

  private static boolean isAlive(long process) {
    return ProcessHandle.of(process).isPresent();
  }

  /** Lets only its owner use a socket that was made at a path of {@link #newSocket}. */
  public void protect(Path socket) throws IOException {
    try {
      ops.setPermissions(socket, PosixFilePermissions.fromString("rw-------"));
    } catch (FileOpsException e) {
      throw new IOException(e);
    }
  }

  /**
   * Deletes a socket. Never throws: one that stays is deleted by a later {@link #newSocket}.
   *
   * @throws IllegalArgumentException if it is none of this directory
   */
  public void remove(Path socket) {
    if (!directory.equals(socket.getParent())
        || !SOCKET.matcher(socket.getFileName().toString()).matches()) {
      throw new IllegalArgumentException("not a socket of the questions");
    }
    try {
      if (ops.stat(socket).type() == FileStat.Type.OTHER) {
        ops.delete(socket);
      }
    } catch (FileOpsException e) {
      // It is gone, or it stays.
    }
  }

  /**
   * Returns the script, which holds this text and which its owner can run. It is replaced as a
   * whole if it holds another text, so that a program that starts it meanwhile sees one of the two.
   */
  public synchronized Path script(String text) throws IOException {
    byte[] content = text.getBytes(StandardCharsets.UTF_8);
    Path script = directory.resolve(SCRIPT);
    try {
      ApplicationFile.createDirectories(ops, directory);
      if (!holds(script, content)) {
        Path temp = TempFileName.nextTo(script);
        ops.create(temp);
        try {
          ops.append(temp, content);
          ops.setPermissions(temp, PosixFilePermissions.fromString("rwx------"));
          ops.move(temp, script);
        } catch (FileOpsException e) {
          ops.delete(temp);
          throw e;
        }
      }
      return script;
    } catch (FileOpsException e) {
      throw new IOException(e);
    }
  }

  private boolean holds(Path script, byte[] content) {
    try {
      return ops.stat(script).type() == FileStat.Type.FILE
          && ops.stat(script).permissions().equals(PosixFilePermissions.fromString("rwx------"))
          && Arrays.equals(ops.read(script), content);
    } catch (FileOpsException e) {
      return false;
    }
  }
}
