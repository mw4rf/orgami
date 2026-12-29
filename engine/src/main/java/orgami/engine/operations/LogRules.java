package orgami.engine.operations;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.index.EntryInfo;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.LogPreferences;
import orgami.engine.settings.TodoKeywords;

/**
 * What is recorded about the changes of one entry: the settings of the file, unless a {@code
 * LOGGING} property replaces those of states, completion and repetition, and {@code
 * LOG_INTO_DRAWER} the drawer (oracle {@code todo-logging-property}, {@code
 * todo-log-into-drawer-property}).
 *
 * @param done what a completion records besides the state
 * @param repeat what the completion of a repeating task records
 * @param reschedule what a change of the scheduled date records
 * @param redeadline what a change of the deadline records
 * @param enter what entering a state records; absent for nothing
 * @param leave what leaving a state records, if entering the next one records nothing
 * @param drawer where records go; empty for the body
 * @param newestFirst whether a record goes before the older ones
 */
record LogRules(
    LogMode done,
    LogMode repeat,
    LogMode reschedule,
    LogMode redeadline,
    Map<String, LogMode> enter,
    Map<String, LogMode> leave,
    Optional<String> drawer,
    boolean newestFirst) {
  /** The property that replaces the settings of the file. */
  static final String LOGGING = "LOGGING";

  private static final String STANDARD_DRAWER = "LOGBOOK";

  /** {@code org-extract-log-state-settings}: a keyword with its key and marks. */
  private static final Pattern KEYWORD =
      Pattern.compile("(.*?)(?:\\([^!@/]?([!@])?(?:/([!@]))?\\))?");

  static LogRules of(EntryInfo entry) {
    LogPreferences log = entry.file().settings().log();
    TodoKeywords keywords = entry.file().settings().keywords();
    LogMode done = log.done();
    LogMode repeat = log.repeat();
    Map<String, LogMode> enter = new HashMap<>();
    Map<String, LogMode> leave = new HashMap<>();

    Optional<String> own = InheritedText.of(entry, LOGGING);
    if (own.isEmpty()) {
      for (String word : keywords.words()) {
        put(enter, word, keywords.settings(word).logEnter());
        put(leave, word, keywords.settings(word).logLeave());
      }
    } else {
      done = LogMode.NONE;
      repeat = LogMode.NONE;
      // The last word on a subject counts.
      for (String word : own.get().trim().split("\\s+")) {
        switch (word) {
          case "logdone" -> done = LogMode.TIME;
          case "lognotedone" -> done = LogMode.NOTE;
          case "nologdone" -> done = LogMode.NONE;
          case "logrepeat" -> repeat = LogMode.TIME;
          case "lognoterepeat" -> repeat = LogMode.NOTE;
          case "nologrepeat" -> repeat = LogMode.NONE;
          default -> {
            Matcher marks = KEYWORD.matcher(word);
            if (marks.matches() && keywords.contains(marks.group(1))) {
              put(enter, marks.group(1), mode(marks.group(2)));
              put(leave, marks.group(1), mode(marks.group(3)));
            }
          }
        }
      }
    }
    return new LogRules(
        done,
        repeat,
        log.reschedule(),
        log.redeadline(),
        enter,
        leave,
        drawer(entry, log),
        log.statesOrderReversed());
  }

  private static Optional<String> drawer(EntryInfo entry, LogPreferences log) {
    return switch (InheritedText.of(entry, "LOG_INTO_DRAWER").orElse("")) {
      case "" -> log.intoDrawer();
      case "nil" -> Optional.empty();
      case "t" -> Optional.of(STANDARD_DRAWER);
      case String name -> Optional.of(name);
    };
  }

  private static void put(Map<String, LogMode> marks, String word, LogMode mode) {
    marks.remove(word);
    if (mode != LogMode.NONE) {
      marks.put(word, mode);
    }
  }

  private static LogMode mode(String mark) {
    return mark == null ? LogMode.NONE : mark.equals("@") ? LogMode.NOTE : LogMode.TIME;
  }

  /**
   * Returns whether a change of state does anything besides changing the keyword. Without it, not
   * even {@code CLOSED} goes away (oracle {@code todo-reopen-log-none}).
   */
  boolean followsStates() {
    return done != LogMode.NONE || !enter.isEmpty() || !leave.isEmpty();
  }

  /** Returns what a change of state records: the mark of the new state wins. */
  LogMode ofChange(Optional<String> from, Optional<String> to) {
    return to.map(enter::get).or(() -> from.map(leave::get)).orElse(LogMode.NONE);
  }
}
