package orgami.engine.preferences;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;

/**
 * What a text must look like. The rules on words that are written into Org files are those of Org's
 * own regular expressions (Org 9.8.7): another text would be read back as something else.
 *
 * @param expected completes "expected …"
 */
record TextRule(Phrase expected, Predicate<String> accepts) {
  TextRule(Kind expected, Predicate<String> accepts) {
    this(Phrase.of(expected), accepts);
  }

  static final TextRule ANY = new TextRule(Kind.TEXT, text -> true);
  static final TextRule NOT_BLANK = new TextRule(Kind.TEXT_NOT_EMPTY, t -> !t.isBlank());

  static final TextRule SELECTION_KEY =
      new TextRule(
          Kind.ONE_CHARACTER,
          text -> text.codePointCount(0, text.length()) == 1 && !text.isBlank());

  static final TextRule SELECTION_KEYS = matching(Kind.CHARACTERS, "\\S+");

  /** A headline is split at spaces, and {@code (} starts the selection key of a keyword. */
  static final TextRule KEYWORD = matching(Kind.KEYWORD, "[^\\s()|]+");

  /** {@code org-tag-re}. */
  static final TextRule TAG = matching(Kind.TAG, "[\\p{IsAlphabetic}\\p{IsDigit}_@#%]+");

  /** A tag, or a star for all of them. */
  static final TextRule TAG_OR_ANY =
      new TextRule(
          Kind.TAG, text -> text.equals(ProjectPreferences.ANY) || TAG.accepts().test(text));

  /** {@code org-drawer-regexp}. */
  static final TextRule DRAWER = matching(Kind.DRAWER, "[\\p{IsAlphabetic}\\p{IsDigit}_-]+");

  static final TextRule PROPERTY = matching(Kind.PROPERTY, "\\S+");

  /** {@code org-priority-regexp}. */
  static final TextRule PRIORITY = matching(Kind.PRIORITY, "[A-Z]|[0-9]|[1-5][0-9]|6[0-4]");

  /** Two directives of {@code format} for texts; any other per cent sign is doubled. */
  static final TextRule PROPERTY_FORMAT = matching(Kind.PROPERTY_FORMAT, format("%-?[0-9]*s"));

  static final TextRule ARCHIVE_LOCATION =
      new TextRule(Kind.ARCHIVE_LOCATION, text -> text.contains("::"));

  /** Only the write gate writes Org files (plan/SAFETY.md). */
  static final TextRule EXPORT_FILE =
      new TextRule(
          Kind.EXPORT_FILE,
          text -> !text.isBlank() && !text.matches("(?is).*\\.org(_archive)?\\s*"));

  /**
   * The address of a subscription. What is wrong with one is told by {@link
   * orgami.engine.calendars.Address}, which does not quote it.
   */
  static final TextRule ADDRESS = new TextRule(Kind.WHOLE_ADDRESS, text -> true);

  static final TextRule COLOR = matching(Kind.COLOR, "#[0-9A-Fa-f]{6}");

  /** Nothing is fetched from an address that stands here. */
  static final TextRule LOCAL_PATH =
      new TextRule(
          Kind.LOCAL_PATH,
          text -> !text.isBlank() && !text.matches("(?is)\\s*[a-z][a-z0-9+.-]*://.*"));

  /**
   * The whole path of a program, on any system as the file may be shared, or nothing. Only that it
   * is no name and no folder is seen here, not whether the program is there.
   */
  static final TextRule EXECUTABLE =
      matching(Kind.ABSOLUTE_PATH, "|(~?/|[A-Za-z]:[/\\\\])([^\\x00]*[^\\x00/\\\\])");

  static final TextRule EXTENSION = new TextRule(Kind.EXTENSION, AttachPreferences::isExtension);

  static final TextRule LEAD_TIME = matching(Kind.LEAD_TIME, "[1-9][0-9]{0,3}(min|h|d|w)");
  static final TextRule TIME_OF_DAY = matching(Kind.TIME_OF_DAY, "([01][0-9]|2[0-3]):[0-5][0-9]");

