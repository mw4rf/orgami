package orgami.engine.editing.tables;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import orgami.engine.operations.DisplayWidth;
import orgami.orgcore.inline.Emphasis;
import orgami.orgcore.inline.InlineObject;
import orgami.orgcore.inline.InlineParser;
import orgami.orgcore.inline.Link;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;

/**
 * A text without line end as Emacs shows it: what takes no place, and how wide the rest is.
 *
 * <p>Org measures a cell as it would be drawn ({@code org-string-width}), and the place of the
 * caret by the widths of the characters ({@code current-column}). The two differ for the characters
 * that control the format of the text: the first gives them one column, the second none (oracle
 * {@code edit-table-align-format-characters}).
 */
final class ShownText {
  /** The width of a character that is not known. */
  private static final int UNKNOWN = -1;

  private static final int TAB = 8;

  /**
   * {@code org-link-bracket-re}, on one line or several. The brackets and, if there is a
   * description, the target are hidden. Written so that a long target needs no deep recursion.
   */
  static final Pattern LINK =
      Pattern.compile(
          "\\[\\[((?:[^\\[\\]\\\\]++|\\\\(?:\\\\\\\\)*+[\\[\\]]|\\\\+[^\\[\\]])++)\\]"
              + "(?:\\[(.+?)\\])?\\]",
          Pattern.DOTALL);

  /**
   * What takes two columns together: two flag letters, the flag of a region, or a pictograph with a
   * selector, a skin tone or others joined to it.
   */
  private static final Pattern EMOJI =
      Pattern.compile(
          "[\\x{1F1E6}-\\x{1F1FF}]{2}"
              + "|\\x{1F3F4}[\\x{E0020}-\\x{E007E}]+\\x{E007F}"
              + "|(?![0-9#*])(?:\\p{IsEmoji_Modifier_Base}\\p{IsEmoji_Modifier}"
              + "|\\p{IsEmoji}[\\uFE0E\\uFE0F]|\\p{IsExtended_Pictographic}(?=\\u200D"
              + "\\p{IsExtended_Pictographic}))"
              + "(?:\\u200D\\p{IsExtended_Pictographic}[\\uFE0F\\p{IsEmoji_Modifier}]?)*+");

  /** The scripts whose marks were compared with Emacs, which joins them to the letter before. */
  private static final Set<Character.UnicodeScript> MARKED =
      Set.of(
          Character.UnicodeScript.ARABIC,
          Character.UnicodeScript.CYRILLIC,
          Character.UnicodeScript.HEBREW,
          Character.UnicodeScript.THAI);

  private static final int ZERO_WIDTH_NON_JOINER = 0x200C;

  /** What the caret passes at once: a character with its marks, an emoji, or a hidden part. */
  private record Unit(int start, int end, int cell, int column, boolean tab, boolean hidden) {}

  private final String text;
  private final List<Unit> units = new ArrayList<>();
  private boolean known = true;

  ShownText(String text) {
    this.text = text;
    int at = 0;
    for (Span hidden : hidden()) {
      show(at, hidden.start());
      units.add(new Unit(hidden.start(), hidden.end(), 0, 0, false, true));
      at = hidden.end();
    }
    show(at, text.length());
  }

  /** Returns whether the width of every character is one that Emacs was seen to give. */
  boolean isKnown() {
    return known;
  }

  /** Returns the columns that a part of the text takes in a cell of its own. */
  int cellWidth(int from, int to) {
    int width = 0;
    for (Unit unit : units) {
      if (unit.start >= from && unit.end <= to) {
        width += unit.tab ? TAB - width % TAB : unit.cell;
      }
    }
    return width;
  }

  /** Returns the column in which an offset is shown, as {@code current-column}. */
  int column(int offset) {
    int column = 0;
    for (Unit unit : units) {
      if (unit.end > offset) {
        break;
      }
      column = after(unit, column);
    }
    return column;
  }

  /**
   * Returns the offset in a column, or in the next one that exists, as {@code move-to-column}: a
   * hidden part that starts there is passed.
   */
  int offset(int goal) {
    int column = 0;
    for (Unit unit : units) {
      if (column >= goal && !unit.hidden) {
        return unit.start;
      }
      column = after(unit, column);
    }
    return text.length();
  }

  private static int after(Unit unit, int column) {
    return column + (unit.tab ? TAB - column % TAB : unit.column);
  }

  /** The parts of links that are not shown. In code nothing is hidden, nor in another link. */
  private List<Span> hidden() {
    List<Span> hidden = new ArrayList<>();
    if (!text.contains("[[")) {
      return hidden;
    }
    SourceText source = SourceText.of(text);
    List<InlineObject> objects = null;
    Matcher link = LINK.matcher(text);
    while (link.find()) {
      if (objects == null) {
        objects = objects(source);
      }
      Span span = new Span(link.start(), link.end());
      if (isLink(objects, span)) {
        int shown = link.group(2) == null ? 1 : 2;
        hidden.add(new Span(span.start(), link.start(shown)));
        hidden.add(new Span(link.end(shown), span.end()));
      } else if (!isLiteral(objects, span)) {
        known = false;
      }
    }
    return hidden;
  }

