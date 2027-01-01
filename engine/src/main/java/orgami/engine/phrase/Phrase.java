package orgami.engine.phrase;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What is said of a preferences file, in no language: a kind, and what it is about. The interface
 * has a text for each kind in each of its languages; {@link #english} is for the command line and
 * for the tests.
 *
 * @param arguments what stands for {@code {0}}, {@code {1}}: texts, other phrases, or lists of
 *     them, of which one is meant. They may quote the file.
 */
public record Phrase(Kind kind, List<Object> arguments) {
  public Phrase {
    arguments = List.copyOf(arguments);
  }

  public static Phrase of(Kind kind, Object... arguments) {
    return new Phrase(kind, List.of(arguments));
  }

  /** Returns a text in double quotes, as the file has it. */
  public static String quoted(String text) {
    return '"' + text + '"';
  }

  /** Returns the phrase in English. */
  public String english() {
    return in(kind -> kind.english);
  }

  /** Returns the phrase in a language, of which a function gives the texts. */
  public String in(Function<Kind, String> texts) {
    return fill(texts.apply(kind), arguments, texts);
  }

  private static String fill(String pattern, List<Object> arguments, Function<Kind, String> texts) {
    StringBuilder text = new StringBuilder();
    int at = 0;
    while (at < pattern.length()) {
      int close = pattern.charAt(at) == '{' ? pattern.indexOf('}', at) : -1;
      if (close < 0) {
        text.append(pattern.charAt(at++));
      } else {
        text.append(words(arguments.get(Integer.parseInt(pattern, at + 1, close, 10)), texts));
        at = close + 1;
      }
    }
    return text.toString();
  }

  private static String words(Object argument, Function<Kind, String> texts) {
    return switch (argument) {
      case Phrase phrase -> phrase.in(texts);
      case List<?> list when list.size() == 1 -> words(list.getFirst(), texts);
      case List<?> list -> {
        String all =
            list.subList(0, list.size() - 1).stream()
                .map(item -> words(item, texts))
                .collect(Collectors.joining(", "));
        yield fill(texts.apply(Kind.OR), List.of(all, words(list.getLast(), texts)), texts);
      }
      default -> argument.toString();
    };
  }

  /** The arguments may quote the file. */
  @Override
  public String toString() {
    return "Phrase[" + kind + "]";
  }

  /** What can be said, with its English text. */
  public enum Kind {
    // How a value is wrong.
    EXPECTED_FOUND("expected {0}, found {1}"),
    EXPECTED("expected {0}"),
    EXPECTED_AS_KEY("expected as key {0}"),
    MISSING("missing, expected {0}"),
    OR("{0} or {1}"),

    // What was found.
    FOUND_TEXT("the text {0}"),
    /** An address may be a secret, so it is not quoted. */
    FOUND_ADDRESS("an address"),

    // What was expected, and what else was found.
    TABLE("a table"),
    ARRAY("an array"),
    ONE_OF("{0}"),
    LIST_OF("a list, each item {0}"),
    ONE_ITEM("at least one item"),
    ONE_BLOCK("at least one block"),
    TRUE_OR_FALSE("true or false"),
    TRUE_FALSE_OR("true, false or {0}"),
    TRUE_FALSE_WORD_OR_DAYS("true, false, {0} or a number of days"),
    TRUE_FALSE_NUMBER_OR("true, false, a whole number or {0}"),
    WHOLE_NUMBER("a whole number"),
    WHOLE_NUMBER_FROM("a whole number, at least {0}"),
    WHOLE_NUMBER_BETWEEN("a whole number from {0} to {1}"),
    RISING_NUMBERS("{0} whole numbers from 1 on, each greater than the one before"),
    POSITIVE_NUMBER("a number greater than 0"),
    NUMBER_BETWEEN("a number from {0} to {1}"),
    TEXT("a text"),
    TEXT_NOT_EMPTY("a text that is not empty"),
    ONE_CHARACTER("one character"),
    CHARACTERS("one character or more, without space"),
    EXTENSION("a file extension without its dot: 1 to 16 of a-z, 0-9, _, + and -"),
    KEYWORD("a word without space, parenthesis or bar"),
    TAG("a tag: letters, digits, _, @, # or %"),
    DRAWER("a drawer name: letters, digits, _ or -"),
    PROPERTY("a property name without space"),
    PRIORITY("a capital letter, or a number from 0 to 64"),
    PROPERTY_FORMAT("a format with %s for the key and %s for the value"),
    ARCHIVE_LOCATION("a file and a heading separated by ::"),
    EXPORT_FILE("a file that is not an Org file"),
    LOCAL_PATH("a file or a folder of this computer, not an address"),
    WHOLE_ADDRESS("a whole address, which starts with https:// or webcal://"),
    ADDRESS_SCHEME(
        "an address that starts with https://, webcal:// or webcals://, or with http:// if"
            + " allow_http is true"),
    COLOR("a colour such as #3366cc"),
    LEAD_TIME("a duration such as 30min, 2h, 1d or 1w"),
    QUERY("a query as in the search field, such as todo:active"),
    TIME_OF_DAY("a time such as 09:00"),
    HOURS("two different times such as 22:00-07:00"),
    LANGUAGE("a language such as en or fr"),
    WORDS_IN_BRACES("a text whose only words in braces are {0} ({1} and {2} are braces)"),
    WITH_WORD_WHEREVER("{0}, with {1} wherever {2} is"),
    WITHOUT_FOLDER("{0}, without a folder"),
    FOLDER_BELOW("a folder that is below a folder of notes, or empty"),
    HEADING_WITH_WORD("{0}, with a star at its start and {1} in it"),
    ABSOLUTE_PATH("an absolute path, or one that starts with ~/"),
    TARGET("one of file, datetree, selected and ask"),
    TABLE_OF_TARGET("a table with one of file, datetree, selected and ask"),
    HOLIDAY_DAY("exactly one of date, float and easter"),
    MONTH_AND_DAY("a month and a day such as 12-25"),
    RANK("a rank from 1 to 5, or from -1 to -5 counted from the end"),

    // What is wrong with several values, or with what they name.
    UNKNOWN_KEY("unknown key, ignored"),
    NOT_ON_THIS_SYSTEM("not available on this system"),
    NO_GLOB("not a glob pattern: {0}"),
    NO_SEQUENCE_HAS_KEYWORD("no sequence has this keyword"),
    NO_TEMPLATE_HAS_NAME("no template has the name {0}"),
    KEYWORD_TWICE("the keyword {0} is declared twice"),
    PROPERTY_TWICE("the property {0} is declared twice"),
    PROGRAM_EXTENSION("{0} is the extension of programs or scripts, which orgami never opens"),
    GROUP_TWICE("the group {0} is named twice"),
    WORD_TWICE("{0} is in the list already, ignored"),
    EXPECTED_FOUND_IGNORED("expected {0}, found {1}, ignored"),
    PART_TWICE("the part {0} is named twice"),
    PART_NAME_TAKEN("{0} is the name of a part of orgami"),
    PART_NAME_TWICE("two parts have the name {0}"),
    ADDRESS_WITH_USER("the address has a user name or a password, which orgami does not use"),
    ADDRESS_WITH_FRAGMENT("the address has a # and a part after it, which are to be left out"),
    ADDRESS_NOT_ENCRYPTED("an http address is read only if allow_http is true"),
    ADDRESS_TWICE("another calendar has the same address"),
    NOTE_KIND_TWICE("the kind of notes {0} is declared twice"),
    NO_PLACE_FOR_FILE_ID(
        "with notes.file_id = true, the template needs a line above its first heading"),
    SELECTION_KEY_TAKEN("already the selection key of {0}"),
    GROUP_CONTAINS_ITSELF("the group {0} contains itself, so its tags are taken one by one"),
    PRIORITIES_MIXED("highest, lowest and default must be all letters or all numbers"),
    PRIORITY_NOT_BEFORE("{0} does not come before the lowest, {1}"),
    PRIORITY_NOT_BETWEEN("{0} is not between {1} and {2}"),
    DAY_NAMES_UNKNOWN("the names of the days are not known in this language: no date is written"),
    VALUES_OF_ENUM_ONLY("only a property of type \"enum\" has a list of values"),
    NO_SUCH_VIEW("no view has this name, the menu has the agenda of today"),
    NO_SUCH_DIAGNOSTIC("there is no kind of notice {0}"),
    DAY_ENDS_TOO_EARLY("the day ends at {0}, not after its start at {1}"),
    PROPERTY_NOT_DECLARED("no such property is declared"),
    NO_SUM("no integer, decimal or duration property has this key"),
    TRUE_ONLY("expected true; leave the key out otherwise"),
    NO_OUTLINE("only a file and a date tree have an outline"),
    NO_STYLESHEET("there is no such file, nothing is read from it"),
    NO_FONT("orgami cannot use the font {0} here, the built-in one is used instead"),
    NO_PALETTE(
        "there is no palette {0} and no file {1}, the colours of the layout are used instead"),
    PALETTE_UNREADABLE("the file {0} cannot be read, the colours of the layout are used instead"),
    PALETTE_LACKS_LIGHT(
        "the file {0} gives no colour for {1} in the light appearance, the colours of the layout"
            + " are used instead"),
    PALETTE_LACKS_DARK(
        "the file {0} gives no colour for {1} in the dark appearance, the colours of the layout"
            + " are used instead"),
    NO_CALENDAR_FILE("there is no such file or folder, nothing is read from it"),
    NAME_WITH_CHARACTER("the name of a file cannot have the character {0} on Windows"),
    NAME_WITH_CONTROL_CHARACTER("the name of a file cannot have a control character on Windows"),
    NAME_OF_DEVICE("{0} is a name that Windows keeps for a device, not for a file"),
    NAME_WITH_END("the name of a file cannot end with a dot or a space on Windows"),
    NAME_TOO_LONG("the name of a file cannot have more than {0} bytes"),

    // Why a change of the file is not made.
    FILE_HAS_ERRORS("the file has errors"),
    FILE_WOULD_BE_INVALID("the file would become invalid"),
    NOTHING_NAMED("no value is named"),
    CANNOT_BE_SET("{0} cannot be set"),
    CANNOT_BE_SET_ALONE("{0} cannot be set without changing something else"),
    CHANGED_MEANWHILE("the file is being changed by another program"),
    SESSION_CLOSED("the session is closed"),
    DEFECT("a defect of the application"),
    /** Told by the system or by the store, in their words. */
    FILE_FAILED("{0}"),

    // The syntax of the file.
    NOT_UTF_8("not valid UTF-8"),
    NOT_TOML("not valid TOML"),
    UNEXPECTED("unexpected {0}, expected {1}"),
    UNEXPECTED_ALONE("unexpected {0}"),
    UNCLOSED_ARRAY(
        "unexpected {0}, expected {1}; the array opened at line {2}, column {3} is unclosed"),
    UNCLOSED_INLINE_TABLE(
        "unexpected {0}, expected {1}; the inline table opened at line {2}, column {3} is"
            + " unclosed"),
    END_OF_FILE("end of the file"),
    END_OF_LINE("end of the line"),
    A_KEY("a key"),
    A_TABLE_NAME("the name of a table"),
    A_VALUE("a value"),
    A_COMMA("a comma"),
    A_NEW_LINE("a new line"),
    A_CHARACTER("a character"),
    A_DATE_OR_TIME("a date or a time"),
    THE_END("the end of the file"),
    INTEGER_TOO_LARGE("the whole number is too large"),
    DECIMAL_TOO_LARGE("the decimal number is too large"),
    DECIMAL_TOO_SMALL("the decimal number is too small"),
    LEADING_ZEROS("a number does not begin with zeros"),
    ESCAPE_SEQUENCE("no such escape sequence: {0}"),
    UNICODE_ESCAPE("no such character: the escape sequence with \\u is wrong"),
    EMPTY_TABLE_NAME("the name of the table is empty"),
    DATE("wrong date or time: {0}"),
    DATE_RANGE("wrong date or time: {0}, expected from {1} to {2}"),
    NO_SUCH_DATE("there is no such date"),
    DAY("the day"),
    MONTH("the month"),
    YEAR("the year"),
    HOUR("the hour"),
    MINUTES("the minutes"),
    SECONDS("the seconds"),
    NANOSECONDS("the fraction of a second"),
    ZONE("the time zone"),
    DEFINED_TWICE("{0} is already defined at line {1}, column {2}"),
    DEFINED_AS_NO_TABLE("{0} is no table: it is defined at line {1}, column {2}"),
    DEFINED_AS_NO_ARRAY("{0} is no array of tables: it is defined at line {1}, column {2}"),
    DEFINED_INLINE(
        "{0} is a table on one line, defined at line {1}, column {2}: nothing can be added"),

    // Why a settings file is refused.
    SETTINGS_AT("line {0}, column {1}: {2}"),
    SETTINGS_FILE_MISSING("there is no such file"),
    SETTINGS_NOT_A_FILE("this is not a file that can be read, such as a folder"),
    SETTINGS_FILE_UNREADABLE("the file cannot be read"),
    SETTINGS_TOO_LARGE("the file is larger than {0} MiB"),
    SETTINGS_ARE_PREFERENCES("this is a preferences file, not a settings file"),
    SETTINGS_NO_HEAD("this is not a settings file: it has no table {0}"),
    SETTINGS_NO_FORMAT(
        "the format of the settings file is missing, or is not a whole number from 1 on"),
    SETTINGS_NEWER("the settings file was made by a newer orgami"),
    SETTINGS_WRONG_TYPE("for {0}, expected {1}"),
    SETTINGS_VALUE("a text, a number, true, false or a list of texts"),
    SETTINGS_PALETTES("the settings file has more than {0} palettes"),
    SETTINGS_SHEET_TOO_LARGE("a palette or a stylesheet is larger than {0} MiB"),
    SETTINGS_WRONG_NAME(
        "the name of a palette or of a stylesheet is not a file name that every system takes"),
    SETTINGS_PALETTE_TWICE("two palettes have the same name, whatever the letter case"),
    SETTINGS_PINNED_NOT_TEXT("a pinned file is not a text"),

    // Why settings are not exported, or not imported.
    SETTINGS_PREFERENCES_HAVE_ERRORS("the preferences in the settings file have errors"),
    SETTINGS_NO_SUCH_FOLDER(
        "a folder to replace is not in the workspace of the settings file, or its new place is not a whole path"),
    SETTINGS_NOT_REBASED(
        "the folders in the preferences cannot be replaced without changing something else"),
    SETTINGS_FOLDER_TO_CHOOSE(
        "a folder of the workspace has the path of another system: choose its place on this computer first"),
    SETTINGS_HERE_HAVE_ERRORS(
        "the preferences of this computer have errors, which must be corrected first"),
    SETTINGS_HERE_UNREADABLE("the settings of this computer cannot be read"),
    SETTINGS_HERE_TOO_LARGE("the settings of this computer are too large for a settings file"),
    SETTINGS_CHANGED("the preferences were changed by another program in the meantime"),
    SETTINGS_WOULD_BE_LOST(
        "a palette or a stylesheet of this computer would be replaced, and cannot be kept first"),
    SETTINGS_NOT_WRITTEN("a file of the settings could not be written"),
    SETTINGS_NO_FORMER("there are no former settings that can be put back");

    private final String english;

    Kind(String english) {
      this.english = english;
    }

    /** Returns the English text, with {@code {0}} for an argument. */
    public String english() {
      return english;
    }

    /** Returns the end of the key of its text in the bundles. */
    public String key() {
      return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }
}
