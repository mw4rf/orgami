package orgami.orgcore.tree;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * The first line of an entry, terminator included. Each part has its own token, and none is
 * mandatory except the stars and the space after them.
 *
 * <p>The priority cookie may be anywhere (V-01). In first position, directly after the stars or the
 * keyword, it is a token of its own and the title starts after it. Elsewhere it stays inside the
 * title, whose text is never cut: the title is then one token, and {@code cookieInTitle} points
 * into it without being a child. The word {@code COMMENT} that follows such a cookie is treated
 * alike, with {@code commentInTitle}.
 *
 * @param cookieInTitle the priority cookie when it is not in first position
 * @param commentInTitle the word that comments the entry out when it follows {@code cookieInTitle}
 */
public record HeadlineLine(
    Span span, List<Token> tokens, Optional<Span> cookieInTitle, Optional<Span> commentInTitle)
    implements Container {
  public HeadlineLine {
    tokens = List.copyOf(tokens);
  }

  @Override
  public List<Token> children() {
    return tokens;
  }

  /** Returns the number of stars, 1 or more. */
  public int level() {
    return token(TokenKind.STARS).orElseThrow().length();
  }

  public Optional<Span> keyword() {
    return token(TokenKind.TODO_KEYWORD);
  }

  /**
   * Returns the priority cookie, brackets included, wherever it is on the line. Its letter may be
   * in lower case, and is then another priority: for Emacs {@code [#a]} has the value 97 and {@code
   * [#A]} the value 65, so that it comes after every capital.
   */
  public Optional<Span> priority() {
    return token(TokenKind.PRIORITY).or(() -> cookieInTitle);
  }

  /** Returns whether there is a priority cookie directly after the stars or the keyword. */
  public boolean priorityIsFirst() {
    return token(TokenKind.PRIORITY).isPresent();
  }

  /** Returns whether the entry is commented out (plan/ORG-FORMAT.md §2). */
  public boolean commented() {
    return commentKeyword().isPresent();
  }

  /** Returns the word that comments the entry out, wherever it is on the line. */
  public Optional<Span> commentKeyword() {
    return token(TokenKind.COMMENT_KEYWORD).or(() -> commentInTitle);
  }

  /** Returns the title as written; nothing if it is empty. */
  public Optional<Span> title() {
    return token(TokenKind.TITLE);
  }

  /** Returns the tag group, outer colons included. */
  public Optional<Span> tags() {
    return token(TokenKind.TAGS);
  }

  /**
   * Returns the tags of the entry as written, in order, duplicates kept. The empty names of a group
   * such as {@code :a::b:} are left out: nothing can be searched, inherited or displayed under
   * them. {@link #tagNamesWithEmpty} has them.
   */
  public List<String> tagNames(SourceText source) {
    return tagSpans(source).stream().map(source::text).toList();
  }

  /** Returns where each name of {@link #tagNames} is, without colons. */
  public List<Span> tagSpans(SourceText source) {
    return allTagSpans(source).stream().filter(name -> !name.isEmpty()).toList();
  }

  /** Returns all that is between the colons of the tag group, empty names included, as Org does. */
  public List<String> tagNamesWithEmpty(SourceText source) {
    return allTagSpans(source).stream().map(source::text).toList();
  }

  private List<Span> allTagSpans(SourceText source) {
    if (tags().isEmpty()) {
      return List.of();
    }
    Span group = tags().get();
    List<Span> names = new ArrayList<>();
    int start = group.start() + 1;
    for (int at = start; at < group.end(); at++) {
      if (source.charAt(at) == ':') {
        names.add(new Span(start, at));
        start = at + 1;
      }
    }
    return names;
  }

  public Optional<Span> trailingWhitespace() {
    return token(TokenKind.TRAILING_WHITESPACE);
  }
}
