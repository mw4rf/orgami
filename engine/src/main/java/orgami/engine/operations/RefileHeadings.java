package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.tree.Document;

/**
 * The headings of a file that an entry can be moved under, as {@code org-refile-get-targets} lists
 * them for {@code :maxlevel}.
 */
public final class RefileHeadings {
  private RefileHeadings() {}

  /**
   * Returns the headings of the first levels, in text order. A headline without title is none, as
   * for Org. In a file with {@code #+STARTUP: odd} the second level has three stars.
   *
   * @param maxLevel the deepest level, at least 1
   * @param done whether those with a done keyword are there too, which Org leaves out with a {@code
   *     org-refile-target-verify-function} that says so
   */
  public static List<EntryInfo> of(FileOutline file, int maxLevel, boolean done) {
    TodoKeywords keywords = file.file().settings().keywords();
    Document document = file.file().document();
    int stars = HeadingLevels.of(document).stars(maxLevel);
    List<EntryInfo> headings = new ArrayList<>();
    for (EntryInfo entry : file.entries()) {
      if (entry.entry().level() <= stars
          && !entry.title().isEmpty()
          && (done || entry.keyword().filter(keywords::isDone).isEmpty())) {
        headings.add(entry);
      }
    }
    return headings;
  }
}
