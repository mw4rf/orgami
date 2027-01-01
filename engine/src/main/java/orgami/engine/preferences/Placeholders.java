package orgami.engine.preferences;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * The words in braces that a text of the preferences may have, such as {@code {yyyy}}. Two braces
 * stand for one; one that is not part of a word in braces stays as it is. {@link #ofDay} and {@link
 * #ofTime} say what the words for a day and for a time are, {@link #inWords} those with names;
 * {@code {title}}, {@code {slug}}, {@code {id}}, {@code {now}} and {@code {text}} are given by
 * whoever fills the text.
 */
public final class Placeholders {
  /** Those of the name of a file for a day, a month or a year. */
  static final List<String> OF_DAYS = List.of("yyyy", "MM", "dd");

  static final List<String> OF_WEEKS = and(OF_DAYS, "xxxx", "ww");

  /** What a text says of a day. No name of a file has a name of a day or month. */
  private static final List<String> IN_WORDS =
      and(OF_WEEKS, "d", "EEEE", "MMMM", "HH", "mm", "now");

  /** Those of the first lines of a file for a day, a week, a month or a year. */
  static final List<String> OF_LINES = and(IN_WORDS, "id");

  static final List<String> OF_ENTRIES =
      Stream.concat(Stream.of("text"), IN_WORDS.stream()).toList();
  static final List<String> OF_NOTES =
      and(List.of("title"), "yyyy", "MM", "dd", "HH", "mm", "now", "id");

  /** Those of the message of a commit. */
  static final List<String> OF_COMMITS =
      List.of("yyyy", "MM", "dd", "HH", "mm", "count", "host", "summary");

  static final List<String> OF_NOTE_FILES = List.of("slug", "yyyy", "MM", "dd", "HH", "mm", "ss");

  private static final Pattern PART = Pattern.compile("\\{\\{|\\}\\}|\\{([A-Za-z]+)\\}");

  private Placeholders() {}

  private static List<String> and(List<String> words, String... more) {
    return Stream.concat(words.stream(), Stream.of(more)).toList();
  }

  /** Returns the words in braces of a text. */
  static Stream<String> in(String text) {
    return PART.matcher(text).results().map(part -> part.group(1)).filter(word -> word != null);
  }

  /**
   * Fills a text of preferences that were read without error. What is put in is not looked at
   * again.
   *
   * @param words returns what stands for a word, each time that the text has it
   * @throws IllegalArgumentException if the text has another placeholder
   */
  public static String fill(String text, UnaryOperator<String> words) {
    return PART.matcher(text)
        .replaceAll(part ->
            Matcher.quoteReplacement(
                switch (part.group()) {
                  case "{{" -> "{";
                  case "}}" -> "}";
                  default -> words.apply(part.group(1));
                }));
  }

  /**
   * Returns what a word stands for on a day: {@code yyyy}, {@code MM} and {@code dd}, and for its
   * week of ISO 8601 {@code ww} and {@code xxxx}, the year that this week belongs to.
   */
  public static String ofDay(String word, LocalDate day) {
    return switch (word) {
      case "yyyy" -> digits(4, day.getYear());
      case "MM" -> digits(2, day.getMonthValue());
      case "dd" -> digits(2, day.getDayOfMonth());
      case "xxxx" -> digits(4, day.get(IsoFields.WEEK_BASED_YEAR));
      case "ww" -> digits(2, day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
      default ->
          throw new IllegalArgumentException("a placeholder that the preferences do not accept");
    };
  }

  /** The same with {@code HH}, {@code mm} and {@code ss} for the time of day. */
  public static String ofTime(String word, LocalDate day, LocalDateTime now) {
    return switch (word) {
      case "HH" -> digits(2, now.getHour());
      case "mm" -> digits(2, now.getMinute());
      case "ss" -> digits(2, now.getSecond());
      default -> ofDay(word, day);
    };
  }

  /**
   * The same with {@code EEEE} and {@code MMMM} for the names of the day and of its month, and
   * {@code d} for the day of the month without a zero before it.
   */
  public static String inWords(String word, LocalDate day, LocalDateTime now, DateNames names) {
    return switch (word) {
      case "EEEE" -> names.of(day.getDayOfWeek());
      case "MMMM" -> names.of(day.getMonth());
      case "d" -> Integer.toString(day.getDayOfMonth());
      default -> ofTime(word, day, now);
    };
  }

  private static String digits(int length, int number) {
    return String.format(Locale.ROOT, "%0" + length + "d", number);
  }

  /**
   * Returns the day for which {@link #fill} makes a name of a text that has the words for a day
   * only; nothing if the text makes another name whatever the day, or the same one for several.
   *
   * @param name what the text may have become
   */
  public static Optional<LocalDate> dayOf(String text, String name) {
    if (!in(text).toList().containsAll(OF_DAYS) || !pattern(text).matcher(name).matches()) {
      return Optional.empty();
    }
    Map<String, Integer> numbers = numbers(text, name);
    try {
      LocalDate day = LocalDate.of(numbers.get("yyyy"), numbers.get("MM"), numbers.get("dd"));
      // A word that is there twice may have two values.
      return Optional.of(day).filter(it -> fill(text, word -> ofDay(word, it)).equals(name));
    } catch (DateTimeException e) {
      return Optional.empty();
    }
  }

  /**
   * Returns the first day of the period for which {@link #fill} makes a name of a text, with the
   * words of that day; nothing if the text makes another name whatever the period, or does not say
   * which one it is.
   *
   * @param name what the text may have become
   */
  public static Optional<LocalDate> periodOf(String text, NotePeriod period, String name) {
    if (!pattern(text).matcher(name).matches()) {
      return Optional.empty();
    }
    Map<String, Integer> numbers = numbers(text, name);
    Integer year = numbers.get("yyyy");
    List<LocalDate> possible = new ArrayList<>();
    try {
      switch (period) {
        case WEEK -> {
          // The year of the calendar does not say with a number which week it is.
          if (numbers.containsKey("ww") && numbers.containsKey("xxxx")) {
            possible.add(week(numbers.get("xxxx"), numbers.get("ww")));
          } else if (year != null && numbers.containsKey("MM") && numbers.containsKey("dd")) {
            possible.add(LocalDate.of(year, numbers.get("MM"), numbers.get("dd")));
          }
        }
        case MONTH -> {
          if (year != null && numbers.containsKey("MM")) {
            possible.add(LocalDate.of(year, numbers.get("MM"), 1));
          }
        }
        case YEAR -> {
          if (year != null) {
            possible.add(LocalDate.of(year, 1, 1));
          }
        }
      }
    } catch (DateTimeException e) {
      return Optional.empty();
    }
    return possible.stream()
        .filter(day -> period.start(day).equals(day))
        .filter(day -> fill(text, word -> ofDay(word, day)).equals(name))
        .findFirst();
  }

  private static LocalDate week(int year, int number) {
    return LocalDate.of(year, 1, 4).with(DayOfWeek.MONDAY).plusWeeks(number - 1L);
  }

  /** Returns the number that each word of a text has in a name that has its {@link #pattern}. */
  private static Map<String, Integer> numbers(String text, String name) {
    // Each word has as many digits as letters, so that its place is the same in every name.
    Map<String, Integer> numbers = new HashMap<>();
    String[] parts = parts(text);
    int at = 0;
    for (int i = 0; i < parts.length; i++) {
      int end = at + parts[i].length();
      if (i % 2 == 1) {
        numbers.put(parts[i], Integer.parseInt(name.substring(at, end)));
      }
      at = end;
    }
    return numbers;
  }

  /** Returns a pattern for what {@link #fill} makes of a text, whatever the day. */
  public static Pattern pattern(String text) {
    String[] parts = parts(text);
    return Pattern.compile(
        IntStream.range(0, parts.length)
            .mapToObj(
                i -> i % 2 == 0 ? Pattern.quote(parts[i]) : "[0-9]{" + parts[i].length() + "}")
            .collect(Collectors.joining()));
  }

  /**
   * Splits a text at its words in braces: every second part is a word, the others are the text
   * between them.
   *
   * @throws IllegalArgumentException if the text has a NUL character
   */
  public static List<String> split(String text) {
    if (text.indexOf('\0') >= 0) {
      throw new IllegalArgumentException("a NUL character in a text of the preferences");
    }
    return List.of(parts(text));
  }

  private static String[] parts(String text) {
    return fill(text, word -> "\0" + word + "\0").split("\0", -1);
  }
}
