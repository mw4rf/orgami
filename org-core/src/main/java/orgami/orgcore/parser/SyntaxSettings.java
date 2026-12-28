package orgami.orgcore.parser;

import java.util.Set;

/**
 * The settings of a file that change how its text is split.
 *
 * @param todoKeywords the task keywords, active and done, as they are written; case matters
 */
public record SyntaxSettings(Set<String> todoKeywords) {
  /** Org's own defaults. */
  public static final SyntaxSettings DEFAULTS = new SyntaxSettings(Set.of("TODO", "DONE"));

  /**
   * @throws IllegalArgumentException if a keyword is empty or contains white space, because no
   *     headline could have it
   */
  public SyntaxSettings {
    todoKeywords = Set.copyOf(todoKeywords);
    for (String keyword : todoKeywords) {
      if (keyword.isEmpty() || keyword.chars().anyMatch(Character::isWhitespace)) {
        throw new IllegalArgumentException("not a task keyword: \"" + keyword + "\"");
      }
    }
  }
}
