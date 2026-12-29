package orgami.engine.operations;

import java.util.List;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.LineEndings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Entry;

/**
 * The text of an entry and of those it contains, to be put in another file: {@link RefileAdd} adds
 * it there, and {@link RefileRemove} removes this text and no other from where it was.
 *
 * @param lines its lines, blank ones at the end included, without their endings. In a file with
 *     mixed ones the carriage return is a character of its line, and is there.
 */
public record MovedSubtree(List<String> lines) {
  public MovedSubtree {
    lines = List.copyOf(lines);
  }

  /**
   * Captures an entry as the user sees it.
   *
   * @param entry its place in {@code Document.allEntries}
   */
  public static MovedSubtree of(OrgFile file, int entry) {
    SourceText source = file.document().source();
    String text = source.text(file.document().allEntries().get(entry).span());
    if (source.lineEndings().style() == LineEndings.Style.CRLF) {
      text = text.replace("\r\n", "\n");
    }
    if (text.endsWith("\n")) {
      text = text.substring(0, text.length() - 1);
    }
    return new MovedSubtree(List.of(text.split("\n", -1)));
  }

  /** Returns the place after the last entry that an entry contains. */
  static int end(List<Entry> entries, int entry) {
    int end = entry + 1;
    while (end < entries.size() && entries.get(end).level() > entries.get(entry).level()) {
      end++;
    }
    return end;
  }

  /** Returns whether a line has a carriage return, which another file would read otherwise. */
  boolean hasCarriageReturn() {
    return lines.stream().anyMatch(line -> line.indexOf('\r') >= 0);
  }

  /** Describes the size only: the text is the user's. */
  @Override
  public String toString() {
    return "MovedSubtree[lines=" + lines.size() + "]";
  }
}
