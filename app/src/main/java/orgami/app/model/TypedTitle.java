package orgami.app.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.operations.NewEntry.PlannedDate;
import orgami.engine.operations.SetTags;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.tree.PlanningKeyword;

/**
 * What the user has typed in the title line of a new entry, taken apart. The line is read as Org
 * reads a headline: a state of the file and a priority at its start, tags at its end. Two words of
 * the query language may be anywhere besides: {@code sched:} and {@code dead:} with a date, between
 * double quotes if it has a space. Immutable and pure.
 *
 * @param title what is left, as it was typed
 * @param priority what goes between {@code [#} and {@code ]}
 * @param problem what cannot be understood; the rest is then not to be relied on
 */
public record TypedTitle(
    String title,
    Optional<String> keyword,
    Optional<String> priority,
    List<String> tags,
    Optional<PlannedDate> scheduled,
    Optional<PlannedDate> deadline,
    Optional<Problem> problem) {
  private static final Pattern DATE =
      Pattern.compile("(?<!\\S)(sched|dead):(?:\"([^\"]*)\"|(\\S*))(?!\\S)");

  /** As the parser of the headlines reads it. */
  private static final Pattern PRIORITY =
      Pattern.compile("\\[#([A-Z]|[0-9]|[1-5][0-9]|6[0-4])\\](?=\\s|$)");

  private static final Pattern TAGS = Pattern.compile("(?:^|\\s):(\\S+):$");

  /** What is wrong with a date of the line. */
  public enum Kind {
    /** There is nothing after the word yet. */
    NO_DATE,
    NOT_A_DATE,
    /** The same word is there twice. */
    TWICE
  }

  /**
   * @param text what the user has typed there
   */
  public record Problem(Kind kind, String text) {
    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Problem[" + kind + "]";
    }
  }

  public TypedTitle {
    tags = List.copyOf(tags);
  }

  /**
   * Reads a line.
   *
   * @param keywords those of the file where the entry goes
   */
  public static TypedTitle parse(String line, TodoKeywords keywords, TypedDates dates) {
    Optional<PlannedDate> scheduled = Optional.empty();
    Optional<PlannedDate> deadline = Optional.empty();
    Optional<Problem> problem = Optional.empty();
    StringBuilder left = new StringBuilder();
    Matcher matcher = DATE.matcher(line);
    int at = 0;
    while (matcher.find()) {
      left.append(line, at, matcher.start());
      at = matcher.end();
      // One of the blanks around the word goes with it.
      if (!left.isEmpty() && at < line.length()) {
        left.setLength(left.length() - 1);
      }
      String text = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
      boolean schedules = matcher.group(1).equals("sched");
      Optional<PlannedDate> date = dates.parse(text);
      Kind wrong =
          text.isBlank()
              ? Kind.NO_DATE
              : date.isEmpty()
                  ? Kind.NOT_A_DATE
                  : (schedules ? scheduled : deadline).isPresent() ? Kind.TWICE : null;
      if (wrong != null) {
        String shown = wrong == Kind.NOT_A_DATE ? text : matcher.group(1) + ":";
        problem = problem.or(() -> Optional.of(new Problem(wrong, shown)));
      } else if (schedules) {
        scheduled = date;
      } else {
        deadline = date;
      }
    }
    String title = left.append(line, at, line.length()).toString().strip();

    int end = 0;
    while (end < title.length() && !Character.isWhitespace(title.charAt(end))) {
      end++;
    }
    Optional<String> keyword = Optional.of(title.substring(0, end)).filter(keywords::contains);
    if (keyword.isPresent()) {
      title = title.substring(end).strip();
    }
    Matcher cookie = PRIORITY.matcher(title);
    Optional<String> priority = Optional.empty();
    if (cookie.lookingAt()) {
      priority = Optional.of(cookie.group(1));
      title = title.substring(cookie.end()).strip();
    }
    List<String> tags = new ArrayList<>();
    Matcher last = TAGS.matcher(title);
    if (last.find()) {
      List<String> names = List.of(last.group(1).split(":", -1));
      if (names.stream().allMatch(SetTags::isTag)) {
        names.stream().distinct().forEach(tags::add);
        title = title.substring(0, last.start()).strip();
      }
    }
    return new TypedTitle(title, keyword, priority, tags, scheduled, deadline, problem);
  }

  /** Returns the first date that a line has for a word; nothing if none can be read. */
  public static Optional<PlannedDate> date(String line, PlanningKeyword which, TypedDates dates) {
    return DATE.matcher(line)
        .results()
        .filter(match -> match.group(1).equals(word(which)))
        .flatMap(
            match -> dates.parse(match.group(2) != null ? match.group(2) : match.group(3)).stream())
        .findFirst();
  }

  /** Returns a line without the dates of a word, so that a date from elsewhere counts. */
  public static String without(String line, PlanningKeyword which) {
    StringBuilder left = new StringBuilder();
    Matcher matcher = DATE.matcher(line);
    int at = 0;
    while (matcher.find()) {
      if (!matcher.group(1).equals(word(which))) {
        continue;
      }
      left.append(line, at, matcher.start());
      at = matcher.end();
      // One of the blanks around the word goes with it.
      if (!left.isEmpty()) {
        left.setLength(left.length() - 1);
      } else if (at < line.length()) {
        at++;
      }
    }
    return left.append(line, at, line.length()).toString();
  }

  private static String word(PlanningKeyword which) {
    return which == PlanningKeyword.DEADLINE ? "dead" : "sched";
  }

  /** Describes the size only: what is typed never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "TypedTitle[length=" + title.length() + ", tags=" + tags.size() + "]";
  }
}
