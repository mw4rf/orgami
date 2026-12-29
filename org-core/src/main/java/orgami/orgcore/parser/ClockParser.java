package orgami.orgcore.parser;

import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.timestamp.DateRange;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.timestamp.OrgTimestamp;
import orgami.orgcore.timestamp.TimestampParser;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.TimestampNode;
import orgami.orgcore.tree.TokenKind;

/** Reads clock lines (plan/ORG-FORMAT.md §6). */
final class ClockParser {
  private static final String CLOCK = "CLOCK";
  private static final String ARROW = "=>";

  private final Lines lines;
  private final SourceText source;

  ClockParser(Lines lines) {
    this.lines = lines;
    this.source = lines.source();
  }

  /**
   * Returns the clock on a line: inactive timestamps, a duration, or both. A duration needs two
   * timestamps or none. Any other line that starts with the word is paragraph text for Org.
   *
   * <p>Verify: the forms and the indifference to letter case were probed with Org 9.8.7; an oracle
   * case is to be added.
   */
  Optional<Clock> parse(int line) {
    int start = lines.start(line);
    int contentEnd = lines.contentEnd(line);
    int colon = lines.indentEnd(line) + CLOCK.length();
    if (colon >= contentEnd
        || source.charAt(colon) != ':'
        || !OrgCharacters.startsWithIgnoringCase(source.text(), colon - CLOCK.length(), CLOCK)) {
      return Optional.empty();
    }
    LineTokens tokens =
        new LineTokens(source, start)
            .takeBlanks(contentEnd)
            .take(TokenKind.KEY, colon)
            .take(TokenKind.DELIMITER, colon + 1)
            .takeBlanks(contentEnd);
    if (tokens.at() == colon + 1) {
      return Optional.empty();
    }
    boolean durationAllowed = true;
    var found = TimestampParser.parseAt(source.text(), tokens.at(), contentEnd);
    if (found.isPresent()) {
      OrgTimestamp value = found.get().timestamp();
      if (!isInactive(value)) {
        return Optional.empty();
      }
      tokens.add(new TimestampNode(new Span(tokens.at(), found.get().end()), value));
      durationAllowed = value instanceof DateRange;
    }
    int textEnd = Blanks.skipBack(source, tokens.at(), contentEnd);
    if (tokens.at() < textEnd || found.isEmpty()) {
      int stampEnd = tokens.at();
      int arrow = Blanks.skip(source, stampEnd, textEnd);
      int duration = Blanks.skip(source, Math.min(arrow + ARROW.length(), textEnd), textEnd);
      boolean valid =
          durationAllowed
              && (found.isEmpty() || arrow > stampEnd)
              && source.text().startsWith(ARROW, arrow)
              && duration > arrow + ARROW.length()
              && isDuration(duration, textEnd);
      if (!valid) {
        return Optional.empty();
      }
      tokens
          .take(TokenKind.WHITESPACE, arrow)
          .take(TokenKind.DELIMITER, arrow + ARROW.length())
          .take(TokenKind.WHITESPACE, duration)
          .take(TokenKind.VALUE, textEnd);
    }
    int end = lines.end(line);
    return Optional.of(new Clock(new Span(start, end), tokens.finish(contentEnd, end)));
  }

  private static boolean isInactive(OrgTimestamp value) {
    return switch (value) {
      case DateStamp stamp -> !stamp.active();
      case DateRange range -> !range.start().active() && !range.end().active();
      default -> false;
    };
  }

  /** Digits, a colon and two digits. */
  private boolean isDuration(int start, int end) {
    if (end - start < 4 || source.charAt(end - 3) != ':') {
      return false;
    }
    for (int at = start; at < end; at++) {
      char c = source.charAt(at);
      if (at != end - 3 && (c < '0' || c > '9')) {
        return false;
      }
    }
    return true;
  }
}
