package orgami.app.spike.editor.text;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stand-in for the tokens of {@code org-core}: enough Org to compare how the editors take styles,
 * line by line, without the context of the other lines. Not a parser.
 */
public final class OrgTokenizer {
  private static final Pattern HEADLINE =
      Pattern.compile(
          "\\*+ +(?:(?:(?<todo>TODO)|(?<done>DONE))(?![^ ]))?.*?(?:(?<= )(?<tags>:[\\w@#%:]+:))?");
  private static final Pattern DRAWER = Pattern.compile("[ \t]*:[\\w-]+:(?: .*)?");
  private static final Pattern TIMESTAMP =
      Pattern.compile("<\\d{4}-\\d{2}-\\d{2}[^>]*>|\\[\\d{4}-\\d{2}-\\d{2}[^\\]]*\\]");

  private OrgTokenizer() {}

  /** Tokens of one line, in order, without overlap. Text outside of them has no style. */
  public static List<OrgToken> tokenize(String line) {
    Matcher headline = HEADLINE.matcher(line);
    if (headline.matches()) {
      return headline(line, headline);
    }
    if (DRAWER.matcher(line).matches()) {
      return List.of(new OrgToken(0, line.length(), TokenKind.DRAWER));
    }
    if (OrgTable.isRow(line)) {
      return List.of(new OrgToken(0, line.length(), TokenKind.TABLE));
    }
    List<OrgToken> tokens = new ArrayList<>();
    Matcher timestamp = TIMESTAMP.matcher(line);
    while (timestamp.find()) {
      tokens.add(new OrgToken(timestamp.start(), timestamp.end(), TokenKind.TIMESTAMP));
    }
    return tokens;
  }

  private static List<OrgToken> headline(String line, Matcher headline) {
    List<OrgToken> inner = new ArrayList<>();
    addGroup(inner, headline, "todo", TokenKind.TODO);
    addGroup(inner, headline, "done", TokenKind.DONE);
    Matcher timestamp = TIMESTAMP.matcher(line);
    while (timestamp.find()) {
      inner.add(new OrgToken(timestamp.start(), timestamp.end(), TokenKind.TIMESTAMP));
    }
    addGroup(inner, headline, "tags", TokenKind.TAGS);

    List<OrgToken> tokens = new ArrayList<>();
    int column = 0;
    for (OrgToken token : inner) {
      if (token.start() > column) {
        tokens.add(new OrgToken(column, token.start(), TokenKind.HEADLINE));
      }
      tokens.add(token);
      column = token.end();
    }
    if (column < line.length()) {
      tokens.add(new OrgToken(column, line.length(), TokenKind.HEADLINE));
    }
    return tokens;
  }

  private static void addGroup(List<OrgToken> tokens, Matcher line, String group, TokenKind kind) {
    if (line.start(group) >= 0) {
      tokens.add(new OrgToken(line.start(group), line.end(group), kind));
    }
  }
}
