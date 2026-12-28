package orgami.oracle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the entries of one file mean to Org: a dump {@code *.entries} of the agenda family, in the
 * format described in {@code oracle/README.md}. {@link AgendaRun} finds the dumps.
 *
 * @param source path of the dumped file, below {@code oracle/cases/agenda}, or below the repository
 *     when it starts with {@code fixtures/}
 * @param profile name of the preferences under which Org read the file
 * @param settings Org variables whose value in the file is not Org's default, in Lisp notation; the
 *     keywords are not among them
 * @param active active keywords in force in the file; a keyword of two sequences is there twice
 * @param done done keywords in force in the file
 * @param sequences the sequences, in the order in which Org considers them
 * @param logMarks logging marks of the keywords that have one
 * @param fileTags tags of the file, before any exclusion from inheritance
 * @param offeredTags tags offered in the file, in the notation of {@code #+TAGS:}, empty when none
 * @param entries entries in document order
 */
public record EntriesDump(
    String source,
    String profile,
    Map<String, String> settings,
    List<String> active,
    List<String> done,
    List<Sequence> sequences,
    List<LogMark> logMarks,
    List<String> fileTags,
    String offeredTags,
    List<Entry> entries) {

  /**
   * A keyword sequence as written in its line. Whether a keyword counts as done is told by {@link
   * EntriesDump#done()}: it also depends on the other sequences.
   *
   * @param type {@code sequence} or {@code type}
   * @param active keywords before the bar
   * @param done keywords after the bar, or the last keyword when there is no bar
   */
  public record Sequence(String type, List<String> active, List<String> done) {}

  /**
   * What Org records when a state is entered and left: {@code none}, {@code time}, {@code note}.
   */
  public record LogMark(String keyword, String enter, String leave) {}

  /**
   * One entry.
   *
   * @param line line of the headline, from 1
   * @param keyword TODO keyword
   * @param done whether the keyword is a done one
   * @param category category, inherited or not; {@code ???} when Org finds none
   * @param priority value used to sort, 1000 × (lowest − priority)
   * @param tags tags of the headline itself
   * @param inheritedTags tags inherited from the file, then from the ancestors, without those of
   *     {@code tags}
   * @param archived whether the entry or an ancestor has the tag {@code ARCHIVE}
   * @param commented whether the entry or an ancestor is commented
   * @param properties the properties that the run asks for and that have a value
   */
  public record Entry(
      int line,
      Optional<String> keyword,
      boolean done,
      String category,
      int priority,
      List<String> tags,
      List<String> inheritedTags,
      boolean archived,
      boolean commented,
      Map<String, Property> properties) {}

  /**
   * A property, inherited only when it is declared inheritable.
   *
   * @param line line of the headline that holds it, 0 when it comes from the file
   * @param value its value, never written for a fixture, where it is empty
   */
  public record Property(int line, String value) {}

  private static final Pattern PROPERTY = Pattern.compile("(\\S+) (0|[1-9]\\d{0,8})(?: (.*))?");

  /**
   * Reads a dump.
   *
   * @throws IllegalArgumentException if {@code text} is not one; the message gives the line number,
   *     not the content
   */
  public static EntriesDump parse(String text) {
    DumpReader reader = new DumpReader(text);
    String source = reader.required("source");
    String profile = reader.required("profile");
    Map<String, String> settings = reader.settings();
    List<String> active = DumpReader.words(reader.required("active"));
    List<String> done = DumpReader.words(reader.required("done"));
    List<Sequence> sequences = new ArrayList<>();
    Optional<String> value;
    while ((value = reader.optional("sequence")).isPresent()) {
      List<String> words = DumpReader.words(value.get());
      int bar = words.indexOf("|");
      reader.require(bar > 0, "not a sequence");
      sequences.add(
          new Sequence(words.get(0), words.subList(1, bar), words.subList(bar + 1, words.size())));
    }
    List<LogMark> logMarks = new ArrayList<>();
    while ((value = reader.optional("log")).isPresent()) {
      List<String> words = DumpReader.words(value.get());
      reader.require(words.size() == 3, "not a logging mark");
      logMarks.add(new LogMark(words.get(0), words.get(1), words.get(2)));
    }
    List<String> fileTags = reader.tags("file-tags");
    String offeredTags = reader.optional("offered-tags").orElse("");
    List<Entry> entries = new ArrayList<>();
    while (reader.blankLine()) {
      entries.add(entry(reader));
    }
    reader.end();
    return new EntriesDump(
        source,
        profile,
        settings,
        active,
        done,
        List.copyOf(sequences),
        List.copyOf(logMarks),
        fileTags,
        offeredTags,
        List.copyOf(entries));
  }

  private static Entry entry(DumpReader reader) {
    String line = reader.required("entry");
    int number = reader.convert(() -> Integer.parseInt(line));
    Optional<String> keyword = reader.optional("keyword");
    Optional<String> state = reader.optional("state");
    reader.require(
        state.isPresent() == keyword.isPresent()
            && state.map(s -> s.equals("active") || s.equals("done")).orElse(true),
        "a keyword and its state go together");
    String category = reader.required("category");
    String priority = reader.required("priority");
    int priorityValue = reader.convert(() -> Integer.parseInt(priority));
    List<String> tags = reader.tags("tags");
    List<String> inheritedTags = reader.tags("inherited-tags");
    boolean archived = reader.flag("archived");
    boolean commented = reader.flag("commented");
    Map<String, Property> properties = new LinkedHashMap<>();
    Optional<String> value;
    while ((value = reader.optional("property")).isPresent()) {
      Matcher property = PROPERTY.matcher(value.get());
      reader.require(property.matches(), "not a property");
      properties.put(
          property.group(1),
          new Property(
              Integer.parseInt(property.group(2)),
              property.group(3) == null ? "" : property.group(3)));
    }
    return new Entry(
        number,
        keyword,
        state.equals(Optional.of("done")),
        category,
        priorityValue,
        tags,
        inheritedTags,
        archived,
        commented,
        Map.copyOf(properties));
  }
}
