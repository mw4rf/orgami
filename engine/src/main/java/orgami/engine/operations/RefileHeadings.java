package orgami.engine.operations;

import java.util.ArrayList;
import java.util.List;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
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
   */
  public static List<EntryInfo> of(FileOutline file, int maxLevel) {
    Document document = file.file().document();
    int stars = HeadingLevels.of(document).stars(maxLevel);
    List<EntryInfo> headings = new ArrayList<>();
    for (EntryInfo entry : file.entries()) {
      if (entry.entry().level() <= stars && !entry.title().isEmpty()) {
        headings.add(entry);
      }
    }
    return headings;
  }
}
