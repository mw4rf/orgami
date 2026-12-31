package orgami.engine.oracle;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.preferences.AgendaPreferences;
import orgami.engine.preferences.LogRecordKind;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;

/**
 * What the agenda of Emacs lists for some days of one file: a dump {@code *.agenda} of {@code
 * oracle/cases/agenda}, in the format of {@code oracle/README.md}. As in {@link EntriesDump} it is
 * kept as lines, so that nothing in a dump can be overlooked.
 *
 * @param reading the file and the settings of the run
 * @param days the lines {@code day:}, {@code item:} and {@code text:}, without the empty lines
 *     between days
 */
public record AgendaDump(EntriesDump reading, List<String> days) {
  private static final Path DIRECTORY =
      Path.of(Objects.requireNonNull(System.getProperty("orgami.agenda.directory")));
  private static final String EXTENSION = ".agenda";

  /** The time of day of a diary line, which is not in a timestamp. */
  private static final Pattern SHOWN_TIME =
      Pattern.compile("(?<![0-9:])[0-9]{1,2}(:[0-9]{2}(-[0-9:]+)?|am) *(?![^\\[]*\\])");

  /** Returns the dump of each {@code *.agenda} file. */
  public static List<AgendaDump> all() {
    try (Stream<Path> files = Files.walk(DIRECTORY)) {
      return files
          .map(file -> DIRECTORY.relativize(file).toString().replace('\\', '/'))
          .filter(file -> file.endsWith(EXTENSION))
          .sorted()
          .map(AgendaDump::read)
          .toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static AgendaDump read(String name) {
    List<String> header = new ArrayList<>();
    List<String> days = new ArrayList<>();
    for (String line : text(name).split("\n")) {
      if (line.startsWith("day:") || line.startsWith("item:") || line.startsWith("text:")) {
        days.add(line);
      } else if (!line.isEmpty() && !line.startsWith("#")) {
        header.add(line);
      }
    }
    String source = EntriesDump.field(header, "source").orElseThrow();
    String suffix = name.substring(source.length(), name.length() - EXTENSION.length());
    EntriesDump reading =
        new EntriesDump(
            name, source, settings(source, suffix, ":first "), Optional.empty(), header, List.of());
    return new AgendaDump(reading, List.copyOf(days));
  }

  public OrgFile file() {
    return reading.file();
  }

  public Preferences preferences() {
    return reading.preferences();
  }

  /** Returns the agenda settings of the run, with its log mode, which is no setting there. */
  public AgendaPreferences agendaPreferences() {
    return preferences()
        .agenda()
        .withLogMode(
            logMode().stream()
                .map(kind -> LogRecordKind.valueOf(kind.toUpperCase(Locale.ROOT)))
                .collect(Collectors.toSet()));
  }

  public LocalDate today() {
    return LocalDate.parse(field("now").substring(0, 10));
  }

  public LocalDate first() {
    return LocalDate.parse(field("first"));
  }

  public int length() {
    return Integer.parseInt(field("days"));
  }

  /** Returns the kinds of log records asked for, none when log mode is off. */
  public List<String> logMode() {
    return EntriesDump.field(reading.header(), "log-mode")
        .map(kinds -> List.of(kinds.split(" ")))
        .orElse(List.of());
  }

  private String field(String name) {
    return EntriesDump.field(reading.header(), name).orElseThrow();
  }

  @Override
  public String toString() {
    return reading.name();
  }

  /**
   * Returns the line {@code text:} for the text of a diary line. Emacs shows the time of day and
   * the tags apart, and says when there is nothing to show.
   */
  public static String textLine(String text) {
    String shown = SHOWN_TIME.matcher(text).replaceFirst("").replaceFirst(" +:tag:$", "").strip();
    return "text: "
        + (text.isEmpty() ? "SEXP entry returned empty string" : shown.replace("\t", "\\u0009"));
  }

  /**
   * Returns the lines that orgami should have, with the texts as {@link #textLine} writes them: all
   * but those of the expressions that it does not read. Emacs leaves the time of a text where it is
   * when it does not look for one there; the line {@code item:} says whether it has found it.
   */
  public List<String> comparable() {
    return hasOtherExpressions()
        ? List.of()
        : days.stream()
            .map(line -> line.replaceFirst("^(text: .*?) *(:work:)?$", "$1"))
            .map(line ->
                agendaPreferences().timeInHeadline() || !line.startsWith("text: ")
                    ? line
                    : textLine(line.substring("text: ".length())))
            .toList();
  }

  /** Returns whether the file is about the expressions that orgami does not read. */
  public boolean hasOtherExpressions() {
    return reading.source().equals("diary-refused.org");
  }

  /**
   * Returns the settings of the form of {@code runs.el} that gives a dump.
   *
   * @param key a key that only the forms of this kind of dump have
   */
  static String settings(String source, String suffix, String key) {
    String name = suffix.isEmpty() ? "" : suffix.substring(1);
    List<String> forms =
        Arrays.stream(text("runs.el").split("(?m)^ \\(:source "))
            .skip(1)
            .filter(form -> form.startsWith("\"" + source + "\"") && form.contains(key))
            .filter(form -> string(form, ":name").orElse("").equals(name))
            .toList();
    if (forms.size() != 1) {
      throw new IllegalStateException(forms.size() + " runs for " + source + suffix);
    }
    return string(forms.getFirst(), ":settings").orElse("");
  }

  private static Optional<String> string(String form, String key) {
    Matcher value = Pattern.compile(key + "\\s+\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(form);
    return value.find()
        ? Optional.of(value.group(1).replace("\\n", "\n").replace("\\\"", "\""))
        : Optional.empty();
  }

  private static String text(String name) {
    try {
      return Files.readString(DIRECTORY.resolve(name));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
