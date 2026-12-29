package orgami.engine.links;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.ZerothSection;

/**
 * A link of a file, of any kind.
 *
 * @param entry the entry that has the link in its title or its body; nothing before the first
 *     headline
 * @param context what to show around the link: the title that has it, or else the whole lines of
 *     its paragraph, of the item that has it as its term or of its row, without the last line
 *     ending
 */
public record FoundLink(Path file, Optional<EntryInfo> entry, Link link, Span context) {

  /** Returns the links of a file where Org sees objects, in text order. */
  public static List<FoundLink> all(FileOutline outline) {
    SourceText source = outline.file().document().source();
    List<FoundLink> found = new ArrayList<>();
    outline
        .file()
        .document()
        .zerothSection()
        .map(ZerothSection::span)
        .filter(span -> mayHaveLink(source, span))
        .ifPresent(_ ->
            ObjectTexts.of(outline.file().document().zerothSection().orElseThrow())
                .forEach(text -> add(found, outline, Optional.empty(), text, lines(source, text))));
    for (EntryInfo entry : outline.entries()) {
      Optional<EntryInfo> holder = Optional.of(entry);
      entry
          .entry()
          .headline()
          .title()
          .ifPresent(title -> add(found, outline, holder, title, title));
      entry
          .entry()
          .section()
          .filter(section -> mayHaveLink(source, section.span()))
          .ifPresent(section ->
              ObjectTexts.of(section)
                  .forEach(text -> add(found, outline, holder, text, lines(source, text))));
    }
    return List.copyOf(found);
  }

  /** Returns the lines that a text is on. */
  private static Span lines(SourceText source, Span text) {
    int first = source.positionAt(text.start()).line();
    int last = source.positionAt(Math.max(text.start(), text.end() - 1)).line();
    // A text that is empty at the end of the file is on no line.
    return last < source.lineCount()
        ? new Span(source.lineStart(first), source.lineContentEnd(last))
        : text;
  }

  private static void add(
      List<FoundLink> found,
      FileOutline outline,
      Optional<EntryInfo> holder,
      Span text,
      Span context) {
    SourceText source = outline.file().document().source();
    if (mayHaveLink(source, text)) {
      InlineParser.all(source, text).stream()
          .filter(Link.class::isInstance)
          .map(Link.class::cast)
          .forEach(link -> found.add(new FoundLink(outline.file().path(), holder, link, context)));
    }
  }

  /** Every link has a type and a colon, or two brackets; looking for them is fast. */
  private static boolean mayHaveLink(SourceText source, Span span) {
    return source.text().indexOf(':', span.start(), span.end()) >= 0
        || source.text().indexOf("[[", span.start(), span.end()) >= 0;
  }

  /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FoundLink[span=" + link.span() + "]";
  }
}