  /** The objects of each cell, since none goes from one to the next. */
  private List<InlineObject> objects(SourceText source) {
    List<InlineObject> objects = new ArrayList<>();
    int start = 0;
    while (start <= text.length()) {
      int bar = text.indexOf('|', start);
      int end = bar < 0 ? text.length() : bar;
      if (end > start) {
        objects.addAll(InlineParser.all(source, new Span(start, end)));
      }
      start = end + 1;
    }
    return objects;
  }

  private static boolean isLink(List<InlineObject> objects, Span span) {
    return objects.stream()
        .anyMatch(object ->
            object instanceof Link link
                && link.form() == Link.Form.BRACKET
                && link.span().equals(span));
  }

  /** Directly after a bar Emacs sees no code, which starts after a space. */
  private boolean isLiteral(List<InlineObject> objects, Span span) {
    return objects.stream()
        .filter(object -> object.span().start() < span.start() && object.span().end() >= span.end())
        .anyMatch(object ->
            object instanceof Link link && link.form() != Link.Form.BRACKET
                || object instanceof Emphasis emphasis
                    && emphasis.style().literal()
                    && !touchesBar(emphasis.span()));
  }

  private boolean touchesBar(Span span) {
    return span.start() > 0 && text.charAt(span.start() - 1) == '|'
        || span.end() < text.length() && text.charAt(span.end()) == '|';
  }

  private void show(int from, int to) {
    Matcher emoji = EMOJI.matcher(text).region(from, to);
    int at = from;
    while (emoji.find()) {
      characters(at, emoji.start());
      units.add(new Unit(emoji.start(), emoji.end(), 2, 2, false, false));
      at = emoji.end();
    }
    characters(at, to);
  }

  private void characters(int from, int to) {
    int next;
    for (int at = from; at < to; at = next) {
      int c = text.codePointAt(at);
      next = at + Character.charCount(c);
      if (c == '\t') {
        units.add(new Unit(at, next, 0, 0, true, false));
        continue;
      }
      int width = DisplayWidth.of(text.substring(at, next));
      if (width == 0 && Character.getType(c) != Character.FORMAT) {
        mark(at, next, c);
        continue;
      }
      int cell = cell(at, c, width);
      known &= cell != UNKNOWN;
      int column = Character.getType(c) == Character.CONTROL ? cell : width;
      units.add(new Unit(at, next, cell, column, false, false));
    }
  }

  /** Oracle {@code edit-table-align-control-characters} and {@code -format-characters}. */
  private int cell(int at, int c, int width) {
    return switch (Character.getType(c)) {
      case Character.CONTROL -> c == '\r' || c == '\n' ? UNKNOWN : c < 0x80 ? 2 : 4;
      case Character.UNASSIGNED, Character.SURROGATE -> UNKNOWN;
      case Character.FORMAT -> c == ZERO_WIDTH_NON_JOINER ? nonJoiner(at) : Math.max(1, width);
      default -> width;
    };
  }

  /** Between two Arabic letters it is part of the word, which is drawn as a whole. */
  private int nonJoiner(int at) {
    boolean before = at > 0 && isArabic(text.codePointBefore(at));
    boolean after = at + 1 < text.length() && isArabic(text.codePointAt(at + 1));
    return before && after ? 0 : before || after ? UNKNOWN : 1;
  }

  private static boolean isArabic(int c) {
    return Character.UnicodeScript.of(c) == Character.UnicodeScript.ARABIC;
  }

  /** A mark takes no column if it is joined to the character before it. */
  private void mark(int at, int next, int c) {
    Unit base = units.isEmpty() ? null : units.getLast();
    if (base == null || base.hidden || base.tab || !joins(text.codePointAt(base.start), c)) {
      known = false;
      units.add(new Unit(at, next, 0, 0, false, false));
      return;
    }
    units.set(units.size() - 1, new Unit(base.start, next, base.cell, base.column, false, false));
  }

  private static boolean joins(int base, int mark) {
    int kind = Character.getType(base);
    // A cell is measured without the bar and the space before it: its first mark has no letter.
    if (kind == Character.CONTROL || kind == Character.FORMAT || base == ' ' || base == '|') {
      return false;
    }
    if (Character.getType(mark) == Character.OTHER_LETTER) {
      // The vowels and the final consonants of a Korean syllable.
      return Character.UnicodeScript.of(base) == Character.UnicodeScript.HANGUL;
    }
    Character.UnicodeScript script = Character.UnicodeScript.of(mark);
    if (script == Character.UnicodeScript.INHERITED) {
      return isCommonMark(mark) && !isSymbol(kind) || isArabicVowel(mark) && isArabic(base);
    }
    return MARKED.contains(script)
        && Character.getType(mark) == Character.NON_SPACING_MARK
        && Character.UnicodeScript.of(base) == script;
  }

  /** The marks for the letters of any script, and the selectors of a form. */
  private static boolean isCommonMark(int c) {
    return c >= 0x0300 && c <= 0x036F || c >= 0xFE00 && c <= 0xFE0F || c == 0x20E3;
  }

  /** Unicode shares them with Syriac. */
  private static boolean isArabicVowel(int c) {
    return c >= 0x064B && c <= 0x0655 || c == 0x0670;
  }

  private static boolean isSymbol(int kind) {
    return kind == Character.OTHER_SYMBOL
        || kind == Character.MATH_SYMBOL
        || kind == Character.MODIFIER_SYMBOL
        || kind == Character.CURRENCY_SYMBOL;
  }
}
