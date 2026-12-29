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
 * @param objects the objects in their texts
 */
public record SyntaxDump(
    String name,
    SyntaxSettings settings,
    List<String> elements,
    List<String> objects,
    List<Headline> headlines) {
  private static final Path DIRECTORY =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.syntax.directory")));
  private static final String FIXTURES = "fixtures/";
  private static final String DEMO = FIXTURES + "demo/";
  private static final String EXTENSION = ".headlines";
  private static final Pattern ESCAPE = Pattern.compile("\\\\(?:(\\\\)|u([0-9a-f]{4}))");

  /**
   * One headline.
   *
   * @param line line number, from 1
   * @param fields the values by name, except those of the repeated fields {@code element} and
   *     {@code object}
   * @param elements the elements of the body, each {@code type first-last}
   * @param objects the objects of the title and of the body, in text order
   */
  public record Headline(
      int line, Map<String, String> fields, List<String> elements, List<String> objects) {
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

  /** Returns the dumps that have element and object lines: all but that of the demonstration. */
  public static List<SyntaxDump> withElements() {
    return all().stream().filter(dump -> !dump.name.startsWith(DEMO)).toList();
  }

  /** Returns the values of a list of {@code vocabulary.txt}: ranges of characters, or names. */
  public static List<String> vocabulary(String kind) {
    try {
      return Files.readAllLines(DIRECTORY.resolve("vocabulary.txt")).stream()
          .filter(line -> line.startsWith(kind + ": "))
          .map(line -> line.substring(kind.length() + 2))
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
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
        headlines.add(new Headline(line, read.fields, read.elements, read.objects));
      }
    }
    Set<String> keywords = new HashSet<>();
    for (String kind : List.of("active", "done")) {
      keywords.addAll(List.of(header.fields.get(kind).split(" ")));
    }
    return new SyntaxDump(
        name,
        new SyntaxSettings(keywords),
        header.elements,
        header.objects,
        List.copyOf(headlines));
  }

  @Override
  public String toString() {
    return name;
  }

  private record Block(Map<String, String> fields, List<String> elements, List<String> objects) {
    static Block read(String text) {
      Map<String, String> fields = new HashMap<>();
      List<String> elements = new ArrayList<>();
      List<String> objects = new ArrayList<>();
      for (String line : text.split("\n")) {
        if (line.startsWith("#")) {
          continue;
        }
        String[] parts = line.split(":", 2);
        String value = parts[1].isEmpty() ? "" : unescape(parts[1].substring(1));
        if (parts[0].equals("element")) {
          elements.add(value);
        } else if (parts[0].equals("object")) {
          objects.add(value);
        } else {
          fields.put(parts[0], value);
        }
      }
      return new Block(fields, elements, objects);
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
