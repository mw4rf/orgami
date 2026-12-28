package orgami.orgcore.tree;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * The first line of an entry, terminator included. Each part has its own token, and none is
 * mandatory except the stars and the space after them.
 */
public record HeadlineLine(Span span, List<Token> tokens) implements Container {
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

  /** Returns the priority cookie, brackets included. */
  public Optional<Span> priority() {
    return token(TokenKind.PRIORITY);
  }

  /** Returns whether the entry is commented out. */
  public boolean commented() {
    return token(TokenKind.COMMENT_KEYWORD).isPresent();
  }

  /** Returns the title; nothing if it is empty. */
  public Optional<Span> title() {
    return token(TokenKind.TITLE);
  }

  /** Returns the tag group, outer colons included. */
  public Optional<Span> tags() {
    return token(TokenKind.TAGS);
  }

  /** Returns the names in the tag group, in order, duplicates kept, empty names left out. */
  public List<String> tagNames(SourceText source) {
    return tags().stream()
        .flatMap(group -> Arrays.stream(source.text(group).split(":")))
        .filter(name -> !name.isEmpty())
        .toList();
  }

  public Optional<Span> trailingWhitespace() {
    return token(TokenKind.TRAILING_WHITESPACE);
  }
}
