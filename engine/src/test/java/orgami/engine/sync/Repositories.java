package orgami.engine.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import orgami.store.WorkspaceSettings;

/**
 * A bare repository and two clones of it, {@code here} and {@code there}, in a temporary directory.
 * The child processes know nothing of the machine: no variable of the user, an empty home, empty
 * configuration files, and no repository above the temporary directory.
 */
public final class Repositories {
  /** All that a synchronisation may ask of git. */
  private static final Set<String> ALLOWED =
      Set.of(
          "rev-parse",
          "rev-list",
          "status",
          "remote",
          "config",
          "version",
          "fetch",
          "merge-tree",
          "cat-file",
          "hash-object",
          "read-tree",
          "update-index",
          "write-tree",
          "commit-tree",
          "merge",
          "diff",
          "diff-tree",
          "ls-tree",
          "add",
          "commit",
          "push");

  public final Path directory;
  public final Path remote;
  public final Path here;
  public final Path there;

  /** The commands that the synchronisation ran. */
  final List<List<String>> commands = new CopyOnWriteArrayList<>();

  public Repositories(Path temporary) throws IOException {
    this(temporary, true);
  }

  private Repositories(Path temporary, boolean made) throws IOException {
    directory = temporary.toRealPath();
    remote = directory.resolve("remote.git");
    here = directory.resolve("here");
    there = directory.resolve("there");
    Files.createDirectories(directory.resolve("home"));
    Files.createFile(directory.resolve("empty-config"));
    assumeTrue(gitIsInstalled(), "git is not installed");
    if (!made) {
      return;
    }
    git(directory, "init", "--quiet", "--bare", "--initial-branch=main", remote.toString());
    cloneTo(there);
    write(there, "agenda.org", "* First\n");
    write(there, "readme.txt", "one\n");
    git(there, "add", ".");
    git(there, "commit", "--quiet", "-m", "start");
    git(there, "push", "--quiet", "-u", "origin", "main");
    cloneTo(here);
  }

  /** Runs git in an empty directory where a test makes its own repositories: none is there. */
  public static Repositories empty(Path temporary) throws IOException {
    return new Repositories(temporary, false);
  }

  void cloneTo(Path clone) throws IOException {
    git(directory, "clone", "--quiet", remote.toString(), clone.toString());
    git(clone, "config", "user.name", "Test");
    git(clone, "config", "user.email", "test@example.invalid");
    git(clone, "config", "commit.gpgSign", "false");
  }

  private boolean gitIsInstalled() {
    try {
      ProcessBuilder builder = new ProcessBuilder("git", "--version");
      isolate(builder);
      builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
      return builder.start().waitFor() == 0;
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
    environment.clear();
    // Nothing of the network starts on Windows without it.
    Optional.ofNullable(System.getenv("SystemRoot"))
        .ifPresent(root -> environment.put("SystemRoot", root));
    String empty = directory.resolve("empty-config").toString();
    environment.putAll(
        Map.of(
            "PATH",
            path,
            "HOME",
            directory.resolve("home").toString(),
            "GIT_CONFIG_GLOBAL",
            empty,
            "GIT_CONFIG_SYSTEM",
            empty,
            "GIT_CEILING_DIRECTORIES",
            directory.toString(),
            "LC_ALL",
            "C"));
  }

  /** Starts what the synchronisation asks for, isolated, and checks that it may ask for it. */
  Process start(ProcessBuilder builder) throws IOException {
    List<String> command = List.copyOf(builder.command());
    commands.add(command);
    assertEquals("git", command.getFirst());
    String name =
        command.stream().skip(1).filter(word -> !word.startsWith("-")).findFirst().orElseThrow();
    assertTrue(ALLOWED.contains(name), name);
    assertTrue(command.stream().noneMatch(word -> word.matches("--force.*|-f|--all|-A|-a")));
    return startAny(builder);
  }

  /** Starts any command of git, isolated: for the tests of the runner itself. */
  public Process startAny(ProcessBuilder builder) throws IOException {
    Map<String, String> own = new HashMap<>();
    for (String variable :
        List.of(
            "LC_ALL",
            "GIT_TERMINAL_PROMPT",
            "SSH_ASKPASS_REQUIRE",
            "GIT_MERGE_AUTOEDIT",
            "GIT_EDITOR",
            "GIT_SEQUENCE_EDITOR",
            "GIT_INDEX_FILE",
            "SSH_ASKPASS",
            "ORGAMI_ASKPASS_SOCKET",
            "ORGAMI_ASKPASS_WORD",
            "GIT_AUTHOR_DATE",
            "GIT_COMMITTER_DATE")) {
      Optional.ofNullable(builder.environment().get(variable))
          .ifPresent(value -> own.put(variable, value));
    }
    isolate(builder);
    builder.environment().putAll(own);
    return builder.start();
  }

  /** Runs git for the test itself, and returns what it writes. */
  public String git(Path where, String... arguments) throws IOException {
    return git(where, 0, arguments);
  }

  String git(Path where, int exitCode, String... arguments) throws IOException {
    List<String> command = new ArrayList<>(List.of("git"));
    command.addAll(List.of(arguments));
    ProcessBuilder builder =
        new ProcessBuilder(command).directory(where.toFile()).redirectErrorStream(true);
    isolate(builder);
    Process process = builder.start();
    process.getOutputStream().close();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    try {
      assertEquals(exitCode, process.waitFor(), () -> command + "\n" + output);
    } catch (InterruptedException e) {
      throw new AssertionError(e);
    }
    return output.strip();
  }

  /** Commits a file in the other clone and pushes it. */
  void pushFromThere(String file, String text) throws IOException {
    git(there, "pull", "--quiet", "--rebase");
    write(there, file, text);
    git(there, "add", ".");
    git(there, "commit", "--quiet", "-m", "from there");
    git(there, "push", "--quiet");
  }

  public void commitHere(String file, String text) throws IOException {
    write(here, file, text);
    git(here, "add", file);
    git(here, "commit", "--quiet", "-m", "by hand");
  }

  void hook(Path gitDirectory, String name, String script) throws IOException {
    Path hook = gitDirectory.resolve("hooks").resolve(name);
    Files.createDirectories(hook.getParent());
    Files.writeString(hook, "#!/bin/sh\n" + script + "\n");
    assertTrue(hook.toFile().setExecutable(true));
  }

  public static void write(Path repository, String file, String text) throws IOException {
    Path path = repository.resolve(file);
    Files.createDirectories(path.getParent());
    Files.writeString(path, text);
  }

  public static String read(Path repository, String file) throws IOException {
    return Files.readString(repository.resolve(file));
  }

  static WorkspaceSettings workspace(Path... roots) {
    return new WorkspaceSettings(
        List.of(roots),
        List.of("**/*.org"),
        List.of("**/.*", "private/**"),
        List.of("**/*.org_archive"),
        1 << 20);
  }
}
