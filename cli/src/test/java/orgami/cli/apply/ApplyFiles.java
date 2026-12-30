package orgami.cli.apply;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/** A directory of Org files, and the command run on it. */
final class ApplyFiles {
  /** That of the oracle. */
  static final Instant NOW = Instant.parse("2024-02-29T14:05:00Z");

  final Path place;
  final Path home;
  final Path org;

  /** Outside the files, and not there yet. */
  final Path data;

  String out = "";
  String err = "";

  ApplyFiles(Path place) throws IOException {
    // A temporary directory may be reached through a link, which the command resolves.
    this.place = place.toRealPath();
    this.home = this.place.resolve("home");
    this.org = home.resolve("oracle");
    this.data = this.place.resolve("data");
    Files.createDirectories(org);
  }

  void write(String name, String text) throws IOException {
    Files.writeString(org.resolve(name), text);
  }

  String read(String name) throws IOException {
    return Files.readString(org.resolve(name));
  }

  /** Runs the command on the directory, and returns its status. */
  int run(String... words) {
    List<String> arguments = new ArrayList<>(List.of(org.toString()));
    arguments.addAll(Arrays.asList(words));
    return runAsWritten(arguments);
  }

  int runAsWritten(List<String> arguments) {
    var output = new ByteArrayOutputStream();
    var errors = new ByteArrayOutputStream();
    int status =
        ApplyCommand.run(
            arguments,
            new ApplyCommand.Surroundings(place, home, Clock.fixed(NOW, ZoneOffset.UTC)),
            new PrintStream(output, true, StandardCharsets.UTF_8),
            new PrintStream(errors, true, StandardCharsets.UTF_8));
    out = lines(output);
    err = lines(errors);
    return status;
  }

  /** What is printed has the line ends of the system. */
  private static String lines(ByteArrayOutputStream printed) {
    return printed.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
  }

  int runAndWrite(String... words) {
    return run(with(words, "--write", "--data", data.toString()));
  }

  static String[] with(String[] words, String... more) {
    return Stream.concat(Arrays.stream(words), Arrays.stream(more)).toArray(String[]::new);
  }

  /** Requires that a dry run ends so, and that nothing in the whole place has changed. */
  void assertDryRun(int status, String... words) throws IOException {
    Map<String, String> before = state();
    int found = run(words);
    assertEquals(status, found, () -> out + err);
    assertEquals(before, state(), "a dry run changes nothing and creates nothing");
  }

  /** Returns everything in the place with its content and its time of modification. */
  Map<String, String> state() throws IOException {
    Map<String, String> state = new TreeMap<>();
    try (Stream<Path> tree = Files.walk(place)) {
      for (Path path : tree.toList()) {
        String content =
            Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                ? new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1)
                : "";
        state.put(
            place.relativize(path).toString(),
            Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS) + content);
      }
    }
    return state;
  }

  /** Returns the text of every file of the directory. */
  Map<String, String> texts() throws IOException {
    return texts(org);
  }

  static Map<String, String> texts(Path directory) throws IOException {
    Map<String, String> texts = new TreeMap<>();
    try (Stream<Path> tree = Files.list(directory)) {
      for (Path file : tree.filter(Files::isRegularFile).toList()) {
        texts.put(file.getFileName().toString(), Files.readString(file));
      }
    }
    return texts;
  }
}
