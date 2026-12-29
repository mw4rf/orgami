package orgami.app.editor.org;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A tokeniser described by the comments, the strings and the reserved words of a language. It knows
 * no syntax beyond them, so it is wrong in rare places, such as a quote in a regular expression of
 * JavaScript or in a shell document.
 *
 * @param words the reserved words; in lower case if {@code foldCase}
 * @param wordMarks what a name may hold beside letters, digits and {@code _}
 * @param lineComment what starts a comment that ends with the line
 * @param commentAfterBlank whether this mark counts only after white space, as in a shell
 * @param enclosed the other comments and the strings; of two that start alike, the longer first
 */
record CodeGrammar(
    Set<String> words,
    boolean foldCase,
    String wordMarks,
    String lineComment,
    boolean commentAfterBlank,
    List<Enclosed> enclosed)
    implements CodeTokeniser {

  /**
   * A comment or a string.
   *
   * @param escapes whether a backslash takes the next character
   * @param manyLines whether it goes on after the end of the line
   */
  record Enclosed(
      String open, String close, boolean escapes, boolean manyLines, String styleClass) {}

  private static final Enclosed C_COMMENT =
      new Enclosed("/*", "*/", false, true, OrgStyles.CODE_COMMENT);
  private static final Enclosed QUOTED = string("\"", true, false);
  private static final Enclosed SINGLE_QUOTED = string("'", true, false);

  private static Enclosed string(String quote, boolean escapes, boolean manyLines) {
    return new Enclosed(quote, quote, escapes, manyLines, OrgStyles.CODE_STRING);
  }

  static final Map<String, CodeTokeniser> BY_NAME = grammars();

  private static Map<String, CodeTokeniser> grammars() {
    Map<String, CodeTokeniser> found = new HashMap<>();
    put(
        found,
        "emacs-lisp elisp lisp",
        new CodeGrammar(
            words(
                "and catch cond condition-case defconst defcustom defface defgroup defmacro defun"
                    + " defvar defvar-local dolist dotimes if if-let interactive lambda let let*"
                    + " nil not or prog1 progn provide quote require save-excursion"
                    + " save-restriction setq setq-local t throw unless unwind-protect when"
                    + " when-let while with-current-buffer with-temp-buffer"),
            false,
            "-*",
            ";",
            false,
            List.of(string("\"", true, true))));
    put(
        found,
        "sh bash zsh shell",
        new CodeGrammar(
            words(
                "break case continue do done elif else esac exit export fi for function if in"
                    + " local readonly return select set shift source then trap unset until while"),
            false,
            "-",
            "#",
            true,
            List.of(string("\"", true, true), string("'", false, true))));
    put(
        found,
        "python",
        new CodeGrammar(
            words(
                "False None True and as assert async await break class continue def del elif else"
                    + " except finally for from global if import in is lambda nonlocal not or"
                    + " pass raise return try while with yield"),
            false,
            "",
            "#",
            false,
            List.of(
                string("\"\"\"", true, true), string("'''", true, true), QUOTED, SINGLE_QUOTED)));
    put(
        found,
        "java",
        new CodeGrammar(
            words(
                "abstract assert boolean break byte case catch char class continue default do"
                    + " double else enum extends false final finally float for if implements"
                    + " import instanceof int interface long native new null package permits"
                    + " private protected public record return sealed short static super switch"
                    + " synchronized this throw throws transient true try var void volatile while"
                    + " yield"),
            false,
            "$",
            "//",
            false,
            List.of(C_COMMENT, string("\"\"\"", true, true), QUOTED, SINGLE_QUOTED)));
    put(
        found,
        "js javascript ts typescript json",
        new CodeGrammar(
            words(
                "as async await break case catch class const continue debugger default delete do"
                    + " else enum export extends false finally for from function if implements"
                    + " import in instanceof interface let new null of private protected public"
                    + " readonly return static super switch this throw true try type typeof"
                    + " undefined var void while yield"),
            false,
            "$",
            "//",
            false,
            List.of(C_COMMENT, string("`", true, true), QUOTED, SINGLE_QUOTED)));
    put(
        found,
        "c cpp c++",
        new CodeGrammar(
            words(
                "auto bool break case catch char class const constexpr continue default delete do"
                    + " double else enum explicit extern false float for friend goto if inline int"
                    + " long namespace new nullptr operator private protected public register"
                    + " return short signed sizeof static struct switch template this throw true"
                    + " try typedef typename union unsigned using virtual void volatile while"),
            false,
            "",
            "//",
            false,
            List.of(C_COMMENT, QUOTED, SINGLE_QUOTED)));
    put(
        found,
        "sql sqlite",
        new CodeGrammar(
            words(
                "add all alter and as asc begin between by case check commit constraint create"
                    + " cross default delete desc distinct drop else end exists foreign from full"
                    + " group having if in index inner insert into is join key left like limit not"
                    + " null offset on or order outer primary references right rollback select set"
                    + " table then union unique update values view when where with"),
            true,
            "",
            "--",
            false,
            List.of(C_COMMENT, string("'", false, true), string("\"", false, false))));
    return Map.copyOf(found);
  }

  private static void put(Map<String, CodeTokeniser> found, String names, CodeGrammar grammar) {
    for (String name : names.split(" ")) {
      found.put(name, grammar);
    }
  }

  private static Set<String> words(String list) {
    return Set.of(list.split(" "));
  }

  /** The state is 0, or that of being inside {@code enclosed.get(state - 1)}. */
  @Override
  public int read(String text, int start, int end, int state, Sink sink) {
    int at = start;
    if (state != START) {
      Enclosed form = enclosed.get(state - 1);
      int close = closeOf(form, text, start, end);
      sink.add(start, close < 0 ? end : close, form.styleClass());
      if (close < 0) {
        return state;
      }
      at = close;
    }
    while (at < end) {
      int form = formAt(text, at, end);
      if (form >= 0) {
        Enclosed found = enclosed.get(form);
        int close = closeOf(found, text, at + found.open().length(), end);
        sink.add(at, close < 0 ? end : close, found.styleClass());
        if (close < 0) {
          return found.manyLines() ? form + 1 : START;
        }
        at = close;
      } else if (isLineComment(text, start, at, end)) {
        sink.add(at, end, OrgStyles.CODE_COMMENT);
        return START;
      } else if (isWordPart(text.charAt(at))) {
        int wordEnd = at + 1;
        boolean number = Character.isDigit(text.charAt(at));
        while (wordEnd < end
            && (number ? isNumberPart(text.charAt(wordEnd)) : isWordPart(text.charAt(wordEnd)))) {
          wordEnd++;
        }
        if (number) {
          sink.add(at, wordEnd, OrgStyles.CODE_NUMBER);
        } else if (isReserved(text.substring(at, wordEnd))) {
          sink.add(at, wordEnd, OrgStyles.CODE_KEYWORD);
        }
        at = wordEnd;
      } else {
        // An escaped character outside a string opens nothing.
        at += text.charAt(at) == '\\' ? 2 : 1;
      }
    }
    return START;
  }

  private int formAt(String text, int at, int end) {
    for (int i = 0; i < enclosed.size(); i++) {
      String open = enclosed.get(i).open();
      if (at + open.length() <= end && text.startsWith(open, at)) {
        return i;
      }
    }
    return -1;
  }

  /** Returns the offset after the closing mark, or -1 if it is not on this line. */
  private static int closeOf(Enclosed form, String text, int from, int end) {
    int at = from;
    while (at + form.close().length() <= end) {
      if (form.escapes() && text.charAt(at) == '\\') {
        at += 2;
      } else if (text.startsWith(form.close(), at)) {
        return at + form.close().length();
      } else {
        at++;
      }
    }
    return -1;
  }

  private boolean isLineComment(String text, int start, int at, int end) {
    return at + lineComment.length() <= end
        && text.startsWith(lineComment, at)
        && (!commentAfterBlank || at == start || Character.isWhitespace(text.charAt(at - 1)));
  }

  private boolean isWordPart(char c) {
    return Character.isLetterOrDigit(c) || c == '_' || wordMarks.indexOf(c) >= 0;
  }

  private static boolean isNumberPart(char c) {
    return Character.isLetterOrDigit(c) || c == '_' || c == '.';
  }

  private boolean isReserved(String word) {
    return words.contains(foldCase ? word.toLowerCase(Locale.ROOT) : word);
  }
}
