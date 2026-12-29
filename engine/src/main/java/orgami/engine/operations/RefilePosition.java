package orgami.engine.operations;

import java.util.List;
import java.util.Optional;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/** Finds the entry before which a refiled one goes, or the number of entries for the end. */
final class RefilePosition {
  private RefilePosition() {}

  /**
   * @param heading the new parent; empty for the first level of the file
   * @param moved the first entry of the subtree if it is in this file, else -1
   */
  static int of(Document document, Optional<Integer> heading, RefilePlace place, int moved) {
    List<Entry> entries = document.allEntries();
    if (heading.isPresent()) {
      return switch (place) {
        case FIRST -> heading.get() + 1;
        case LAST -> OutlinePaths.subtreeEnd(entries, heading.get());
      };
    }
    return switch (place) {
      case FIRST -> firstOfFile(document, moved);
      case LAST -> entries.size();
    };
  }

  /**
   * Before the first headline if there is text before it. Otherwise Org goes to the second one of
   * the file (oracle {@code refile-top-level-first-headline-first}, {@code
   * refile-file-byte-order-mark}), and so between the first entry and its children if it has some;
   * they would get another parent, so the entry then goes before the first one (plan/FIDELITY.md,
   * "Where orgami does not follow Emacs").
   */
  private static int firstOfFile(Document document, int moved) {
    List<Entry> entries = document.allEntries();
    if (entries.isEmpty() || moved == 0) {
      return 0;
    }
    String before = document.source().text().substring(0, entries.getFirst().span().start());
    if (!before.isEmpty() && !before.equals("\uFEFF")) {
      return 0;
    }
    int next = moved == 1 ? OutlinePaths.subtreeEnd(entries, moved) : 1;
    boolean hasChildren =
        next < entries.size() && entries.get(next).level() > entries.getFirst().level();
    return hasChildren ? 0 : next;
  }
}
