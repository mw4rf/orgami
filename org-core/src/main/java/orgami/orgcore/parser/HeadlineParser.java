package orgami.orgcore.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.HeadlineLine;
import orgami.orgcore.tree.Token;
import orgami.orgcore.tree.TokenKind;

/** Splits a headline line into its parts (plan/ORG-FORMAT.md §2). */
final class HeadlineParser {
  private static final String COMMENT = "COMMENT";

  private final SourceText source;
  private final SyntaxSettings settings;

  /** Parts of the line being read, and the offset up to which they cover it. */
  private List<Token> tokens;

  private int at;

  HeadlineParser(SourceText source, SyntaxSettings settings) {
    this.source = source;
    this.settings = settings;
  }

  /**
   * Returns the number of stars of a headline that starts at an offset, or 0 if the text there is
   * not a headline: stars and one space, whatever surrounds the line. A tab does not do.
   */
  static int level(SourceText source, int start, int contentEnd) {
    int at = start;
    while (at < contentEnd && source.charAt(at) == '*') {
      at++;
    }
    return at < contentEnd && source.charAt(at) == ' ' ? at - start : 0;
  }

  /**
   * Parses the headline that starts at an offset.
   *
   * @param contentEnd offset of the line terminator
   * @param end offset after the line terminator
   */
  HeadlineLine parse(int start, int contentEnd, int end) {
    tokens = new ArrayList<>(8);
    at = start;
    Optional<Span> cookieInTitle = Optional.empty();
    Optional<Span> commentInTitle = Optional.empty();
    int starsEnd = start + level(source, start, contentEnd);
    take(TokenKind.STARS, starsEnd);

    // From the end first: a line may be nothing but stars and tags.
    int tagsEnd = Blanks.skipBack(source, starsEnd + 1, contentEnd);
    int tagsStart = tagGroupStart(starsEnd, tagsEnd);
    int textEnd = Blanks.skipBack(source, starsEnd + 1, tagsStart);

    take(TokenKind.WHITESPACE, Blanks.skip(source, at, contentEnd));
    if (at < textEnd) {
      int keywordEnd = wordEnd(at, textEnd, contentEnd);
      if (keywordEnd > at && settings.todoKeywords().contains(text(at, keywordEnd))) {
        take(TokenKind.TODO_KEYWORD, keywordEnd);
        take(TokenKind.WHITESPACE, Blanks.skip(source, at, textEnd));
      }
      int cookieEnd = cookieEnd(at, textEnd);
      if (cookieEnd > at) {
        take(TokenKind.PRIORITY, cookieEnd);
        int commentStart = afterCookie(cookieEnd, textEnd);
        take(TokenKind.WHITESPACE, Blanks.skip(source, at, textEnd));
        takeComment(commentEnd(commentStart, textEnd, contentEnd), textEnd);
      } else {
        cookieInTitle = firstCookie(at, textEnd);
        if (cookieInTitle.isEmpty()) {
          takeComment(commentEnd(at, textEnd, contentEnd), textEnd);
        } else {
          int commentStart = afterCookie(cookieInTitle.get().end(), textEnd);
          int commentEnd = commentEnd(commentStart, textEnd, contentEnd);
          if (commentEnd > commentStart) {
            commentInTitle = Optional.of(new Span(commentStart, commentEnd));
          }
        }
      }
      take(TokenKind.TITLE, textEnd);
    }
    if (tagsStart < tagsEnd) {
      take(TokenKind.WHITESPACE, tagsStart);
      take(TokenKind.TAGS, tagsEnd);
    }
    take(TokenKind.TRAILING_WHITESPACE, contentEnd);
    take(TokenKind.LINE_END, end);
    return new HeadlineLine(new Span(start, end), tokens, cookieInTitle, commentInTitle);
  }

  /** Adds a token from the current offset to another one, unless it would be empty. */
  private void take(TokenKind kind, int end) {
    if (end > at) {
      tokens.add(new Token(new Span(at, end), kind));
      at = end;
    }
  }

  private void takeComment(int commentEnd, int textEnd) {
    if (commentEnd > at) {
      take(TokenKind.COMMENT_KEYWORD, commentEnd);
      take(TokenKind.WHITESPACE, Blanks.skip(source, at, textEnd));
    }
  }

