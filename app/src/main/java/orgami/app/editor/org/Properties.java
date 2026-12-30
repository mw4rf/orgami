package orgami.app.editor.org;

import java.util.Optional;

/** Writes what {@link LineImage#properties} is: the drawers of some entries, and nothing else. */
public final class Properties {
  private Properties() {}

  /**
   * Adds an entry, with a headline that has no title.
   *
   * @param level 0 for what is before the first headline, which has none
   * @param drawer its property drawer as it is written
   */
  public static void add(StringBuilder text, int level, Optional<String> drawer) {
    if (level > 0) {
      text.repeat('*', level).append(" \n");
    }
    drawer.ifPresent(written -> {
      // A mixture of line ends would make each carriage return a character of its line.
      text.append(written.replace("\r\n", "\n"));
      if (!written.endsWith("\n")) {
        text.append('\n');
      }
    });
  }
}
