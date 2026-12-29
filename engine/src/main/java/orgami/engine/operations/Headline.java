package orgami.engine.operations;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import orgami.orgcore.edit.EntryOutline;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.StatisticsCookie;
import orgami.orgcore.parser.OrgParser;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.HeadlineLine;

/**
 * The text of a headline without its line ending, and the ways in which Org rewrites it. Immutable:
 * each method returns the new line, read again, so that they can be chained.
 *
 * <p>A method changes the part it is named after and the blanks next to it as Org does, and leaves
 * the other characters. Only {@link #aligned} moves the tags.
 */
final class Headline {
  private static final String COMMENT = "COMMENT";

  private final SourceText source;
  private final SyntaxSettings syntax;
  private final HeadlineLine line;

  private Headline(String text, SyntaxSettings syntax) {
    this.source = SourceText.of(text);
    this.syntax = syntax;
    this.line = OrgParser.parse(source, syntax).allEntries().getFirst().headline();
  }

  /** Returns the headline of an entry of a file. */
  static Headline of(SourceText file, Entry entry, SyntaxSettings syntax) {
    return new Headline(file.text(place(file, entry)), syntax);
  }

  /**
   * Returns where the text of a headline is in its file: from the stars, after a byte order mark,
   * to the line ending. In a file with mixed ones a carriage return is a character of the title, as
   * for Emacs: no method here moves it, so no edit reaches it.
   */
  static Span place(SourceText file, Entry entry) {
    Span stars =
        entry.headline().tokens().stream()
            .filter(token -> file.charAt(token.span().start()) == '*')
            .findFirst()
            .orElseThrow()
            .span();
    return new Span(stars.start(), file.lineContentEnd(file.positionAt(stars.start()).line()));
  }

  String text() {
    return source.text();
  }

  HeadlineLine line() {
    return line;
  }

  /** Returns the title, empty if there is none. */
  String title() {
    return line.title().map(source::text).orElse("");
  }

  /**
   * Replaces, adds or removes the task keyword. One space is left on each side of it (oracle {@code
   * todo-replace-keyword-spaces}, {@code todo-add-keyword-spaces}).
   */
  Headline withKeyword(Optional<String> keyword) {
    String text = text();
    int start = line.level();
    int end = start;
    if (line.keyword().isPresent()) {
      end = line.keyword().get().end();
      int blanks = blanksEnd(end);
      end = blanks == text.length() ? blanks : spacesEnd(end);
    } else {
      end = spacesEnd(start);
    }
    String between = keyword.map(word -> " " + word + " ").orElse(" ");
    return changed(start, end, between);
  }

  /** Returns whether a tab separates the stars from the keyword; Org then sees no keyword. */
  boolean hasTabBeforeKeyword() {
    return line.keyword()
        .map(word -> text().substring(line.level(), word.start()).indexOf('\t') >= 0)
        .orElse(false);
  }

  /**
   * Changes the priority cookie where it is, adds one after the keyword, or removes it with one
   * space after it (oracle {@code priority-*}).
   *
   * @param priority what goes between {@code [#} and {@code ]}
   */
  Headline withPriority(Optional<String> priority) {
    Optional<String> cookie = priority.map(value -> "[#" + value + "]");
    if (line.priority().isPresent()) {
      Span old = line.priority().get();
      int end = Math.min(spacesEnd(old.end()), old.end() + (cookie.isPresent() ? 0 : 1));
      return changed(old.start(), end, cookie.orElse(""));
    }
    if (cookie.isEmpty()) {
      return this;
    }
    if (line.keyword().isPresent()) {
      int end = line.keyword().get().end();
      return changed(end, end, " " + cookie.get());
    }
    // Before a tab (oracle priority-add-tab-no-keyword).
    int start = spacesEnd(line.level());
    return changed(start, start, cookie.get() + " ");
  }

  /**
   * Replaces the title, and with it the word that comments the entry out and a priority cookie that
   * is not in first position (oracle {@code title-*}). The blanks around the new title are left
   * out, and those before the old one stay. Text that Org reads as a keyword, a cookie or tags is
   * read so afterwards.
   */
  Headline withTitle(String title) {
    int after =
        line.priorityIsFirst()
            ? line.priority().orElseThrow().end()
            : line.keyword().map(Span::end).orElse(line.level());
    int start = blanksEnd(after);
    String text = title.strip();
    String before = start == after ? " " : "";
    return line.tags()
        .map(tags -> changed(start, tags.start(), before + text + (text.isEmpty() ? "" : " ")))
        .orElseGet(() -> changed(start, text().length(), before + text));
  }

