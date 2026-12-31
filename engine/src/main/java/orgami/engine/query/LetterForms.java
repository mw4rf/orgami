package orgami.engine.query;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A text to look for, with the forms that the search takes for the same letter, for what cannot
 * fold the text that it looks in: git, and whoever wants to know where the words are. The text is
 * never a pattern itself. Immutable.
 *
 * <p>The forms are not a list of ours: they come from the Unicode tables of Java, by the rules of
 * {@link TextSearch}.
 *
 * <ul>
 *   <li>If capitals do not count, the characters that {@link String#equalsIgnoreCase} takes for the
 *       same: é and É, œ and Œ, ß and ẞ, but not ß and ss.
 *   <li>If accents do not count, the characters that are the same letter once decomposed (NFD) and
 *       without their marks ({@code \p{M}}), and that letter followed by marks. Letters that
 *       Unicode does not decompose stay what they are: ø is no o, œ is no oe, ł is no l.
 * </ul>
 *
 * <p>If accents count, a letter with its accent in one character is not the same letter followed by
 * the accent, as for the search.
 *
 * <p>Less than the search finds: a Hangul syllable is found whole only, not by its first letters.
 */
public final class LetterForms {
  /** A longer text is looked for exactly as it is, in characters. */
  public static final int MAX_TEXT = 200;

  /**
   * So is one whose expression would be longer than that, in characters: 200 vowels of any accent.
   * Windows takes no longer command than 32767.
   */
  static final int MAX_EXPRESSION = 20_000;

  private static final Pattern MARKS = Pattern.compile("\\p{M}+");

  /** What an extended regular expression reads specially outside of brackets, and Java too. */
  private static final String SPECIAL = "\\^$.[]|()?*+{}";

  /**
   * A character that is another one in lower case or without its marks.
   *
   * @param base without its marks
   */
  private record Variant(int character, int base, String marks) {}

  /** Made when it is first needed. */
  private static final class Variants {
    /** What is left of a mark, which is no letter. */
    static final int NONE = -1;

    static final List<Variant> ALL = all();

    private static List<Variant> all() {
      List<Variant> all = new ArrayList<>();
      // Beyond are signs without a form, and what stands for nothing.
      for (int c = 0; c < 0x30000; c++) {
        int type = Character.getType(c);
        if (type == Character.UNASSIGNED
            || type == Character.SURROGATE
            || type == Character.PRIVATE_USE
            || isHangul(c)) {
          continue;
        }
        String parts = Normalizer.normalize(Character.toString(c), Normalizer.Form.NFD);
        String bare = MARKS.matcher(parts).replaceAll("");
        // A mark may be a capital, U+0345 of an iota.
        int base = bare.isEmpty() ? NONE : bare.codePointAt(0);
        if (lower(c) != c || base != c && base != NONE) {
          all.add(new Variant(c, base, parts.substring(bare.length())));
        }
      }
      return List.copyOf(all);
    }
  }

  /** What may stand for a character of the text: one of the forms, then any of the marks. */
  private record Letter(Set<String> forms, Set<String> marks) {}

  private final String text;
  private final boolean ignoreAccents;

  /** Those of each character; empty if the text is looked for exactly as it is. */
  private final List<Letter> letters;

  private final Optional<String> expression;

  private LetterForms(String wanted, boolean ignoreCase, boolean accentsDoNotCount) {
    String bare = accentsDoNotCount ? withoutAccents(wanted) : "";
    // Accents alone are what is sought.
    boolean without = !bare.isEmpty();
    List<Letter> found = new ArrayList<>();
    if ((ignoreCase || without) && wanted.length() <= MAX_TEXT) {
      (without ? Normalizer.normalize(bare, Normalizer.Form.NFC) : wanted)
          .codePoints()
          .forEach(c -> found.add(letter(c, ignoreCase, without)));
    }
    Optional<String> folded =
        found.isEmpty()
            ? Optional.empty()
            : Optional.of(expression(found)).filter(one -> one.length() <= MAX_EXPRESSION);
    this.text = wanted;
    this.letters = folded.isEmpty() ? List.of() : List.copyOf(found);
    this.ignoreAccents = without;
    this.expression = folded.isPresent() ? folded : apart(wanted);
  }

  /**
   * On a Mac git composes the letters of what it is asked, so a text that has some apart is an
   * expression that keeps them so.
   */
  private static Optional<String> apart(String text) {
    if (Normalizer.isNormalized(text, Normalizer.Form.NFC)) {
      return Optional.empty();
    }
    return Optional.of(
        expression(
            text.codePoints()
                .mapToObj(c -> new Letter(Set.of(Character.toString(c)), Set.of()))
                .toList()));
  }

  /**
   * @param wanted what the user typed, not empty
   */
  public static LetterForms of(String wanted, boolean ignoreCase, boolean ignoreAccents) {
    if (wanted.isEmpty()) {
      throw new IllegalArgumentException("nothing to look for");
    }
    return new LetterForms(wanted, ignoreCase, ignoreAccents);
  }

  /** Returns a text decomposed, without its marks. */
  static String withoutAccents(String text) {
    return MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
  }

  /**
   * A POSIX extended regular expression that finds the forms in UTF-8, compared byte by byte: a
   * character beyond ASCII is never in brackets, where each of its bytes would be one of its own.
   * After a letter it takes the marks that Unicode composes with that letter, in any number and
   * order; {@link #pattern()} takes any mark.
   *
   * <p>Empty if the text can be given to git as it is: capitals and accents count, or it is too
   * long ({@link #MAX_TEXT}), and it is composed.
   */
  public Optional<String> expression() {
    return expression;
  }

  /** Finds the forms in a text of Java. The marks after a letter belong to what is found. */
  public Pattern pattern() {
    if (letters.isEmpty()) {
      return Pattern.compile(text, Pattern.LITERAL);
    }
    StringBuilder pattern = new StringBuilder();
    for (Letter letter : letters) {
      boolean single =
          letter.forms().stream().allMatch(form -> form.codePointCount(0, form.length()) == 1);
      pattern.append(single ? "[" : "(?:");
      String between = "";
      for (String form : letter.forms()) {
        pattern.append(between).append(Pattern.quote(form));
        between = single ? "" : "|";
      }
      pattern.append(single ? "]" : ")").append(ignoreAccents ? "\\p{M}*+" : "");
    }
    return Pattern.compile(pattern.toString());
  }

  private static Letter letter(int c, boolean ignoreCase, boolean ignoreAccents) {
    Set<String> forms = new LinkedHashSet<>();
    Set<String> marks = new TreeSet<>();
    forms.add(Character.toString(c));
    if (isHangul(c)) {
      if (ignoreAccents) {
        forms.add(Normalizer.normalize(Character.toString(c), Normalizer.Form.NFD));
      }
      return new Letter(forms, marks);
    }
    if (ignoreCase) {
      forms.add(Character.toString(lower(c)));
    }
    for (Variant variant : Variants.ALL) {
      int other = ignoreAccents ? variant.base() : variant.character();
      if (ignoreCase ? lower(other) == lower(c) : other == c) {
        forms.add(Character.toString(variant.character()));
        if (ignoreAccents) {
          variant.marks().codePoints().mapToObj(Character::toString).forEach(marks::add);
        }
      }
    }
    return new Letter(forms, marks);
  }

  private static String expression(List<Letter> letters) {
    StringBuilder expression = new StringBuilder();
    for (Letter letter : letters) {
      List<String> forms = new ArrayList<>();
      StringBuilder ascii = new StringBuilder();
      for (String form : letter.forms()) {
        if (isAsciiLetter(form)) {
          ascii.append(form);
        } else {
          forms.add(SPECIAL.contains(form) ? "\\" + form : inGroups(form));
        }
      }
      if (!ascii.isEmpty()) {
        forms.addFirst(ascii.length() == 1 ? ascii.toString() : "[" + ascii + "]");
      }
      if (forms.size() == 1 && forms.getFirst().charAt(0) < 0x80) {
        expression.append(forms.getFirst());
      } else {
        expression.append('(').append(String.join("|", forms)).append(')');
      }
      if (!letter.marks().isEmpty()) {
        expression.append('(').append(String.join("|", letter.marks())).append(")*");
      }
    }
    return expression.toString();
  }

  private static boolean isAsciiLetter(String form) {
    char c = form.charAt(0);
    return form.length() == 1 && (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z');
  }

  /** Each character after the first in a group, so that none is composed with the one before. */
  private static String inGroups(String form) {
    int first = Character.charCount(form.codePointAt(0));
    return form.substring(0, first)
        + form.substring(first)
            .codePoints()
            .mapToObj(c -> "(" + Character.toString(c) + ")")
            .collect(Collectors.joining());
  }

  /** The same for two characters that {@link String#equalsIgnoreCase} takes for one. */
  private static int lower(int c) {
    return Character.toLowerCase(Character.toUpperCase(c));
  }

  /** Whether it is a syllable, which decomposes into letters and has no mark. */
  private static boolean isHangul(int c) {
    return c >= 0xAC00 && c <= 0xD7A3;
  }
}
