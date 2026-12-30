package orgami.engine.links;

import java.util.List;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.Operation;
import orgami.engine.operations.ReplaceBody;
import orgami.engine.operations.ReplaceBody.Extent;
import orgami.engine.operations.SetTitle;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * Makes the words of a {@link Mention} a link: an edit of the text of its entry, or of the text
 * before the first headline (plan/FIDELITY.md, F19), or a change of its title (F08). Pure: it
 * changes nothing.
 */
public final class MentionLink {
  private MentionLink() {}

  /** Why no link can be written in the place of the words, wherever it leads. */
  public enum Obstacle {
    /** They are in the drawer of the log of an entry, where only Org's own commands write. */
    LOG,
    /** They are in the title of an entry that is commented out, which F08 would bring back. */
    COMMENTED
  }

  /** Returns what keeps the words from being edited, if anything does. */
  public static Optional<Obstacle> obstacle(Mention mention) {
    if (!mention.inTitle()) {
      return within(body(mention), mention.words()) ? Optional.empty() : Optional.of(Obstacle.LOG);
    }
    return mention.entry().orElseThrow().entry().headline().commented()
        ? Optional.of(Obstacle.COMMENTED)
        : Optional.empty();
  }

  /** Returns the description that the link has: the words, on one line. */
  public static String description(Mention mention) {
    return FileTargets.words(mention.file().file().document().source().text(mention.words()));
  }

  /**
   * Returns the operation that writes a link in the place of the words, for the entry of the
   * mention, or for its file if it has none. It refuses a text that is not the one that was
   * searched; a change of a title does not look at that: designate its entry by its content.
   *
   * @param link as {@link LinkWriter} gives it, with {@link #description}
   * @return nothing if the words cannot be edited, or if Org would not read the link there, such as
   *     one that has a bar in a table or words of a formula
   */
  public static Optional<Operation> writing(Mention mention, String link) {
    if (obstacle(mention).isPresent() || !isReadBack(mention, link)) {
      return Optional.empty();
    }
    OrgFile file = mention.file().file();
    SourceText source = file.document().source();
    Span words = mention.words();
    if (mention.inTitle()) {
      Span title = mention.context();
      return Optional.of(
          new SetTitle(
              source.text(new Span(title.start(), words.start()))
                  + link
                  + source.text(new Span(words.end(), title.end()))));
    }
    Span place = body(mention);
    String before = ReplaceBody.body(file, index(mention), extent(mention));
    String head = source.text(new Span(place.start(), words.start()));
    String tail = source.text(new Span(words.end(), place.end()));
    // The text to edit has the line endings of an editor.
    boolean asItIs = before.length() == place.length();
    return Optional.of(
        new ReplaceBody(
            extent(mention),
            before,
            asItIs
                ? head + link + tail
                : head.replace("\r\n", "\n") + link + tail.replace("\r\n", "\n")));
  }

  private static Extent extent(Mention mention) {
    return mention.entry().isPresent() ? Extent.SECTION : Extent.BEFORE_FIRST_HEADLINE;
  }

  private static Span body(Mention mention) {
    return ReplaceBody.span(mention.file().file(), index(mention), extent(mention));
  }

  /** Returns the place of the entry in {@code Document.allEntries}, or 0. */
  private static int index(Mention mention) {
    List<EntryInfo> entries = mention.file().entries();
    return mention.entry().map(entries::indexOf).orElse(0);
  }

  private static boolean within(Span outer, Span inner) {
    return outer.start() <= inner.start() && inner.end() <= outer.end();
  }

  private static boolean isReadBack(Mention mention, String link) {
    OrgFile file = mention.file().file();
    String text = file.document().source().text();
    Span words = mention.words();
    SourceText after =
        SourceText.of(text.substring(0, words.start()) + link + text.substring(words.end()));
    Span place = new Span(words.start(), words.start() + link.length());
    OrgFile changed =
        new OrgFile(file.path(), OrgParser.parse(after, file.settings().syntax()), file.settings());
    FileOutline outline = FileOutline.of(changed);
    Optional<EntryInfo> entry =
        mention.entry().isPresent() && index(mention) < outline.entries().size()
            ? Optional.of(outline.entries().get(index(mention)))
            : Optional.empty();
    return FoundLink.all(outline).stream().anyMatch(found -> found.link().span().equals(place))
        // The reader of orgami does not know them.
        && UnreadPlaces.of(outline, entry)
            .areThoseOf(UnreadPlaces.of(mention.file(), mention.entry()), words, place);
  }
}
