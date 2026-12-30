package orgami.engine.oracle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What the attachments and the images of a workspace are in Emacs: a dump {@code *.attachments} of
 * {@code oracle/cases/attachments}, in the format of {@code oracle/README.md}.
 *
 * @param variables the default values of the options of Org
 */
public record AttachmentsDump(String name, Map<String, String> variables, List<Seen> files) {
  /** What stands for the home directory of Emacs: the workspaces are in the same place below it. */
  public static final Path HOME =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.oracle.directory")))
          .toAbsolutePath()
          .resolve("cases");

  private static final Path DIRECTORY = HOME.resolve("attachments");
  private static final String EXTENSION = ".attachments";
  private static final Pattern LINK = Pattern.compile("link: (\\d+):(\\d+) (\\w+) (\\S+) (.*)");

  /** A file, and whether Org shows its images when it is opened. */
  public record Seen(Path path, boolean shown, List<Linked> links) {}

  /**
   * A link.
   *
   * @param line from 1
   * @param column from 1, in code points
   * @param said the other lines: {@code attached}, {@code inherited}, {@code store}, {@code image}
   *     and {@code width}
   */
  public record Linked(int line, int column, String type, String path, Map<String, String> said) {
    public String place() {
      return line + ":" + column;
    }

    public Optional<String> said(String field) {
      return Optional.ofNullable(said.get(field));
    }
  }

  public static List<AttachmentsDump> all() {
    try (Stream<Path> files = Files.list(DIRECTORY)) {
      return files
          .map(file -> file.getFileName().toString())
          .filter(file -> file.endsWith(EXTENSION))
          .sorted()
          .map(file -> read(file.substring(0, file.length() - EXTENSION.length())))
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static AttachmentsDump read(String name) {
    Path root = DIRECTORY.resolve(name);
    List<List<String>> blocks =
        Arrays.stream(text(DIRECTORY.resolve(name + EXTENSION)).split("\n\n"))
            .map(block -> List.of(block.split("\n")))
            .toList();
    List<Seen> files = new ArrayList<>();
    for (List<String> block : blocks.subList(1, blocks.size())) {
      Matcher link = LINK.matcher(block.getFirst());
      Map<String, String> said = fields(block.subList(1, block.size()));
      if (link.matches()) {
        files
            .getLast()
            .links()
            .add(
                new Linked(
                    Integer.parseInt(link.group(1)),
                    Integer.parseInt(link.group(2)),
                    link.group(4),
                    link.group(5),
                    said));
      } else {
        Path path = root.resolve(fields(block).get("file"));
        files.add(new Seen(path, said.get("images").equals("shown"), new ArrayList<>()));
      }
    }
    return new AttachmentsDump(
        name, fields(blocks.getFirst().subList(1, blocks.getFirst().size())), files);
  }

  private static Map<String, String> fields(List<String> lines) {
    Map<String, String> fields = new HashMap<>();
    for (String line : lines) {
      int colon = line.indexOf(": ");
      fields.put(line.substring(0, colon), line.substring(colon + 2));
    }
    return fields;
  }

  private static String text(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public String toString() {
    return name;
  }
}
