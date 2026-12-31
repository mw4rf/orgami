package orgami.app.links;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.links.Backlinks.Backlink;
import orgami.engine.links.FoundLink;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * What links to an entry or to a file, as the window lists it. Immutable.
 *
 * @param rows each entry that has a link, or file that has one before its first headline, once; the
 *     first {@link #LIMIT}
 * @param total how many there are
 */
public record LinkedFrom(List<Row> rows, int total) {
  /** How many rows are shown. */
  public static final int LIMIT = 50;

  /** How long a line may be. */
  static final int LENGTH = 160;

  private static final String CUT = "…";

  public static final LinkedFrom NONE = new LinkedFrom(List.of(), 0);

  /**
   * An entry or a file that links here.
   *
   * @param entry empty if the link is before the first headline
   * @param place the file and the titles above the entry
   * @param line the line of its first link, with what is shown of its links; empty if this link is
   *     in the title
   * @param links how many links it has to the place
   */
  public record Row(
      Path file, Optional<EntryInfo> entry, String name, String place, String line, int links) {
    /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Row[links=" + links + "]";
    }
  }

  public LinkedFrom {
    rows = List.copyOf(rows);
  }

  /** Lists links, in the order that they have. Reads the text of the files. */
  public static LinkedFrom of(List<Backlink> links, WorkspaceContent content, PlaceNames names) {
    Map<EntryInfo, List<FoundLink>> ofEntries = new IdentityHashMap<>();
    Map<Path, List<FoundLink>> ofFiles = new LinkedHashMap<>();
    List<List<FoundLink>> holders = new ArrayList<>();
    for (Backlink link : links) {
      FoundLink found = link.link();
      List<FoundLink> holder =
          found.entry().isPresent()
              ? ofEntries.get(found.entry().get())
              : ofFiles.get(found.file());
      if (holder == null) {
        holder = new ArrayList<>(1);
        holders.add(holder);
        if (found.entry().isPresent()) {
          ofEntries.put(found.entry().get(), holder);
        } else {
          ofFiles.put(found.file(), holder);
        }
      }
      holder.add(found);
    }
    return new LinkedFrom(
        holders.stream().limit(LIMIT).map(holder -> row(holder, content, names)).toList(),
        holders.size());
  }

  private static Row row(List<FoundLink> links, WorkspaceContent content, PlaceNames names) {
    FoundLink first = links.getFirst();
    boolean inTitle =
        first
            .entry()
            .flatMap(entry -> entry.entry().headline().title())
            .filter(first.context()::equals)
            .isPresent();
    return new Row(
        first.file(),
        first.entry(),
        names.name(first.file(), first.entry()),
        PlaceNames.place(first.file(), first.entry(), content),
        inTitle
            ? ""
            : content
                .outline(first.file())
                .map(FileOutline::file)
                .map(file -> line(file.document().source(), first))
                .orElse(""),
        links.size());
  }

  /** Returns the line that a link starts on, cut around the link if it is long. */
  static String line(SourceText source, FoundLink found) {
    Span context = found.context();
    int number = source.positionAt(found.link().span().start()).line();
    int from = Math.max(context.start(), source.lineStart(number));
    int to = Math.min(context.end(), source.lineContentEnd(number));
    StringBuilder shown = new StringBuilder();
    int link = 0;
    int at = from;
    for (Link one :
        InlineParser.all(source, context).stream()
            .filter(Link.class::isInstance)
            .map(Link.class::cast)
            .toList()) {
      Span span = one.span();
      if (span.start() < at || span.start() >= to) {
        continue;
      }
      shown.append(source.text(), at, span.start());
      if (span.start() == found.link().span().start()) {
        link = shown.length();
      }
      shown.append(shown(one, source));
      at = span.end();
    }
    if (at < to) {
      shown.append(source.text(), at, to);
    }
    return cut(shown.toString(), link);
  }

  private static String shown(Link link, SourceText source) {
    return link.description()
        .map(source::text)
        .orElseGet(() -> source.text(link.target()))
        .replaceAll("\\R[ \t]*", " ");
  }

  private static String cut(String line, int link) {
    String all = line.strip();
    if (all.length() <= LENGTH) {
      return all;
    }
    int at = Math.max(0, link - (line.length() - line.stripLeading().length()));
    int start = Math.clamp(at - LENGTH / 4L, 0, all.length() - LENGTH);
    int end = start + LENGTH;
    // Half a character is no text.
    if (Character.isLowSurrogate(all.charAt(start))) {
      start++;
    }
    if (end < all.length() && Character.isLowSurrogate(all.charAt(end))) {
      end--;
    }
    return (start > 0 ? CUT : "")
        + all.substring(start, end).strip()
        + (end < all.length() ? CUT : "");
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "LinkedFrom[total=" + total + "]";
  }
}
