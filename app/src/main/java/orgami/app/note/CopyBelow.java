package orgami.app.note;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.orgcore.edit.DocumentOutline;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;

/**
 * The text of an entry that has what is in the file and what was typed, when both have changed: the
 * text in the file, a blank line, the text that was typed; then the child entries in the file, then
 * those that were typed. What is the same in both is there once. Nothing outside the entry changes,
 * and no line is lost, moved to another level or marked.
 */
public final class CopyBelow {
  /** The names of the property whose values are identifiers; Org reads both without case. */
  private static final Set<String> ID = Set.of("ID", "ID+");

  /** What can be written, or why nothing can. */
  public sealed interface Result {
    /** The text for {@link Passage#request}. */
    record Text(String text) implements Result {
      @Override
      public String toString() {
        return "Text[length=" + text.length() + "]";
      }
    }

    /** A child entry would be there twice with one identifier. */
    record SameIdentifier() implements Result {}
  }

  private final Document file;
  private final Document typed;
  private final String newLine;

  private CopyBelow(Passage inFile, String mine) {
    this.file = read(inFile, inFile.text());
    this.typed = read(inFile, mine);
    this.newLine = inFile.newLine();
  }

  private static Document read(Passage passage, String text) {
    return OrgParser.parse(SourceText.of(text), passage.file().settings().syntax());
  }

  /**
   * Whether there can be a copy below. The text before the first headline, and a whole file, say
   * how the file is read: twice, they would say it otherwise.
   */
  public static boolean isPossible(Passage inFile) {
    return inFile.extent() == Extent.SECTION || inFile.extent() == Extent.SUBTREE;
  }

  /**
   * @param inFile the passage as it is in the file now
   * @param mine what was typed
   */
  public static Result of(Passage inFile, String mine) {
    CopyBelow both = new CopyBelow(inFile, mine);
    List<String> children = both.children(both.file);
    List<Entry> added =
        both.typed.entries().stream()
            .filter(entry -> !children.contains(both.whole(both.typed.source().text(entry.span()))))
            .toList();
    Set<String> known = identifiers(inFile.file().document());
    if (added.stream()
        .map(entry -> read(inFile, both.typed.source().text(entry.span())))
        .flatMap(entry -> identifiers(entry).stream())
        .anyMatch(known::contains)) {
      return new Result.SameIdentifier();
    }
    List<String> parts = new ArrayList<>();
    String lead = lead(both.file);
    String other = lead(both.typed);
    parts.add(both.whole(lead));
    if (!other.isBlank() && !both.whole(other).equals(both.whole(lead))) {
      if (!lead.isBlank() && !endsWithBlankLine(both.whole(lead))) {
        parts.add(both.newLine);
      }
      parts.add(both.whole(other));
    }
    parts.addAll(children);
    added.forEach(entry -> parts.add(both.whole(both.typed.source().text(entry.span()))));
    return new Result.Text(String.join("", parts));
  }

  private List<String> children(Document document) {
    return document.entries().stream()
        .map(entry -> whole(document.source().text(entry.span())))
        .toList();
  }

  /** The text above the first child entry. */
  private static String lead(Document document) {
    String text = document.source().text();
    return document.entries().isEmpty()
        ? text
        : text.substring(0, document.entries().getFirst().span().start());
  }

  /** Something may come after the last line. */
  private String whole(String text) {
    return text.isEmpty() || text.endsWith("\n") ? text : text + newLine;
  }

  private static boolean endsWithBlankLine(String text) {
    String[] lines = text.split("\n", -1);
    return lines.length > 1 && lines[lines.length - 2].isBlank();
  }

  private static Set<String> identifiers(Document document) {
    Set<String> found = new HashSet<>();
    for (EntryOutline entry : DocumentOutline.of(document).entries()) {
      entry.body().properties().stream()
          .filter(property ->
              ID.contains(property.key().toUpperCase(Locale.ROOT)) && !property.value().isBlank())
          .map(property -> property.value().strip())
          .forEach(found::add);
    }
    return found;
  }
}
