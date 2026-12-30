package orgami.engine.preferences;

import java.util.List;

/**
 * Section {@code projects}: what a project is, and what keeps it going, as {@code
 * org-stuck-projects}.
 *
 * @param match the query that selects the projects, not checked here
 * @param nextKeywords an entry with one of these states keeps its project going, whether its file
 *     declares the word or not; {@link #ANY} stands for every open state
 * @param nextTags the same for the tags of the entry itself; {@link #ANY} stands for every tag
 * @param nextText a text that does the same anywhere in the project, letter case included; none if
 *     it is blank. Org takes a regular expression there
 */
public record ProjectPreferences(
    String match, List<String> nextKeywords, List<String> nextTags, String nextText) {
  /** In a list, everything of its kind. */
  public static final String ANY = "*";

  public static final ProjectPreferences DEFAULTS =
      new ProjectPreferences(
          "level:2 not todo:DONE", List.of("TODO", "NEXT", "NEXTACTION"), List.of(), "");

  public ProjectPreferences {
    nextKeywords = List.copyOf(nextKeywords);
    nextTags = List.copyOf(nextTags);
  }
}
