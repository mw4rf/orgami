package orgami.engine.git;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import orgami.engine.sync.Repositories;

/** Writes many commits at once, with the dates that a test chooses, by {@code fast-import}. */
public final class History {
  /** When the first commit is made, in seconds. */
  public static final long START = 1_600_000_000L;

  private final StringBuilder stream = new StringBuilder();
  private int marks;

  /** Adds a commit to the main branch, written and made at the same time. */
  public History commit(long second, String subject, String... changes) {
    return commit(second, second, subject, changes);
  }

  /**
   * @param written the date of the author
   * @param made the date of the committer
   * @param changes the name of a file and its text, or null to delete it, and so on
   */
  public History commit(long written, long made, String subject, String... changes) {
    stream.append("commit refs/heads/main\nmark :").append(++marks);
    stream.append("\nauthor Ann <ann@example.invalid> ").append(written).append(" +0200");
    stream.append("\ncommitter Bob <bob@example.invalid> ").append(made).append(" +0000\n");
    data(subject);
    if (marks > 1) {
      stream.append("from :").append(marks - 1).append('\n');
    }
    for (int i = 0; i < changes.length; i += 2) {
      Optional<String> text = Optional.ofNullable(changes[i + 1]);
      stream.append(text.isPresent() ? "M 100644 inline " : "D ").append(changes[i]).append('\n');
      text.ifPresent(this::data);
    }
    stream.append('\n');
    return this;
  }

  private void data(String text) {
    stream.append("data ").append(text.getBytes(StandardCharsets.UTF_8).length).append('\n');
    stream.append(text).append('\n');
  }

  /** Makes a new repository of it, checked out. */
  public Path writeTo(Repositories repositories, String name) throws IOException, GitException {
    Path directory = repositories.directory.resolve(name);
    repositories.git(
        repositories.directory, "init", "--quiet", "--initial-branch=main", directory.toString());
    // Not through GitProcess: fast-import is no command of the closed list, and must not be.
    ProcessBuilder builder =
        new ProcessBuilder("git", "fast-import", "--quiet")
            .directory(directory.toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD);
    Process process = repositories.startAny(builder);
    try (OutputStream input = process.getOutputStream()) {
      input.write(stream.toString().getBytes(StandardCharsets.UTF_8));
    }
    try {
      assertTrue(process.waitFor(60, TimeUnit.SECONDS));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException(e);
    } finally {
      process.destroyForcibly();
    }
    assertEquals(0, process.exitValue());
    repositories.git(directory, "reset", "--quiet", "--hard");
    return directory;
  }
}
