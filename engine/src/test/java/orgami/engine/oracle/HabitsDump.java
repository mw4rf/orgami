package orgami.engine.oracle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The habits of one file with their consistency graphs: a dump {@code *.habits} of {@code
 * oracle/cases/agenda}, in the format of {@code oracle/README.md}. As in {@link EntriesDump} it is
 * kept as lines, so that nothing in a dump can be overlooked.
 *
 * @param reading the file and the settings of the run
 * @param habits the lines of each habit; of a refusal without its reason, which orgami does not
 *     tell
 */
public record HabitsDump(EntriesDump reading, List<List<String>> habits) {
  private static final Path DIRECTORY =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.agenda.directory")));
  private static final String EXTENSION = ".habits";

  /** Returns the dump of each {@code *.habits} file. */
  public static List<HabitsDump> all() {
    try (Stream<Path> files = Files.walk(DIRECTORY)) {
      return files
          .map(file -> DIRECTORY.relativize(file).toString().replace('\\', '/'))
          .filter(file -> file.endsWith(EXTENSION))
          .sorted()
          .map(HabitsDump::read)
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static HabitsDump read(String name) {
    List<List<String>> blocks;
    try {
      blocks =
          Arrays.stream(Files.readString(DIRECTORY.resolve(name)).split("\n\n"))
              .map(block ->
                  Arrays.stream(block.split("\n"))
                      .filter(line -> !line.startsWith("#"))
                      .map(line -> line.startsWith("refused: ") ? "refused" : line)
                      .toList())
              .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<String> header = blocks.getFirst();
    String source = EntriesDump.field(header, "source").orElseThrow();
    String suffix = name.substring(source.length(), name.length() - EXTENSION.length());
    return new HabitsDump(
        new EntriesDump(
            name,
            source,
            AgendaDump.settings(source, suffix, ":habits "),
            Optional.empty(),
            header,
            List.of()),
        blocks.subList(1, blocks.size()));
  }

  public LocalDate today() {
    return LocalDate.parse(
        EntriesDump.field(reading.header(), "now").orElseThrow().substring(0, 10));
  }

  @Override
  public String toString() {
    return reading.name();
  }
}
