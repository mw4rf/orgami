package orgami.oracle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What Org sees in one file: a dump of the syntax family, in the format described in {@code
 * oracle/README.md}. {@link SyntaxSource} finds the dumps.
 *
 * @param source path of the dumped file, below {@code oracle/cases/syntax}, or below the repository
 *     when it starts with {@code fixtures/}
 * @param profile name of the preferences under which Org read the file
 * @param active active keywords in force in the file, from the profile or from its own lines
 * @param done done keywords in force in the file
 * @param elements elements before the first headline; empty for the demonstration file, which has
 *     no such lines
 * @param headlines headlines in document order
 */
public record SyntaxDump(
    String source,
    String profile,
    List<String> active,
    List<String> done,
    List<Element> elements,
    List<Headline> headlines) {

  /**
   * One headline, as Org's parser {@code org-element} reads it.
   *
   * <p>The commands that edit a headline read it in another way, {@code org-heading-components}.
   * {@code components} holds the values that this reader gives differently, by field name: {@code
   * level}, {@code keyword}, {@code priority}, {@code title}, {@code tags}; an empty value means
   * that it finds none. In particular, the parser leaves out of {@code title} the text before a
   * priority cookie and the word {@code COMMENT}, so the title as written is {@code
   * components().getOrDefault("title", title())}.
   *
   * @param level number of stars
   * @param line line number in the file, from 1
   * @param keyword TODO keyword
   * @param priority letter or number of the priority cookie
   * @param comment whether the title starts with the word {@code COMMENT}
   * @param title title, without the parts above and without surrounding white space
   * @param tags tags on this line, as written and in order; {@code :a::b:} gives an empty one
   * @param planning raw timestamps, by {@code CLOSED}, {@code DEADLINE} or {@code SCHEDULED}; not
   *     in the order of the file
   * @param properties keys of the property drawer as written, repeated ones included; empty when
   *     there is no property drawer
   * @param components see above
   * @param objects objects of the title; empty for the demonstration file, like {@code elements}
   * @param elements elements of the body in document order, a container before its contents
   */
  public record Headline(
      int level,
      int line,
      Optional<String> keyword,
      Optional<String> priority,
      boolean comment,
      String title,
      List<String> tags,
      Map<String, String> planning,
      Optional<List<String>> properties,
      Map<String, String> components,
      List<InlineObject> objects,
      List<Element> elements) {}

  /**
   * An element: its {@code org-element} type, its first and its last line that is not blank.
   *
   * @param objects objects of a paragraph or of a verse block
   */
  public record Element(String type, int firstLine, int lastLine, List<InlineObject> objects) {}

  /**
   * An object: its {@code org-element} type, its first and its last character, blanks after it
   * excluded. An object comes before those inside it.
   *
   * @param link form, type and path of a link, as in the dump
   */
  public record InlineObject(String type, Place first, Place last, Optional<String> link) {}

  /** A line and a column, both from 1; a column counts characters, not UTF-16 units. */
  public record Place(int line, int column) {}

  private static final Pattern FIELD = Pattern.compile("([A-Za-z-]+):(?: (.+))?");
  private static final Pattern ELEMENT =
      Pattern.compile("([a-z-]+) ([1-9]\\d{0,8})-([1-9]\\d{0,8})");
  private static final Pattern OBJECT =
      Pattern.compile(
          "([a-z-]+) ([1-9]\\d{0,8}):([1-9]\\d{0,8})-([1-9]\\d{0,8}):([1-9]\\d{0,8})"
              + "(?: ((?:bracket|angle|plain) [^ ]+ .*))?",
          Pattern.DOTALL);
  private static final Pattern ESCAPE = Pattern.compile("\\\\(?:(\\\\)|u([0-9a-f]{4})|)");
  private static final List<String> PLANNING = List.of("CLOSED", "DEADLINE", "SCHEDULED");
  private static final String COMPONENTS = "components-";

  /**
   * Reads a dump.
   *
   * @throws IllegalArgumentException if {@code text} is not one; the message gives the line number,
   *     not the content
   */
  public static SyntaxDump parse(String text) {
    Reader reader = new Reader(text);
    String source = reader.required("source");
    String profile = reader.required("profile");
    List<String> active = words(reader.required("active"));
    List<String> done = words(reader.required("done"));
    List<Element> elements = reader.elements();
    List<Headline> headlines = new ArrayList<>();
    while (reader.blankLine()) {
      headlines.add(headline(reader));
    }
    reader.end();
    return new SyntaxDump(source, profile, active, done, elements, List.copyOf(headlines));
  }

  private static Headline headline(Reader reader) {
    int level = reader.number("headline");
    int line = reader.number("line");
    Optional<String> keyword = reader.optional("keyword");
    Optional<String> priority = reader.optional("priority");
    boolean comment = reader.optional("comment").isPresent();
    String title = reader.required("title");
    List<String> tags = reader.tagGroup("tags").map(SyntaxDump::tags).orElse(List.of());
    Map<String, String> planning = new LinkedHashMap<>();
    for (String name : PLANNING) {
      reader.optional(name).ifPresent(stamp -> planning.put(name, stamp));
    }
    Optional<List<String>> properties = reader.optional("properties").map(SyntaxDump::words);
    Map<String, String> components = new LinkedHashMap<>();
    for (String name : List.of("level", "keyword", "priority", "title", "tags")) {
      reader.optional(COMPONENTS + name).ifPresent(value -> components.put(name, value));
    }
    return new Headline(
        level,
        line,
        keyword,
        priority,
        comment,
        title,
        tags,
        Map.copyOf(planning),
        properties,
        Map.copyOf(components),
        reader.objects(),
        reader.elements());
  }

  private static List<String> words(String value) {
    return value.isEmpty() ? List.of() : List.of(value.split(" ", -1));
  }

  private static List<String> tags(String value) {
    return List.copyOf(Arrays.asList(value.substring(1, value.length() - 1).split(":", -1)));
  }

  /** The lines of a dump, whose fields come in a fixed order. */
  private static final class Reader {
    private final String[] lines;
    private int next;

    Reader(String text) {
      if (!text.endsWith("\n")) {
        throw new IllegalArgumentException("the last line is not terminated");
      }
      // Only line feeds separate lines, so String.lines() would accept too much.
      lines = text.substring(0, text.length() - 1).split("\n", -1);
      while (next < lines.length && lines[next].startsWith("#")) {
        next++;
      }
    }

    Optional<String> optional(String name) {
      if (next == lines.length) {
        return Optional.empty();
      }
      Matcher field = FIELD.matcher(lines[next]);
      if (!field.matches() || !field.group(1).equals(name)) {
        return Optional.empty();
      }
      String value = field.group(2) == null ? "" : unescape(field.group(2));
      next++;
      return Optional.of(value);
    }

    String required(String name) {
      return optional(name).orElseThrow(() -> failure("expected the field " + name));
    }

    int number(String name) {
      String value = required(name);
      if (!value.matches("[1-9][0-9]{0,8}")) {
        throw failureAbove(name + " is not a positive number");
      }
      return Integer.parseInt(value);
    }

    Optional<String> tagGroup(String name) {
      Optional<String> value = optional(name);
      if (value.isPresent() && !value.get().matches(":.*:")) {
        throw failureAbove("not a tag group");
      }
      return value;
    }

    List<Element> elements() {
      List<Element> elements = new ArrayList<>();
      Optional<String> value;
      while ((value = optional("element")).isPresent()) {
        Matcher element = ELEMENT.matcher(value.get());
        if (!element.matches()) {
          throw failureAbove("not an element");
        }
        elements.add(
            new Element(
                element.group(1),
                Integer.parseInt(element.group(2)),
                Integer.parseInt(element.group(3)),
                objects()));
      }
      return List.copyOf(elements);
    }

    List<InlineObject> objects() {
      List<InlineObject> objects = new ArrayList<>();
      Optional<String> value;
      while ((value = optional("object")).isPresent()) {
        Matcher object = OBJECT.matcher(value.get());
        if (!object.matches() || object.group(1).equals("link") != (object.group(6) != null)) {
          throw failureAbove("not an object");
        }
        objects.add(
            new InlineObject(
                object.group(1),
                place(object, 2),
                place(object, 4),
                Optional.ofNullable(object.group(6))));
      }
      return List.copyOf(objects);
    }

    private static Place place(Matcher object, int group) {
      return new Place(
          Integer.parseInt(object.group(group)), Integer.parseInt(object.group(group + 1)));
    }

    /** Skips the blank line that starts a headline, if there is one. */
    boolean blankLine() {
      boolean blank = next < lines.length && lines[next].isEmpty();
      if (blank) {
        next++;
      }
      return blank;
    }

    void end() {
      if (next < lines.length) {
        throw failure("unknown field, or field out of order");
      }
    }

    private String unescape(String value) {
      return ESCAPE
          .matcher(value)
          .replaceAll(escape -> {
            if (escape.group(1) != null) {
              return Matcher.quoteReplacement("\\");
            }
            if (escape.group(2) == null) {
              throw failure("unknown escape");
            }
            return Matcher.quoteReplacement(
                String.valueOf((char) Integer.parseInt(escape.group(2), 16)));
          });
    }

    private IllegalArgumentException failure(String problem) {
      return new IllegalArgumentException("line " + (next + 1) + ": " + problem);
    }

    private IllegalArgumentException failureAbove(String problem) {
      return new IllegalArgumentException("line " + next + ": " + problem);
    }
  }
}
