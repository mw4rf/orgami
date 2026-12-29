package orgami.engine.index;

import java.nio.file.Path;
import java.util.Optional;
import orgami.orgcore.inline.Link;

/**
 * A link {@code id:…}.
 *
 * @param entry the entry that has the link in its title or its body; nothing before the first
 *     headline
 * @param target what follows {@code id:}, search option included
 */
public record IdLink(Path file, Optional<EntryInfo> entry, Link link, String target) {
  private static final String OPTION = "::";

  /** Returns the target without the search option that may follow {@code ::}. */
  static String withoutOption(String target) {
    int option = target.indexOf(OPTION);
    return option < 0 ? target : target.substring(0, option);
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "IdLink[span=" + link.span() + "]";
  }
}
