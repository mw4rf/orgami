package orgami.app.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import orgami.engine.git.ProcessStarter;

/**
 * A bare repository and two clones of it in a temporary directory, for the real {@code git}. The
 * child processes know nothing of the machine: no variable of the user, an empty home, empty
 * configuration files, no agent, no helper, and no repository above the temporary directory.
 */
public final class TestRepositories {
  private static final List<String> KEPT =
      List.of(
          "LC_ALL",
          "GIT_TERMINAL_PROMPT",
          "SSH_ASKPASS_REQUIRE",
          "GIT_MERGE_AUTOEDIT",
          "GIT_EDITOR",
          "GIT_SEQUENCE_EDITOR",
          "SSH_ASKPASS",
          "ORGAMI_ASKPASS_SOCKET",
          "ORGAMI_ASKPASS_WORD",
          // Without it a command on an index of orgami's own would work on that of the clone.
          "GIT_INDEX_FILE");

  private final Path directory;
  public final Path remote;

  /** The clone that the application has. */
  public final Path here;

  /** That of another machine. */
  public final Path there;

  /** The commands that the application has started. */
  public final List<List<String>> commands = new CopyOnWriteArrayList<>();

  /**
   * @param here where to make the clone of the application
   * @param agenda the text of {@code a.org}
   */
  public TestRepositories(Path temporary, Path here, String agenda) {
    try {
      directory = temporary.toRealPath();
      Files.createDirectories(directory.resolve("git-home"));
      Files.writeString(directory.resolve("git-config"), "");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    remote = directory.resolve("remote.git");
    there = directory.resolve("there");
    this.here = here;
    assumeTrue(isInstalled(), "git is not installed");
    git(directory, "init", "--quiet", "--bare", "--initial-branch=main", remote.toString());
    cloneTo(there);
    write(there, "a.org", agenda);
    write(there, "readme.txt", "one\n");
    git(there, "add", ".");
    git(there, "commit", "--quiet", "-m", "start");
    git(there, "push", "--quiet", "-u", "origin", "main");
    cloneTo(here);
  }

  private void cloneTo(Path clone) {
    git(directory, "clone", "--quiet", remote.toString(), clone.toString());
    git(clone, "config", "user.name", "Test");
    git(clone, "config", "user.email", "test@example.invalid");
    git(clone, "config", "commit.gpgSign", "false");
    git(clone, "config", "credential.helper", "");
  }

  private boolean isInstalled() {
    try {
      ProcessBuilder builder = new ProcessBuilder("git", "--version");
      isolate(builder);
      return builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0;
    } catch (IOException e) {
      return false;
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  private void isolate(ProcessBuilder builder) {
    Map<String, String> environment = builder.environment();
    // Asked of the machine: Windows calls it "Path", and knows it by both names only there.
    String path = Objects.requireNonNullElse(System.getenv("PATH"), "/usr/bin:/bin");
    String empty = directory.resolve("git-config").toString();
    environment.clear();
    // Nothing of the network starts on Windows without it.
    Optional.ofNullable(System.getenv("SystemRoot"))
        .ifPresent(root -> environment.put("SystemRoot", root));
    environment.putAll(
        Map.of(
            "PATH",
            path,
            "HOME",
            directory.resolve("git-home").toString(),
            "GIT_CONFIG_GLOBAL",
            empty,
            "GIT_CONFIG_SYSTEM",
            empty,
            "GIT_CEILING_DIRECTORIES",
            directory.toString(),
            "LC_ALL",
            "C"));
  }

  /** Starts what the application asks for, isolated, and counts it. */
  public ProcessStarter starter() {
    return builder -> {
      commands.add(List.copyOf(builder.command()));
      Map<String, String> own = new HashMap<>();
      KEPT.stream()
          .filter(builder.environment()::containsKey)
          .forEach(name -> own.put(name, builder.environment().get(name)));
      isolate(builder);
      builder.environment().putAll(own);
      return builder.start();
    };
  }

  /** Runs git for the test itself, and returns what it writes. */
  public String git(Path where, String... arguments) {
    List<String> command = new ArrayList<>(List.of("git"));
    command.addAll(List.of(arguments));
    ProcessBuilder builder =
        new ProcessBuilder(command).directory(where.toFile()).redirectErrorStream(true);
    isolate(builder);
    try {
      Process process = builder.start();
      process.getOutputStream().close();
      String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      assertEquals(0, process.waitFor(), () -> command + "\n" + output);
      return output.strip();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
  }

  /** Commits a file in the other clone and pushes it. */
  public void pushFromThere(String file, String text) {
    write(there, file, text);
    git(there, "add", ".");
    git(there, "commit", "--quiet", "-m", "from there");
    git(there, "push", "--quiet");
  }

  /** The files of the last commit of the remote. */
  public List<String> lastCommit() {
    return git(remote, "show", "--pretty=format:", "--name-only", "main").lines().toList();
  }

  /** What the remote has of a file. */
  public String pushed(String file) {
    return git(remote, "show", "main:" + file);
  }

  /** Has the clone of the application run a script at some point of its work. */
  public void hook(String name, String script) {
    Path hook = here.resolve(".git/hooks").resolve(name);
    write(here, ".git/hooks/" + name, "#!/bin/sh\n" + script + "\n");
    assertTrue(hook.toFile().setExecutable(true));
  }

  private static void write(Path repository, String file, String text) {
    try {
      Path path = repository.resolve(file);
      Files.createDirectories(path.getParent());
      Files.writeString(path, text);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