  /** From one time of the day to another one, which may be that of the next day. */
  static final TextRule HOURS =
      new TextRule(
          Kind.HOURS,
          text -> {
            String[] ends = text.split("-", -1);
            return ends.length == 2
                && TIME_OF_DAY.accepts().test(ends[0])
                && TIME_OF_DAY.accepts().test(ends[1])
                && !ends[0].equals(ends[1]);
          });

  /** As TOML writes them; 29 February is one. */
  static final TextRule MONTH_AND_DAY =
      matching(
          Kind.MONTH_AND_DAY,
          "(0[13578]|1[02])-(0[1-9]|[12][0-9]|3[01])"
              + "|(0[469]|11)-(0[1-9]|[12][0-9]|30)|02-(0[1-9]|[12][0-9])");

  static final TextRule COMMIT_MESSAGE =
      placeholders(Placeholders.OF_COMMITS, text -> !text.isBlank());

  static final TextRule NOTE_LINE = placeholders(Placeholders.OF_NOTES, text -> true);
  static final TextRule DAY_LINE = placeholders(Placeholders.OF_LINES, text -> true);
  static final TextRule DAY_FILE = placeholders(Placeholders.OF_DAYS, text -> !text.isBlank());

  /** The number of a week alone, or with the year of its Monday, can be that of two weeks. */
  static final TextRule WEEK_FILE =
      placeholders(
              Placeholders.OF_WEEKS,
              text ->
                  !text.isBlank()
                      && (Placeholders.in(text).noneMatch("ww"::equals)
                          || Placeholders.in(text).anyMatch("xxxx"::equals)))
          .saying(Kind.WITH_WORD_WHEREVER, "{xxxx}", "{ww}");

  static final TextRule NOTE_FILE =
      placeholders(
              Placeholders.OF_NOTE_FILES,
              text -> !text.isBlank() && text.indexOf('/') < 0 && text.indexOf('\\') < 0)
          .saying(Kind.WITHOUT_FOLDER);

  /** A path that leads to the folder it starts from, or below it, on every system. */
  static final TextRule FOLDER_BELOW =
      new TextRule(Phrase.of(Kind.FOLDER_BELOW), TextRule::isBelow);

  private static boolean isBelow(String path) {
    if (path.matches("[/\\\\].*|[A-Za-z]:.*")) {
      return false;
    }
    int depth = 0;
    for (String name : path.split("[/\\\\]")) {
      depth += name.equals("..") ? -1 : name.isEmpty() || name.equals(".") ? 0 : 1;
      if (depth < 0) {
        return false;
      }
    }
    return true;
  }

  /** A heading of one line; its level is that of its place. */
  static final TextRule NOTE_ENTRY =
      placeholders(
              Placeholders.OF_ENTRIES,
              text -> text.matches("\\*+ .*") && Placeholders.in(text).anyMatch("text"::equals))
          .saying(Kind.HEADING_WITH_WORD, "{text}");

  /** Says more of what is expected: the phrase so far, then the arguments. */
  private TextRule saying(Kind kind, Object... arguments) {
    return new TextRule(
        new Phrase(kind, Stream.concat(Stream.of(expected), Stream.of(arguments)).toList()),
        accepts);
  }

  private static TextRule placeholders(List<String> names, Predicate<String> others) {
    return new TextRule(
        Phrase.of(
            Kind.WORDS_IN_BRACES,
            names.stream().map(name -> "{" + name + "}").collect(Collectors.joining(", ")),
            "{{",
            "}}"),
        others.and(text -> Placeholders.in(text).allMatch(names::contains)));
  }

  private static TextRule matching(Kind expected, String regex) {
    Pattern pattern = Pattern.compile(regex);
    return new TextRule(expected, text -> pattern.matcher(text).matches());
  }

  private static String format(String directive) {
    String plain = "([^%\\n]|%%)*";
    return plain + directive + plain + directive + plain;
  }
}
