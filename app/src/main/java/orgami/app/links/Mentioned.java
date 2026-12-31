package orgami.app.links;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.links.Mention;
import orgami.engine.links.MentionLink;
import orgami.engine.links.Mentions;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.store.FileSnapshot;
import orgami.store.ReadOnlyReason;

/**
 * Where the title of an entry or of a file is written without a link to it, as the window lists it.
 * Immutable.
 *
 * @param of what is mentioned; empty if nothing is listed
 * @param rows the first places, one by one
 * @param total how many there are
 * @param cut whether there may be more than that
 */
public record Mentioned(Optional<Target> of, List<Row> rows, int total, boolean cut) {
  /** How much is shown of a line that is long. */
  static final int LENGTH = 160;

  private static final int BEFORE = 50;
  private static final String CUT = "…";

  public static final Mentioned NONE = new Mentioned(Optional.empty(), List.of(), 0, false);

  /**
   * What is mentioned.
   *
   * @param entry empty for the file as a whole
   */
  public record Target(Path file, Optional<EntryInfo> entry) {}

  /**
   * A place that mentions it.
   *
   * @param name the title of the entry or of the file that has the words
   * @param place the file and the titles above the entry
   * @param before the text of the line before the words, with what is shown of its links; that of
   *     the title if the words are in it
   * @param readOnly why the file cannot be written, if so
   * @param obstacle why the words cannot be made a link, if so
   */
  public record Row(
      Mention mention,
      String name,
      String place,
      String before,
      String words,
      String after,
      Optional<ReadOnlyReason> readOnly,
      Optional<MentionLink.Obstacle> obstacle) {
    /** Whether a link can be asked for. */
    public boolean canBeLinked() {
      return readOnly.isEmpty() && obstacle.isEmpty();
    }

    /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Row[" + mention + "]";
    }
  }

  public Mentioned {
    rows = List.copyOf(rows);
  }

  /**
   * Looks for what mentions something, in the files that a state has. Reads the text of all of
   * them.
   *
   * @param target of the same state
   * @param limit how many rows there are at most
   * @param dropped asked while it searches; what is returned after it said yes means nothing
   */
  public static Mentioned of(
      Target target,
      WorkspaceContent content,
      PlaceNames names,
      int limit,
      BooleanSupplier dropped) {
    Mentions found =
        target.entry().isPresent()
            ? Mentions.of(content.index(), target.entry().get(), limit, dropped)
            : content
                .outline(target.file())
                .map(file -> Mentions.of(content.index(), file, limit, dropped))
                .orElse(Mentions.NONE);
    return found.total() == 0
        ? NONE
        : new Mentioned(
            Optional.of(target),
            found.first().stream().map(mention -> row(mention, content, names)).toList(),
            found.total(),
            found.isCut());
  }

  private static Row row(Mention mention, WorkspaceContent content, PlaceNames names) {
    Path file = mention.file().file().path();
    SourceText source = mention.file().file().document().source();
    Span words = mention.words();
    List<Link> links =
        InlineParser.all(source, mention.context()).stream()
            .filter(Link.class::isInstance)
            .map(Link.class::cast)
            .toList();
    String before =
        shown(source, links, new Span(mention.context().start(), words.start())).stripLeading();
    String after =
        shown(source, links, new Span(words.end(), mention.context().end())).stripTrailing();
    String set = MentionLink.description(mention);
    if (before.length() + set.length() + after.length() > LENGTH) {
      before = before.length() <= BEFORE ? before : CUT + end(before, BEFORE);
      set = start(set, LENGTH);
      after = start(after, Math.max(0, LENGTH - before.length() - set.length()));
    }
    return new Row(
        mention,
        names.name(file, mention.entry()),
        PlaceNames.place(file, mention.entry(), content),
        before,
        set,
        after,
        Optional.ofNullable(content.files().get(file))
            .map(FileSnapshot::readOnlyReasons)
            .flatMap(reasons -> reasons.stream().findFirst()),
        MentionLink.obstacle(mention));
  }

  /** Returns a part of a text on one line, in which each link is what is shown of it. */
  private static String shown(SourceText source, List<Link> links, Span part) {
    List<String> pieces = new ArrayList<>();
    int at = part.start();
    for (Link link : links) {
      if (link.span().start() >= at && link.span().end() <= part.end()) {
        pieces.add(source.text(new Span(at, link.span().start())));
        pieces.add(source.text(link.description().orElse(link.target())));
        at = link.span().end();
      }
    }
    pieces.add(source.text(new Span(at, part.end())));
    return String.join("", pieces).replaceAll("\\R[ \t]*", " ");
  }

  private static String start(String text, int length) {
    if (text.length() <= length) {
      return text;
    }
    // Half a character is no text.
    int end =
        length > 0 && Character.isHighSurrogate(text.charAt(length - 1)) ? length - 1 : length;
    return text.substring(0, end) + CUT;
  }

  private static String end(String text, int length) {
    int start = text.length() - length;
    return text.substring(Character.isLowSurrogate(text.charAt(start)) ? start + 1 : start);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Mentioned[total=" + total + "]";
  }
}