  /**
   * Replaces the group of tags and removes the blanks at the end of the line; the same tags leave
   * the line as it is (oracle {@code tags-*}). The new group is one space after the title until
   * {@link #aligned} moves it.
   */
  Headline withTags(List<String> tags) {
    if (tags.equals(line.tagNamesWithEmpty(source))) {
      return this;
    }
    int end = line.tags().map(Span::start).orElse(text().length());
    int start = end;
    while (start > line.level() && OrgCharacters.isBlank(text().charAt(start - 1))) {
      start--;
    }
    // The space after the stars makes the line a headline.
    String space = tags.isEmpty() && start > line.level() ? "" : " ";
    return changed(
        start, text().length(), space + (tags.isEmpty() ? "" : ":" + String.join(":", tags) + ":"));
  }

  /** Removes the word that comments the entry out, if there is one, and the blanks after it. */
  Headline withoutComment() {
    return line.commentKeyword()
        .map(word -> changed(word.start(), blanksEnd(word.end()), ""))
        .orElse(this);
  }

  /** Comments the entry out: the word goes after the stars, the keyword and the priority. */
  Headline withComment() {
    int after =
        line.priorityIsFirst()
            ? line.priority().orElseThrow().end()
            : line.keyword().map(Span::end).orElse(line.level());
    int at = blanksEnd(after);
    String before = at == after ? " " : "";
    return changed(at, at, before + COMMENT + (at == text().length() ? "" : " "));
  }

  /**
   * Moves the tags to a column, as {@code org-align-tags}: a positive one is where they start, a
   * negative one where they end. There is at least one space before them. If they already are in
   * the column, the blanks before them stay, tabs included.
   */
  Headline aligned(int column) {
    if (line.tags().isEmpty()) {
      return this;
    }
    String text = text();
    int start = line.tags().get().start();
    int blanks = start;
    while (OrgCharacters.isBlank(text.charAt(blanks - 1))) {
      blanks--;
    }
    int wanted = column >= 0 ? column : -column - DisplayWidth.of(source.text(line.tags().get()));
    int reached = DisplayWidth.column(text.substring(0, blanks));
    int target = Math.max(wanted, reached + 1);
    return DisplayWidth.column(text.substring(0, start)) == target
        ? this
        : changed(blanks, start, " ".repeat(target - reached));
  }

  /**
   * Fills the statistics cookies of the title. A text in the shape of a cookie inside a link or
   * verbatim text is none (oracle {@code cookie-in-link}).
   */
  Headline withCookies(Function<StatisticsCookie, String> content) {
    return filled(cookies(), content);
  }

  /** Fills all that has the shape of a cookie, anywhere on the line. */
  Headline withCookieShapes(Function<StatisticsCookie, String> content) {
    return filled(StatisticsCookie.findAll(source, new Span(0, source.length())), content);
  }

  boolean hasCookies() {
    return !cookies().isEmpty();
  }

  private List<StatisticsCookie> cookies() {
    return line.title().map(title -> InlineParser.all(source, title)).orElse(List.of()).stream()
        .filter(StatisticsCookie.class::isInstance)
        .map(StatisticsCookie.class::cast)
        .toList();
  }

  private Headline filled(
      List<StatisticsCookie> cookies, Function<StatisticsCookie, String> content) {
    StringBuilder text = new StringBuilder(text());
    for (StatisticsCookie cookie : cookies.reversed()) {
      text.replace(cookie.span().start(), cookie.span().end(), content.apply(cookie));
    }
    return new Headline(text.toString(), syntax);
  }

  /** Returns whether the line is read as an outline says. */
  boolean matches(EntryOutline outline) {
    return line.level() == outline.level()
        && line.keyword().map(source::text).equals(outline.keyword())
        && line.priority().map(source::text).equals(outline.priority())
        && line.commented() == outline.commented()
        && title().equals(outline.title())
        && line.tagNames(source).equals(outline.tags());
  }

  /** Replaces a part of the line; for the operations that rewrite another part of it. */
  Headline changed(int start, int end, String replacement) {
    String text = text();
    return new Headline(text.substring(0, start) + replacement + text.substring(end), syntax);
  }

  private int spacesEnd(int start) {
    int at = start;
    while (at < source.length() && source.charAt(at) == ' ') {
      at++;
    }
    return at;
  }

  private int blanksEnd(int start) {
    int at = start;
    while (at < source.length() && OrgCharacters.isBlank(source.charAt(at))) {
      at++;
    }
    return at;
  }

  /** Describes nothing of the content. */
  @Override
  public String toString() {
    return "Headline[length=" + source.length() + "]";
  }
}
