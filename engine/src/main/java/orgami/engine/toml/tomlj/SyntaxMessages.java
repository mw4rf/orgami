package orgami.engine.toml.tomlj;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.phrase.Phrase;
import orgami.engine.phrase.Phrase.Kind;

/**
 * Turns the messages of the library, which are English texts and nothing else, into phrases. One
 * that is not known here, such as one of a later version, says only that the text is not TOML.
 */
final class SyntaxMessages {
  private static final String AT = "line (\\d+), column (\\d+)";

  /** How a message may look, and what it says; the first that fits counts. */
  private record Form(Pattern pattern, Function<MatchResult, Phrase> phrase) {
    Form(String regex, Function<MatchResult, Phrase> phrase) {
      this(Pattern.compile(regex, Pattern.DOTALL), phrase);
    }

    /** One whose groups are the arguments. */
    Form(String regex, Kind kind) {
      this(
          regex,
          found -> {
            List<Object> groups = new ArrayList<>();
            for (int group = 1; group <= found.groupCount(); group++) {
              groups.add(found.group(group));
            }
            return new Phrase(kind, groups);
          });
    }
  }

  private static final Map<String, Kind> PARTS =
      Map.of(
          "day", Kind.DAY,
          "month", Kind.MONTH,
          "year", Kind.YEAR,
          "hour", Kind.HOUR,
          "minutes", Kind.MINUTES,
          "seconds", Kind.SECONDS,
          "nanoseconds", Kind.NANOSECONDS,
          "zone offset", Kind.ZONE,
          "zone offset hours", Kind.ZONE);

  /** What the library names in words; it writes the signs themselves. */
  private static final Map<String, Kind> NAMED =
      Map.of(
          "end of input", Kind.END_OF_FILE,
          "end of line", Kind.END_OF_LINE,
          "end-of-input", Kind.THE_END,
          "a newline", Kind.A_NEW_LINE,
          "a comma", Kind.A_COMMA,
          "a key", Kind.A_KEY,
          "a table key", Kind.A_TABLE_NAME,
          "a value", Kind.A_VALUE,
          "a character", Kind.A_CHARACTER,
          "a date/time", Kind.A_DATE_OR_TIME);

  private static final List<Form> FORMS =
      List.of(
          new Form(
              "Unexpected (.*), expected (.*); the array opened at " + AT + " is unclosed",
              found -> unexpected(Kind.UNCLOSED_ARRAY, found)),
          new Form(
              "Unexpected (.*), expected (.*); the inline table opened at " + AT + " is unclosed",
              found -> unexpected(Kind.UNCLOSED_INLINE_TABLE, found)),
          new Form(
              "Unexpected (.*), expected ",
              found -> Phrase.of(Kind.UNEXPECTED_ALONE, named(found.group(1)))),
          new Form("Unexpected (.*), expected (.*)", found -> unexpected(Kind.UNEXPECTED, found)),
          new Form("Integer is too large", Kind.INTEGER_TOO_LARGE),
          new Form("Float is too large", Kind.DECIMAL_TOO_LARGE),
          new Form("Float is too small", Kind.DECIMAL_TOO_SMALL),
          new Form("Leading zeros are not allowed", Kind.LEADING_ZEROS),
          new Form("Empty table key", Kind.EMPTY_TABLE_NAME),
          new Form("Invalid unicode escape sequence", Kind.UNICODE_ESCAPE),
          new Form("Invalid escape sequence '(.*)'", Kind.ESCAPE_SEQUENCE),
          new Form("Invalid date '.*'", Kind.NO_SUCH_DATE),
          new Form(
              "Invalid (" + String.join("|", PARTS.keySet()) + ")",
              found -> Phrase.of(Kind.DATE, Phrase.of(PARTS.get(found.group(1))))),
          new Form(
              "Invalid ("
                  + String.join("|", PARTS.keySet())
                  + ") \\(valid range (.*?)\\.\\.(.*)\\)",
              found ->
                  Phrase.of(
                      Kind.DATE_RANGE,
                      Phrase.of(PARTS.get(found.group(1))),
                      found.group(2),
                      found.group(3))),
          new Form(
              "(.*) is an inline table \\(defined at " + AT + "\\) and cannot be extended",
              Kind.DEFINED_INLINE),
          new Form(
              "(.*) is not a table \\(previously defined at " + AT + "\\)",
              Kind.DEFINED_AS_NO_TABLE),
          new Form(
              "(.*) is not an array \\(previously defined at " + AT + "\\)",
              Kind.DEFINED_AS_NO_ARRAY),
          new Form("(.*) previously defined as a literal array at " + AT, Kind.DEFINED_AS_NO_ARRAY),
          new Form("(.*) previously defined at " + AT, Kind.DEFINED_TWICE));

  private SyntaxMessages() {}

  static Phrase phrase(String message) {
    for (Form form : FORMS) {
      Matcher matcher = form.pattern().matcher(message);
      if (matcher.matches()) {
        return form.phrase().apply(matcher);
      }
    }
    return Phrase.of(Kind.NOT_TOML);
  }

  private static Phrase unexpected(Kind kind, MatchResult found) {
    List<Object> arguments = new ArrayList<>();
    arguments.add(named(found.group(1)));
    arguments.add(
        Pattern.compile(", or | or |, ")
            .splitAsStream(found.group(2))
            .map(SyntaxMessages::named)
            .toList());
    for (int group = 3; group <= found.groupCount(); group++) {
      arguments.add(found.group(group));
    }
    return new Phrase(kind, arguments);
  }

  private static Object named(String words) {
    Kind kind = NAMED.get(words);
    return kind == null ? words : Phrase.of(kind);
  }
}
