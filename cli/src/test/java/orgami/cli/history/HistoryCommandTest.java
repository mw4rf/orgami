package orgami.cli.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import orgami.cli.apply.ApplyCommand;

class HistoryCommandTest {
  private static final Instant NOW = Instant.parse("2030-01-02T03:04:05Z");

  @TempDir private Path temporary;

  private final ByteArrayOutputStream out = new ByteArrayOutputStream();
  private final ByteArrayOutputStream err = new ByteArrayOutputStream();
  private Path base;
  private Path org;

  @BeforeEach
  void makeDirectories() throws IOException {
    base = temporary.toRealPath();
    org = Files.createDirectories(base.resolve("org"));
    Files.createDirectories(base.resolve("home"));
    Files.createFile(base.resolve("empty-config"));
  }

  @Test
  void countsWhatChangedAndShowsNoWordOfTheUser() throws Exception {
    git("init", "--quiet", "--initial-branch=main");
    // Long enough for git to know the renamed file again.
    String rest = "MARKLINE is the same in each version.\n".repeat(9);
    write("* TODO MARKTITLE :MARKTAG:\nMARKBODY\n" + rest);
    String first = commit("2029-01-01T10:00:00Z");
    git("mv", "MARKFILE.org", "MARKOTHER.org");
    Files.writeString(
        org.resolve("MARKOTHER.org"),
        "* DONE MARKTITLE :MARKTAG:\nMARKBODY\n" + rest + "* MARKNEW\n");
    String second = commit("2029-01-02T10:00:00Z");
    Files.writeString(
        org.resolve("MARKOTHER.org"),
        "* DONE MARKTITLE :MARKTAG:\nMARKNOW\n" + rest + "* MARKNEW\n");

    assertEquals(0, run("org", "MARKOTHER.org"));
    List<String> lines = lines();
    assertEquals("repository: found", lines.get(0));
    assertEquals("backups: not looked for without --data", lines.get(1));
    String counts = "done %d, added %d, removed 0, moved 0, dates 0, passages %d";
    assertLine("now     2030-01-02T03:04:05Z  ------------", counts.formatted(0, 0, 1), 2);
    assertLine(
        "commit  2029-01-02T10:00:00Z  " + second.substring(0, 12), counts.formatted(1, 1, 0), 3);
    assertLine("commit  2029-01-01T10:00:00Z  " + first.substring(0, 12), "the first one", 4);
    assertEquals("versions: 3", lines.get(5));
    assertEquals(6, lines.size());
    assertNoMark();

    out.reset();
    assertEquals(0, run("org", "MARKOTHER.org", "--limit", "1"));
    assertTrue(lines().get(2).endsWith("passages 1"), "compared with the one that is not shown");
    assertEquals("versions: 1, and older ones", lines().getLast());
    assertEquals("", err.toString(StandardCharsets.UTF_8));
  }

  @Test
  void aFolderInNoRepositoryHasItsBackups() throws Exception {
    write("* TODO MARKTITLE\n");
    Path data = Files.createDirectories(base.resolve("data"));
    assertEquals(
        0,
        ApplyCommand.run(
            List.of(
                "org",
                "set-state",
                "MARKFILE.org:1",
                "--state",
                "DONE",
                "--write",
                "--data",
                "data"),
            new ApplyCommand.Surroundings(base, base.resolve("home"), Clock.systemUTC()),
            stream(new ByteArrayOutputStream()),
            stream(err)));
    List<Path> before = files(data);

    assertEquals(0, run("org", "MARKFILE.org", "--data", "data"));
    assertEquals("repository: none, NOT_A_REPOSITORY", lines().get(0));
    assertEquals("backups: looked for", lines().get(1));
    assertTrue(lines().get(2).startsWith("backup  "));
    assertTrue(lines().get(2).endsWith("  the first one"));
    assertEquals("versions: 1", lines().get(3));
    assertNoMark();
    assertEquals(before, files(data));
  }

  @Test
  void wrongArgumentsAreRefusedWithoutBeingRepeated() throws Exception {
    write("* A\n");
    for (List<String> wrong :
        List.of(
            List.<String>of(),
            List.of("org"),
            List.of("org", ".."),
            List.of("org", "../MARKELSE.org"),
            List.of("org", "MARKFILE.org", "--limit", "0"),
            List.of("org", "MARKFILE.org", "--limit"),
            List.of("org", "MARKFILE.org", "--MARKOPTION", "1"),
            List.of("org", "MARKFILE.org", "MARKMORE"))) {
      assertEquals(2, run(wrong.toArray(String[]::new)), wrong::toString);
    }
    assertEquals("", out.toString(StandardCharsets.UTF_8));
    assertNoMark();
  }

  private void assertLine(String start, String end, int index) {
    String line = lines().get(index);
    assertTrue(line.matches(".{42}  sha256 [0-9a-f]{12}  .*"), line);
    assertTrue(line.startsWith(start), line);
    assertTrue(line.endsWith("  " + end), line);
  }

  private void assertNoMark() {
    assertFalse(out.toString(StandardCharsets.UTF_8).contains("MARK"));
    assertFalse(err.toString(StandardCharsets.UTF_8).contains("MARK"));
  }

  private int run(String... arguments) {
    return HistoryCommand.run(
        List.of(arguments),
        new HistoryCommand.Surroundings(
            base,
            builder -> {
              isolate(builder);
              return builder.start();
            },
            () -> NOW),
        stream(out),
        stream(err));
  }

  private static PrintStream stream(ByteArrayOutputStream bytes) {
    return new PrintStream(bytes, true, StandardCharsets.UTF_8);
  }

  private List<String> lines() {
    return out.toString(StandardCharsets.UTF_8).lines().toList();
  }

  private void write(String text) throws IOException {
    Files.writeString(org.resolve("MARKFILE.org"), text);
  }

  private static List<Path> files(Path directory) throws IOException {
    try (var files = Files.walk(directory)) {
      return files.sorted().toList();
    }
  }

  /** Returns the commit. */
  private String commit(String date) throws Exception {
    git("add", "--all");
    git(
        "-c",
        "user.name=MARKAUTHOR",
        "-c",
        "user.email=MARKMAIL@example.invalid",
        "commit",
        "--quiet",
        "--date=" + date,
        "--message=MARKSUBJECT");
    return git("rev-parse", "HEAD");
  }

  /** The child knows nothing of the machine: an empty home, and no repository above. */
  private void isolate(ProcessBuilder builder) {
    Map<String, String> environment = builder.environment();
    String path = Objects.requireNonNullElse(System.getenv("PATH"), "/usr/bin:/bin");
    environment.clear();
    Optional.ofNullable(System.getenv("SystemRoot"))
        .ifPresent(root -> environment.put("SystemRoot", root));
    String empty = base.resolve("empty-config").toString();
    environment.putAll(
        Map.of(
            "PATH",
            path,
            "HOME",
            base.resolve("home").toString(),
            "GIT_CONFIG_GLOBAL",
            empty,
            "GIT_CONFIG_SYSTEM",
            empty,
            "GIT_CEILING_DIRECTORIES",
            base.toString(),
            "LC_ALL",
            "C"));
  }

  private String git(String... arguments) throws Exception {
    List<String> command = new ArrayList<>(List.of("git"));
    command.addAll(List.of(arguments));
    ProcessBuilder builder =
        new ProcessBuilder(command).directory(org.toFile()).redirectErrorStream(true);
    isolate(builder);
    Process process = builder.start();
    process.getOutputStream().close();
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertEquals(0, process.waitFor(), output);
    return output.strip();
  }
}
