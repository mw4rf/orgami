package orgami.oracle;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stand-in for the operation F01 of {@code plan/FIDELITY.md}, to be replaced by the real one. It
 * handles what the case {@code todo-done-log-time} needs and nothing else: a TODO entry without
 * planning line, a negative or null tags column, and ASCII tags.
 */
final class SetTodoStateStub {
  private static final Pattern HEADLINE =
      Pattern.compile("(\\*+) TODO (?<title>.*?)(?:[ \\t]+(?<tags>:[\\w@#%:]+:))?");

  private static final DateTimeFormatter INACTIVE_TIMESTAMP =
      DateTimeFormatter.ofPattern("'['uuuu-MM-dd EEE HH:mm']'", Locale.ENGLISH);

  private SetTodoStateStub() {}

  static String apply(String text, String target, String state, LocalDateTime now, int tagsColumn) {
    List<String> lines = new ArrayList<>();
    for (String line : text.split("\n", -1)) {
      Matcher headline = HEADLINE.matcher(line);
      if (headline.matches() && headline.group("title").equals(target)) {
        String title = headline.group(1) + " " + state + " " + target;
        lines.add(withTags(title, headline.group("tags"), tagsColumn));
        lines.add("CLOSED: " + INACTIVE_TIMESTAMP.format(now));
      } else {
        lines.add(line);
      }
    }
    return String.join("\n", lines);
  }

  private static String withTags(String title, String tags, int tagsColumn) {
    if (tags == null) {
      return title;
    }
    return title + " ".repeat(Math.max(1, -tagsColumn - tags.length() - title.length())) + tags;
  }
}
