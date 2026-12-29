package orgami.cli.corpus;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import orgami.orgcore.parser.SyntaxSettings;

/** The task keywords given on the command line, in their order. */
record Keywords(List<String> words) {
  /** Org's own defaults. */
  static final Keywords DEFAULTS = new Keywords(List.of("TODO", "DONE"));

  /**
   * Reads {@code A,B|C,D}: active keywords, then done ones. The difference does not matter here,
   * but is written as in the settings of Org.
   *
   * @throws IllegalArgumentException if there is no keyword or if one cannot be a keyword
   */
  static Keywords parse(String text) {
    Set<String> words = new LinkedHashSet<>(Arrays.asList(text.split("[,|]", -1)));
    Keywords keywords = new Keywords(List.copyOf(words));
    keywords.settings();
    return keywords;
  }

  SyntaxSettings settings() {
    return new SyntaxSettings(Set.copyOf(words));
  }
}
