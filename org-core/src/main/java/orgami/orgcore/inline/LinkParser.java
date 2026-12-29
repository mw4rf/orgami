package orgami.orgcore.inline;

import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import orgami.orgcore.inline.Link.Form;
import orgami.orgcore.inline.Link.Kind;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/** Says what the target of a link is, and where a link without brackets ends. */
final class LinkParser {
  /**
   * The types of links that Org knows when it starts. A text before a colon is a type only when it
   * is one of them, whatever its letter case.
   *
   * <p>These are the types of {@code oracle/cases/syntax/vocabulary.txt}, and {@code attachment},
   * which Org loads on demand. A user can load others, and define abbreviations.
   */
  static final Set<String> TYPES =
      Set.of(
          "attachment",
          "bbdb",
          "bibtex",
          "docview",
          "doi",
          "elisp",
          "eww",
          "file",
          "file+emacs",
          "file+sys",
          "ftp",
          "gnus",
          "help",
          "http",
          "https",
          "id",
          "info",
          "irc",
          "mailto",
          "mhe",
          "news",
          "rmail",
          "shell",
          "shortdoc",
          "w3m");

  private static final Pattern LINE_END = Pattern.compile("(?<![ \\t])[ \\t]*\\r?\\n[ \\t]*");
  private static final Pattern ROOT = Pattern.compile("^///*((?:.:)?)/");
  private static final int LONGEST_TYPE = 10;
  private static final String FILE = "file";
  private static final String SEARCH = "::";

  private final SourceText source;

  LinkParser(SourceText source) {
    this.source = source;
  }

  /** Returns the offset of the colon after the type that starts at an offset, or -1. */
  int typeEnd(int start, int limit) {
    int at = start;
    while (at < limit && at - start <= LONGEST_TYPE && isTypeCharacter(source.charAt(at))) {
      at++;
    }
    boolean type =
        at < limit
            && source.charAt(at) == ':'
            && TYPES.contains(OrgCharacters.foldCase(source.text().substring(start, at)));
    return type ? at : -1;
  }

  private static boolean isTypeCharacter(char c) {
    return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '3' || c == '+';
  }

  /** Makes a link of a target that starts with a type. */
  Link typed(Span span, Form form, Span target, int typeEnd, Optional<Span> description) {
    Span type = new Span(target.start(), typeEnd);
    Span path = new Span(typeEnd + 1, target.end());
    String name = OrgCharacters.foldCase(source.text(type));
    if (name.equals("id")) {
      return new Link(
          span, form, Kind.ID, target, Optional.of(type), path, Optional.empty(), description);
    }
    return name.equals(FILE) || name.startsWith(FILE + "+")
        ? file(span, form, target, Optional.of(type), path, description)
        : new Link(
            span,
            form,
            Kind.EXTERNAL,
            target,
            Optional.of(type),
            path,
            Optional.empty(),
            description);
  }

  /** Makes a link of the target between double brackets. */
  Link bracket(Span span, Span target, Optional<Span> description) {
    int start = target.start();
    int end = target.end();
    if (isFileName(start, end)) {
      return file(span, Form.BRACKET, target, Optional.empty(), target, description);
    }
    int typeEnd = typeEnd(start, end);
    if (typeEnd >= 0) {
      return typed(span, Form.BRACKET, target, typeEnd, description);
    }
    Kind kind = Kind.FUZZY;
    Span path = target;
    char first = source.charAt(start);
    if (first == '#') {
      kind = Kind.CUSTOM_ID;
      path = new Span(start + 1, end);
    } else if (first == '*') {
      kind = Kind.HEADING;
      path = new Span(start + 1, end);
    } else if (first == '(' && source.charAt(end - 1) == ')' && end - start >= 2) {
      kind = Kind.CODE_REFERENCE;
      path = new Span(start + 1, end - 1);
    }
    return new Link(
        span, Form.BRACKET, kind, target, Optional.empty(), path, Optional.empty(), description);
  }

