package orgami.engine.settings;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Splits the value of a keyword line as Emacs does, at ASCII white space. */
final class Words {
  private static final Pattern SPACE = Pattern.compile("[ \\t\\n\\x0B\\f\\r]+");

  private Words() {}

  /** Returns the words of a text, none of them empty. */
  static List<String> of(String text) {
    return Arrays.stream(SPACE.split(text)).filter(word -> !word.isEmpty()).toList();
  }
}
