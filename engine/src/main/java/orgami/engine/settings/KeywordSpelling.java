package orgami.engine.settings;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.preferences.LogMode;

/**
 * A keyword of a {@code #+TODO:} line, {@code WAIT(w@/!)}: the word, its selection key, what is
 * recorded on entering and on leaving the state.
 *
 * @param word empty when the line has nothing before the parenthesis
 */
record KeywordSpelling(String word, Optional<String> key, LogMode logEnter, LogMode logLeave) {
  // Those of Org. Whatever is in the parentheses, they are not part of the word; the marks count
  // only when nothing else is there.
  private static final Pattern WORD =
      Pattern.compile("(.*?)(?:\\(([^!@/])?.*?\\))?", Pattern.DOTALL);
  private static final Pattern MARKS =
      Pattern.compile("(.*?)(?:\\([^!@/]?([!@])?(?:/([!@]))?\\))?", Pattern.DOTALL);

  static KeywordSpelling read(String text) {
    Matcher word = WORD.matcher(text);
    Matcher marks = MARKS.matcher(text);
    if (!word.matches() || !marks.matches()) {
      throw new IllegalStateException("a word of any form matches");
    }
    boolean marked = marks.group(1).equals(word.group(1));
    return new KeywordSpelling(
        word.group(1),
        Optional.ofNullable(word.group(2)),
        marked ? mode(marks.group(2)) : LogMode.NONE,
        marked ? mode(marks.group(3)) : LogMode.NONE);
  }

  private static LogMode mode(String mark) {
    if (mark == null) {
      return LogMode.NONE;
    }
    return mark.equals("!") ? LogMode.TIME : LogMode.NOTE;
  }
}