  private Link file(
      Span span,
      Form form,
      Span target,
      Optional<Span> type,
      Span path,
      Optional<Span> description) {
    int mark = source.text().indexOf(SEARCH, path.start(), path.end());
    if (mark < 0) {
      return new Link(span, form, Kind.FILE, target, type, path, Optional.empty(), description);
    }
    return new Link(
        span,
        form,
        Kind.FILE,
        target,
        type,
        new Span(path.start(), mark),
        Optional.of(new Span(mark + SEARCH.length(), path.end())),
        description);
  }

  private boolean isFileName(int start, int end) {
    String text = source.text();
    return text.startsWith("/", start)
        || text.startsWith("~/", start) && end - start >= 2
        || text.startsWith("~", start) && end - start == 1
        || end - start >= 2 && text.startsWith("./", start)
        || end - start >= 3 && text.startsWith("../", start);
  }

  /**
   * Returns the end of the path of a link without brackets, or -1. The path is made of characters
   * other than blanks and brackets, and of groups in brackets, which may contain groups; the last
   * part is a group, a slash, a hyphen or a character that is not punctuation.
   */
  int plainPathEnd(int start, int limit) {
    int end = -1;
    int at = start;
    while (at < limit) {
      int next;
      boolean mayBeLast;
      if (isOpening(source.charAt(at))) {
        next = groupEnd(at, limit, true);
        if (next < 0) {
          break;
        }
        mayBeLast = true;
      } else if (isPathCharacter(source.charAt(at))) {
        int c = source.text().codePointAt(at);
        next = Math.min(at + Character.charCount(c), limit);
        mayBeLast = c == '-' || c == '/' || endsWord(c);
      } else {
        break;
      }
      if (mayBeLast && at > start) {
        end = next;
      }
      at = next;
    }
    return end;
  }

  private int groupEnd(int start, int limit, boolean mayNest) {
    int at = start + 1;
    while (at < limit) {
      char c = source.charAt(at);
      if (isClosing(c)) {
        return at + 1;
      } else if (isPathCharacter(c)) {
        at++;
      } else if (isOpening(c) && mayNest) {
        at = groupEnd(at, limit, false);
        if (at < 0) {
          return -1;
        }
      } else {
        return -1;
      }
    }
    return -1;
  }

  private static boolean isOpening(char c) {
    return c == '(' || c == '[' || c == '<';
  }

  private static boolean isClosing(char c) {
    return c == ')' || c == ']' || c == '>';
  }

  private static boolean isPathCharacter(char c) {
    return c != ' ' && c != '\t' && c != '\n' && !isOpening(c) && !isClosing(c);
  }

  /**
   * Returns whether a character of a path is neither punctuation nor white space. In ASCII, Emacs
   * counts control characters with the letters here.
   */
  private static boolean endsWord(int c) {
    return c < 0x80
        ? Character.isLetterOrDigit(c)
            || Character.isISOControl(c) && !OrgCharacters.isWhitespace((char) c)
        : OrgCharacters.isWord(c);
  }

  /** Halves the backslashes before a bracket or the end, and joins lines. */
  static String unescape(String text) {
    StringBuilder result = new StringBuilder(text.length());
    int at = 0;
    while (at < text.length()) {
      char c = text.charAt(at);
      if (c == '\\') {
        int end = at;
        while (end < text.length() && text.charAt(end) == '\\') {
          end++;
        }
        boolean halved = end == text.length() || text.charAt(end) == '[' || text.charAt(end) == ']';
        result.repeat("\\", halved ? (end - at) / 2 : end - at);
        at = end;
      } else if (c == '\n' || c == '\r') {
        while (at < text.length() && OrgCharacters.isWhitespace(text.charAt(at))) {
          at++;
        }
        int kept = result.length();
        while (kept > 0 && OrgCharacters.isBlank(result.charAt(kept - 1))) {
          kept--;
        }
        result.setLength(kept);
        result.append(' ');
      } else {
        result.append(c);
        at++;
      }
    }
    return result.toString();
  }

  /** Removes line ends with the blanks around them, as in the link between angle brackets. */
  static String joinLines(String text) {
    return LINE_END.matcher(text).replaceAll("");
  }

  /** Leaves one slash of the {@code ///} before the path of a file, and none before a drive. */
  static String singleSlash(String text) {
    return ROOT.matcher(text).replaceFirst("$1/");
  }
}
