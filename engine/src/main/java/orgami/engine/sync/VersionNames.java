package orgami.engine.sync;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import orgami.engine.git.Commit;
import orgami.engine.preferences.Placeholders;

/**
 * Tells the commits whose subject somebody wrote from those that orgami made by itself. Git keeps
 * nothing that says it, so the subject alone does, whether the commit is a {@link Commit#isMark
 * mark} or not: one that the text of {@code git.commit_message} could have become, whatever the
 * day, the machine and the files, is not a name.
 *
 * <p>Known limits, accepted:
 *
 * <ul>
 *   <li>Only the text in force is known. The commits that an older one made, or that of another
 *       machine whose preferences differ, count as named.
 *   <li>So does every commit made by hand, in a terminal or in Emacs: somebody wrote its subject.
 *   <li>A subject written by hand that has the form of the text is not a name. {@link #refusal}
 *       says so before a version gets one.
 * </ul>
 *
 * <p>A merge that orgami or {@code git pull} made is not named, though no text of the preferences
 * is in its subject.
 */
public final class VersionNames {
  /** What stands for a word in braces while the lines are put together: no text has it. */
  private static final Pattern WORD = Pattern.compile("\0([A-Za-z]+)\0");

  /**
   * The subjects of {@link Merging}, which has the name of a branch, that is one word, and those
   * that git gives to a merge by itself, as an earlier orgami let it.
   */
  private static final Pattern MERGE =
      Pattern.compile("Merge (?:\\S+|(?:remote-tracking )?branch(?:es)? '.*|(?:commit|tag) '.*)");

  private final Pattern made;

  /**
   * @param text that of {@code git.commit_message}
   * @throws IllegalArgumentException if the preferences would not accept it
   */
  public VersionNames(String text) {
    this.made = pattern(text);
  }

  private static Pattern pattern(String text) {
    List<String> parts = Placeholders.split(text);
    StringBuilder marked = new StringBuilder();
    for (int i = 0; i < parts.size(); i++) {
      marked.append(i % 2 == 0 ? parts.get(i) : "\0" + parts.get(i) + "\0");
    }
    String subject = subject(marked.toString());
    StringBuilder pattern = new StringBuilder();
    Matcher word = WORD.matcher(subject);
    int from = 0;
    while (word.find()) {
      pattern.append(Pattern.quote(subject.substring(from, word.start())));
      pattern.append(expression(word.group(1)));
      from = word.end();
    }
    pattern.append(Pattern.quote(subject.substring(from)));
    return Pattern.compile(pattern.toString());
  }

  /** What git makes the subject of a message: its first paragraph, on one line. */
  private static String subject(String message) {
    return message
        .lines()
        .map(String::stripTrailing)
        .dropWhile(String::isEmpty)
        .takeWhile(line -> !line.isEmpty())
        .collect(Collectors.joining(" "))
        .strip();
  }

  /** All that {@link CommitMessage} may put in the place of a word. */
  private static String expression(String word) {
    return switch (word) {
      case "yyyy" -> "[0-9]{4}";
      case "MM", "dd", "HH", "mm" -> "[0-9]{2}";
      case "count" -> "[0-9]+";
      // That of any machine, not of this one alone.
      case "host" -> "\\S+";
      case "summary" -> CommitSummary.expression();
      default ->
          throw new IllegalArgumentException("a placeholder that the preferences do not accept");
    };
  }

  /** Whether somebody wrote the subject of a commit. */
  public boolean isNamed(Commit commit) {
    String subject = commit.subject();
    return !subject.isBlank()
        && !looksMade(subject)
        && !(commit.isMerge() && MERGE.matcher(subject).matches());
  }

  /** Whether the text of the preferences could have become this subject. */
  private boolean looksMade(String subject) {
    return made.matcher(subject.strip()).matches();
  }

  /** Why what was typed cannot be the name of a version; empty if it can. */
  public Optional<VersionName.Refusal> refusal(String typed) {
    return VersionName.refusal(typed)
        .or(() ->
            looksMade(VersionName.trimmed(typed))
                ? Optional.of(VersionName.Refusal.LOOKS_MADE)
                : Optional.empty());
  }
}
