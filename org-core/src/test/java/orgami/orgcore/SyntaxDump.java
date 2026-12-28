package orgami.orgcore;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Utf8;

/**
 * What Emacs reads in an Org file: a small reader of the dumps of {@code oracle/cases/syntax}, in
 * the format of {@code oracle/README.md}.
 *
 * @param name path below that directory, which starts with {@code fixtures/} for a fixture
 * @param elements the elements before the first headline
 */
public record SyntaxDump(
    String name, SyntaxSettings settings, List<String> elements, List<Headline> headlines) {
  private static final Path DIRECTORY =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.syntax.directory")));
  private static final String FIXTURES = "fixtures/";
  private static final String EXTENSION = ".headlines";
  private static final Pattern ESCAPE = Pattern.compile("\\\\(?:(\\\\)|u([0-9a-f]{4}))");

  /**
   * One headline.
   *
   * @param line line number, from 1
   * @param fields the values by name, except those of the repeated field {@code element}
   * @param elements the elements of the body, each {@code type first-last}
   */
  public record Headline(int line, Map<String, String> fields, List<String> elements) {
    public Optional<String> field(String name) {
      return Optional.ofNullable(fields.get(name));
    }
  }

  /** Returns every dump, fixtures included. */
  public static List<SyntaxDump> all() {
    try (Stream<Path> files = Files.walk(DIRECTORY)) {
      return files
          .map(file -> DIRECTORY.relativize(file).toString().replace('\\', '/'))
          .filter(file -> file.endsWith(EXTENSION))
          .sorted()
          .map(file -> read(file.substring(0, file.length() - EXTENSION.length())))
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Returns the dumps that have element lines: those of the synthetic cases. */
  public static List<SyntaxDump> withElements() {
    return all().stream().filter(dump -> !dump.name.startsWith(FIXTURES)).toList();
  }

  /** Returns the text that Emacs read. */
  public SourceText source() {
    if (name.startsWith(FIXTURES)) {
      return Fixtures.source(name.substring(FIXTURES.length() - 1));
    }
    try {
      return switch (Utf8.decode(Files.readAllBytes(DIRECTORY.resolve(name)))) {
        case Utf8.Decoded.Valid(SourceText source) -> source;
        case Utf8.Decoded.Invalid(int offset) ->
            throw new IllegalStateException(name + ": invalid UTF-8 at byte " + offset);
      };
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static SyntaxDump read(String name) {
    String text;
    try {
      text = Files.readString(DIRECTORY.resolve(name + EXTENSION));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    Block header = null;
    List<Headline> headlines = new ArrayList<>();
    for (String block : text.split("\n\n")) {
      Block read = Block.read(block);
      if (header == null) {
        header = read;
      } else {
        int line = Integer.parseInt(read.fields.get("line"));
        headlines.add(new Headline(line, read.fields, read.elements));
      }
    }
    Set<String> keywords = new HashSet<>();
    for (String kind : List.of("active", "done")) {
      keywords.addAll(List.of(header.fields.get(kind).split(" ")));
    }
    return new SyntaxDump(
        name, new SyntaxSettings(keywords), header.elements, List.copyOf(headlines));
  }

  @Override
  public String toString() {
    return name;
  }

  private record Block(Map<String, String> fields, List<String> elements) {
    static Block read(String text) {
      Map<String, String> fields = new HashMap<>();
      List<String> elements = new ArrayList<>();
      for (String line : text.split("\n")) {
        if (line.startsWith("#")) {
          continue;
        }
        String[] parts = line.split(":", 2);
        String value = parts[1].isEmpty() ? "" : unescape(parts[1].substring(1));
        if (parts[0].equals("element")) {
          elements.add(value);
        } else {
          fields.put(parts[0], value);
        }
      }
      return new Block(fields, elements);
    }

    private static String unescape(String value) {
      return ESCAPE
          .matcher(value)
          .replaceAll(escape ->
              escape.group(1) != null
                  ? "\\\\"
                  : String.valueOf((char) Integer.parseInt(escape.group(2), 16)));
    }
  }
}