  /**
   * Returns where the word that comments the entry out must start after a priority cookie. Org
   * skips one space there and no more: after two spaces or a tab the word is title text (oracle
   * {@code syntax/comment.org}).
   */
  private int afterCookie(int cookieEnd, int textEnd) {
    return cookieEnd < textEnd && source.charAt(cookieEnd) == ' ' ? cookieEnd + 1 : cookieEnd;
  }

  /** Returns the end of the word {@code COMMENT} at an offset, or the offset itself. */
  private int commentEnd(int start, int textEnd, int contentEnd) {
    int end = wordEnd(start, textEnd, contentEnd);
    return end - start == COMMENT.length() && text(start, end).equals(COMMENT) ? end : start;
  }

  private String text(int start, int end) {
    return source.text(new Span(start, end));
  }

  /**
   * Returns the end of the word at an offset, or the offset itself if the word is followed by
   * something else than a space or the end of the line. Emacs reads {@code TODO} before a tab as
   * title text.
   */
  private int wordEnd(int start, int textEnd, int contentEnd) {
    int end = start;
    while (end < textEnd && !Blanks.isBlank(source.charAt(end))) {
      end++;
    }
    return end == contentEnd || source.charAt(end) == ' ' ? end : start;
  }

  /**
   * Verify V-01, settled by the oracle (Org 9.8.7): the priority is the first valid cookie of the
   * line, also after words, glued to them or inside markup. The configured range does not count.
   */
  private Optional<Span> firstCookie(int start, int textEnd) {
    for (int i = start; i < textEnd; i++) {
      int end = cookieEnd(i, textEnd);
      if (end > i) {
        return Optional.of(new Span(i, end));
      }
    }
    return Optional.empty();
  }

  /**
   * Returns the end of the priority cookie at an offset, or the offset itself if there is none:
   * {@code [#X]} where X is a letter from A to Z or a number from 0 to 64 without leading zero. No
   * space is needed after it.
   */
  private int cookieEnd(int start, int textEnd) {
    if (textEnd - start < 4 || source.charAt(start) != '[' || source.charAt(start + 1) != '#') {
      return start;
    }
    char first = source.charAt(start + 2);
    char second = source.charAt(start + 3);
    if (second == ']') {
      return isPriorityLetter(first) || isAsciiDigit(first) ? start + 4 : start;
    }
    boolean twoDigits =
        first != '0'
            && isAsciiDigit(first)
            && isAsciiDigit(second)
            && (first - '0') * 10 + second - '0' <= 64;
    return twoDigits && start + 4 < textEnd && source.charAt(start + 4) == ']' ? start + 5 : start;
  }

  /**
   * V-07: Org defines priorities with capitals, but its parser looks for them with the folding of
   * its caller, on by default in a buffer, and reads {@code [#a]} too. No letter beyond ASCII does
   * (oracle {@code syntax/letter-case.org}, {@code priority: a}).
   */
  private static boolean isPriorityLetter(char c) {
    return c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z';
  }

  /**
   * Returns the start of the tag group that ends at {@code end}, or {@code end} if there is none. A
   * group is between colons and follows a space or a tab.
   */
  private int tagGroupStart(int starsEnd, int end) {
    if (source.charAt(end - 1) != ':') {
      return end;
    }
    String text = source.text();
    int start = end;
    while (start > starsEnd) {
      int c = text.codePointBefore(start);
      if (c != ':' && !isTagCharacter(c)) {
        break;
      }
      start -= Character.charCount(c);
    }
    boolean group =
        end - start >= 3 && source.charAt(start) == ':' && Blanks.isBlank(source.charAt(start - 1));
    return group ? start : end;
  }

  /**
   * Verify V-03, settled by the oracle (Org 9.8.7): the Unicode categories L, M, Nl and Nd, and
   * {@code _}, {@code @}, {@code #} and {@code %}.
   */
  private static boolean isTagCharacter(int c) {
    return switch (c) {
      case '_', '@', '#', '%' -> true;
      default ->
          switch (Character.getType(c)) {
            case Character.UPPERCASE_LETTER,
                Character.LOWERCASE_LETTER,
                Character.TITLECASE_LETTER,
                Character.MODIFIER_LETTER,
                Character.OTHER_LETTER,
                Character.LETTER_NUMBER,
                Character.DECIMAL_DIGIT_NUMBER,
                Character.NON_SPACING_MARK,
                Character.COMBINING_SPACING_MARK,
                Character.ENCLOSING_MARK ->
                true;
            default -> false;
          };
    };
  }

  private static boolean isAsciiDigit(char c) {
    return c >= '0' && c <= '9';
  }
}
