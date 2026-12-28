package orgami.oracle;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * An Org file whose headlines Emacs dumped: a fixture, or a case of {@code oracle/cases/syntax}.
 *
 * @param name path below {@code oracle/cases/syntax}, or below the repository when it starts with
 *     {@code fixtures/}; separated by {@code /}
 */
public record SyntaxSource(String name) {
  private static final String FIXTURES = "fixtures/";
  private static final String DUMP = ".headlines";

  /** Returns every source, whether or not its dump exists. */
  public static List<SyntaxSource> all() throws IOException {
    List<SyntaxSource> sources = new ArrayList<>();
    for (String name : files(repository().resolve(FIXTURES), ".org")) {
      sources.add(new SyntaxSource(FIXTURES + name));
    }
    for (String name : files(directory(), ".org")) {
      sources.add(new SyntaxSource(name));
    }
    return sources;
  }

  /** Returns the names of the sources that have a dump, whether or not they exist. */
  static List<String> dumped() throws IOException {
    return files(directory(), DUMP).stream()
        .map(name -> name.substring(0, name.length() - DUMP.length()))
        .toList();
  }

  /** Returns the path of the Org file. */
  public Path file() {
    return (name.startsWith(FIXTURES) ? repository() : directory()).resolve(name);
  }

  /** Returns the path of the dump. */
  public Path dumpFile() {
    return directory().resolve(name + DUMP);
  }

  /** Returns the committed dump. */
  public SyntaxDump dump() throws IOException {
    return SyntaxDump.parse(Files.readString(dumpFile()));
  }

  @Override
  public String toString() {
    return name;
  }

  private static Path directory() {
    return OracleFiles.directory().resolve(OracleFiles.SYNTAX);
  }

  private static Path repository() {
    return OracleFiles.directory().getParent();
  }

  private static List<String> files(Path root, String extension) throws IOException {
    try (Stream<Path> files = Files.walk(root)) {
      return files
          .filter(Files::isRegularFile)
          .map(file -> root.relativize(file).toString().replace('\\', '/'))
          .filter(name -> name.endsWith(extension))
          .sorted()
          .toList();
    }
  }
}
