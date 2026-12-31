package orgami.engine.sync;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.OptionalInt;
import orgami.engine.git.GitException;
import orgami.engine.git.GitProcess;
import orgami.engine.git.ObjectFormat;

/** Asks git, and makes a {@link GitFailure} of what is no answer. */
final class GitCalls {
  private static final int SHA256_LENGTH = 64;

  private final GitProcess git;
  private final GitSync.Limits limits;

  GitCalls(GitProcess git, GitSync.Limits limits) {
    this.git = git;
    this.limits = limits;
  }

  /** The same git on an index of orgami's own. */
  GitCalls on(Path index) {
    return new GitCalls(git.withIndex(index), limits);
  }

  /** Asks something of this machine and takes any exit code. */
  GitProcess.Answer ask(String... arguments) throws GitFailure {
    return ask(List.of(arguments), List.of());
  }

  /**
   * @param input each followed by a NUL character
   */
  GitProcess.Answer ask(List<String> arguments, List<String> input) throws GitFailure {
    return ask(limits.local(), arguments, input);
  }

  /** Asks something of the remote and takes any exit code. */
  GitProcess.Answer askRemote(String... arguments) throws GitFailure {
    return ask(limits.network(), List.of(arguments), List.of());
  }

  private GitProcess.Answer ask(Duration limit, List<String> arguments, List<String> input)
      throws GitFailure {
    try {
      return git.run(limit, arguments, input);
    } catch (GitException e) {
      throw new GitFailure(e);
    }
  }

  /** Asks something of this machine that must succeed. */
  GitProcess.Answer local(String... arguments) throws GitFailure {
    return succeeded(ask(arguments));
  }

  static GitProcess.Answer succeeded(GitProcess.Answer answer) throws GitFailure {
    if (answer.exitCode() != 0) {
      throw GitMessages.failure(answer);
    }
    return answer;
  }

  /** Asks for one line. */
  String line(String... arguments) throws GitFailure {
    List<String> lines = local(arguments).output().lines().toList();
    if (lines.size() != 1 || lines.getFirst().isBlank()) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    }
    return lines.getFirst();
  }

  /** Reads a file of the repository, as it is there. */
  byte[] read(String blob) throws GitFailure {
    try {
      GitProcess.Bytes answer = git.runBytes(limits.local(), List.of("cat-file", "blob", blob));
      if (answer.exitCode() != 0) {
        throw new GitFailure(SyncFailure.GIT_FAILED, OptionalInt.of(answer.exitCode()), List.of());
      }
      return answer.output();
    } catch (GitException e) {
      throw new GitFailure(e);
    }
  }

  /** Puts a content into the repository, as it is, and returns its identifier. */
  String store(byte[] content) throws GitFailure {
    try (GitProcess.Running running = git.start(List.of("hash-object", "-w", "--stdin"))) {
      Thread writer =
          Thread.ofPlatform().daemon().name("git-input").start(() -> write(running, content));
      if (!writer.join(limits.local())) {
        throw new GitFailure(SyncFailure.TIMEOUT);
      }
      int exitCode = running.end(limits.local());
      if (exitCode != 0) {
        throw new GitFailure(SyncFailure.GIT_FAILED, OptionalInt.of(exitCode), List.of());
      }
      String id = new String(running.output().readAllBytes(), StandardCharsets.US_ASCII).strip();
      ObjectFormat format = id.length() == SHA256_LENGTH ? ObjectFormat.SHA256 : ObjectFormat.SHA1;
      // Also when git did not get it all.
      if (!format.blobId(content).equals(id)) {
        throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
      }
      return id;
    } catch (GitException e) {
      throw new GitFailure(e);
    } catch (IOException e) {
      throw new GitFailure(SyncFailure.UNREADABLE_ANSWER);
    } catch (InterruptedException e) {
      // Set again when the run is over, as for every other command.
      throw new GitFailure(SyncFailure.INTERRUPTED);
    }
  }

  private static void write(GitProcess.Running running, byte[] content) {
    try (OutputStream input = running.input()) {
      input.write(content);
    } catch (IOException e) {
      // The identifier tells that something is missing.
    }
  }
}
