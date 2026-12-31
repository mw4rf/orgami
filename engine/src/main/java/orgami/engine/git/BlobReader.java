package orgami.engine.git;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads files of commits through one {@code git cat-file --batch}, started at the first question,
 * again if it died, and ended after an idle time. Any thread may ask; one is answered at a time.
 */
final class BlobReader implements AutoCloseable {
  private static final Pattern HEADER = Pattern.compile("[0-9a-f]{40,64} ([a-z]+) ([0-9]{1,18})");

  /** Longer than any name that a system allows. */
  private static final int MAX_HEADER = 256 * 1024;

  /** One that runs, and its output, of which a part may be read ahead. */
  private record Batch(GitProcess.Running git, InputStream output) {}

  private final GitProcess git;
  private final List<String> command;
  private final Duration limit;
  private final Duration idle;
  private final Object turn = new Object();
  private volatile Batch batch;
  private volatile boolean closed;
  private Alarm rest;

  /** Tells an alarm that it rang too late. */
  private long uses;

  BlobReader(GitProcess git, List<String> command, Duration limit, Duration idle) {
    this.git = git;
    this.command = command;
    this.limit = limit;
    this.idle = idle;
  }

  /**
   * Reads what a name of git stands for.
   *
   * @param name without a line break
   * @throws GitException if git cannot be started, is silent for too long, answers what cannot be
   *     read, or, as {@code INTERRUPTED}, if this is closed meanwhile
   */
  Content read(String name) throws GitException {
    synchronized (turn) {
      uses++;
      if (rest != null) {
        rest.close();
        rest = null;
      }
      try {
        Batch running = batch;
        if (running != null) {
          try {
            return ask(running, name);
          } catch (IOException e) {
            // It died since the last question.
            end();
          }
        }
        try {
          return ask(start(), name);
        } catch (IOException e) {
          throw new GitException(GitException.Kind.UNREADABLE_ANSWER);
        }
      } catch (GitException e) {
        end();
        throw e;
      } finally {
        if (batch != null) {
          long use = uses;
          rest = new Alarm(idle, () -> endUnusedSince(use));
        }
      }
    }
  }

  private Batch start() throws GitException {
    GitProcess.Running running = git.start(command);
    Batch started = new Batch(running, new BufferedInputStream(running.output(), 64 * 1024));
    batch = started;
    if (closed) {
      throw new GitException(GitException.Kind.INTERRUPTED);
    }
    return started;
  }

  private Content ask(Batch running, String name) throws IOException, GitException {
    try (Alarm late = new Alarm(limit, running.git()::close)) {
      try {
        running.git().input().write((name + "\n").getBytes(StandardCharsets.UTF_8));
        running.git().input().flush();
        return answer(running.output());
      } catch (IOException e) {
        if (closed) {
          throw new GitException(GitException.Kind.INTERRUPTED);
        }
        if (late.rang()) {
          throw new GitException(GitException.Kind.TIMEOUT);
        }
        throw e;
      }
    }
  }

  private Content answer(InputStream output) throws IOException, GitException {
    String header = line(output);
    Matcher found = HEADER.matcher(header);
    if (!found.matches()) {
      // The name comes back with it, or the identifier of what is in another repository.
      if (header.endsWith(" missing") || header.endsWith(" submodule")) {
        return new Content.Absent();
      }
      throw new GitException(GitException.Kind.UNREADABLE_ANSWER);
    }
    long size = Long.parseLong(found.group(2));
    boolean file = found.group(1).equals("blob");
    if (size > Repository.MAX_CONTENT) {
      // Faster than to read it all and throw it away.
      end();
      return file ? new Content.TooLarge(size) : new Content.Absent();
    }
    byte[] bytes = output.readNBytes((int) size);
    if (bytes.length < size) {
      throw new EOFException();
    }
    if (output.read() != '\n') {
      throw new GitException(GitException.Kind.UNREADABLE_ANSWER);
    }
    return file ? new Content.Found(bytes) : new Content.Absent();
  }

  private static String line(InputStream output) throws IOException, GitException {
    ByteArrayOutputStream line = new ByteArrayOutputStream(80);
    for (int next = output.read(); next != '\n'; next = output.read()) {
      if (next < 0) {
        throw new EOFException();
      }
      line.write(next);
      if (line.size() > MAX_HEADER) {
        throw new GitException(GitException.Kind.UNREADABLE_ANSWER);
      }
    }
    return line.toString(StandardCharsets.UTF_8);
  }

  private void endUnusedSince(long use) {
    synchronized (turn) {
      if (uses == use) {
        end();
      }
    }
  }

  private void end() {
    Batch running = batch;
    batch = null;
    if (running != null) {
      running.git().close();
    }
  }

  /** Ends git, even if a question waits for its answer. Nothing can be asked afterwards. */
  @Override
  public void close() {
    closed = true;
    Batch running = batch;
    if (running != null) {
      running.git().close();
    }
  }
}
