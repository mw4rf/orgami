package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import orgami.app.i18n.Messages.Language;

/**
 * What is typed in the search, as words that are looked for in a text. Immutable.
 *
 * <p>A word is found at the beginning of a word of the text, never inside one: "son" is in
 * "sonore", not in "personne". A number is found as a whole number only. Letter case, accents and
 * the hyphen inside a word do not count: "weekend" is in "week-end".
 *
 * <p>It is also found where the two words are the same without their endings. What is taken off, of
 * words of letters alone:
 *
 * <ul>
 *   <li>in French, a last s or x if three letters stay, then -ée, -er, -é or -e if four stay;
 *   <li>in English, the s of the plural if three letters stay, with -ies for -y, then -ing or -ed
 *       if four stay; a last -e does not count beside these two.
 * </ul>
 *
 * <p>So "terminées" finds "terminer", but "glisser" does not find "glissement". Articles and the
 * like count only if nothing else is typed.
 */
final class QueryWords {
  /** How a text has a word, the best first. */
  enum Match {
    /** A whole word, but for its ending. */
    WHOLE,
    /** The beginning of a word. */
    BEGINNING,
    /** As one of the others, but without an accent that was typed. */
    OTHER_ACCENT,
    NONE;

    boolean isFound() {
      return this != NONE;
    }

    Match orBetter(Match other) {
      return compareTo(other) <= 0 ? this : other;
    }
  }

  /** Where a word is in a folded text. */
  private record Place(int start, int end, Match match) {}

  private static final Pattern SPACES = Pattern.compile("[\\s\\u00a0\\u202f]+");
  private static final Pattern SPACES_AND_APOSTROPHES =
      Pattern.compile("[\\s\\u00a0\\u202f'\\u2019]+");
  private static final Pattern EDGES = Pattern.compile("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}\\p{M}]+$");
  private static final Pattern KEY =
      Pattern.compile("org-.+|(?=.*\\p{L}).*[\\p{L}\\p{N}\\]>][._][\\p{L}\\p{N}<].*");

  private static final Set<String> LIGHT_FRENCH =
      Set.of(
          "a", "au", "aux", "avec", "c", "ce", "ces", "d", "dans", "de", "des", "du", "en", "et",
          "j", "l", "la", "le", "les", "leur", "leurs", "m", "ma", "mes", "mon", "n", "ou", "par",
          "pour", "qu", "que", "qui", "s", "sur", "t", "un", "une", "vos", "votre");
  private static final Set<String> LIGHT_ENGLISH =
      Set.of(
          "a", "an", "and", "at", "by", "for", "from", "in", "is", "it", "its", "my", "of", "on",
          "or", "s", "that", "the", "their", "to", "with", "your");

  private final Language language;
  private final List<FoldedText> words;
  private final Optional<String> key;

  private QueryWords(Language language, List<FoldedText> words, Optional<String> key) {
    this.language = language;
    this.words = words;
    this.key = key;
  }

  static QueryWords of(String typed, Language language) {
    String stripped = SPACES.matcher(typed).replaceAll(" ").strip();
    FoldedText whole = FoldedText.of(stripped);
    if (!stripped.contains(" ") && KEY.matcher(whole.folded()).matches()) {
      return new QueryWords(language, List.of(whole), Optional.of(whole.folded()));
    }
    List<FoldedText> all = new ArrayList<>();
    for (String part : SPACES_AND_APOSTROPHES.split(stripped)) {
      FoldedText word = FoldedText.of(EDGES.matcher(part).replaceAll(""));
      if (!word.folded().isEmpty()
          && all.stream().noneMatch(other -> other.folded().equals(word.folded()))) {
        all.add(word);
      }
    }
    Set<String> light = language == Language.FRENCH ? LIGHT_FRENCH : LIGHT_ENGLISH;
    List<FoldedText> heavy = all.stream().filter(word -> !light.contains(word.folded())).toList();
    return new QueryWords(language, heavy.isEmpty() ? all : heavy, Optional.empty());
  }

  /** Returns the words that count, in the order in which they are typed. */
  List<FoldedText> all() {
    return words;
  }

  /** Returns the words that count of another text in the same language. */
  List<FoldedText> wordsOf(String text) {
    return of(text, language).all();
  }

  /** Returns what is typed, folded, if it looks like a key of the file or an Org variable. */
  Optional<String> key() {
    return key;
  }

  /** Returns how a text has one of the words. */
  Match in(FoldedText text, FoldedText word) {
    return places(text, word).map(Place::match).reduce(Match.NONE, Match::orBetter);
  }

  /** Returns the parts of a text that have the words, in order; those that touch are one. */
  List<FoldedText.Range> ranges(FoldedText text) {
    return ranges(text, words);
  }

  /** Does the same for some of the words. */
  List<FoldedText.Range> ranges(FoldedText text, List<FoldedText> words) {
    return text.ranges(
        words.stream()
            .flatMap(word -> places(text, word))
            .map(place -> new FoldedText.Range(place.start(), place.end()))
            .toList());
  }

  private Stream<Place> places(FoldedText text, FoldedText word) {
    List<Place> places = new ArrayList<>();
    for (int at = 0; at < text.folded().length(); at++) {
      if (isLetter(text.folded(), at) && !isLetter(text.folded(), at - 1)) {
        place(text, word, at).ifPresent(places::add);
      }
    }
    return places.stream();
  }

  /** Returns the word if it is where a word of the text begins. */
  private Optional<Place> place(FoldedText text, FoldedText word, int start) {
    String there = text.folded();
    String wanted = word.folded();
    int end = start;
    while (isLetter(there, end)) {
      end++;
    }
    boolean same = isSame(there.substring(start, end), wanted);
    int at = start;
    int i = 0;
    boolean accents = true;
    while (i < wanted.length() && at < there.length()) {
      if (there.charAt(at) == wanted.charAt(i)) {
        accents &= !word.isAccented(i) || text.isAccented(at);
        at++;
        i++;
      } else if (i > 0 && there.charAt(at) == '-' && isLetter(there, at + 1)) {
        at++;
      } else if (i > 0 && wanted.charAt(i) == '-') {
        i++;
      } else {
        break;
      }
    }
    if (i == wanted.length()) {
      if (isNumber(wanted) && at < there.length() && Character.isDigit(there.charAt(at))) {
        return Optional.empty();
      }
      Match match = same || !isLetter(there, at) ? Match.WHOLE : Match.BEGINNING;
      return Optional.of(
          new Place(start, same ? Math.max(at, end) : at, accents ? match : Match.OTHER_ACCENT));
    }
    if (!same) {
      return Optional.empty();
    }
    // The endings differ, and may differ by an accent alone.
    for (int j = i; j < wanted.length() && start + j < end; j++) {
      accents &= !word.isAccented(j) || text.isAccented(start + j);
    }
    return Optional.of(new Place(start, end, accents ? Match.WHOLE : Match.OTHER_ACCENT));
  }

  private static boolean isLetter(String text, int at) {
    return at >= 0 && at < text.length() && Character.isLetterOrDigit(text.charAt(at));
  }

  private static boolean isNumber(String word) {
    return word.chars().allMatch(Character::isDigit);
  }

  /** Whether two folded words are the same but for their endings. */
  private boolean isSame(String one, String other) {
    if (one.equals(other)) {
      return true;
    }
    if (!one.chars().allMatch(Character::isLetter)
        || !other.chars().allMatch(Character::isLetter)) {
      return false;
    }
    if (language == Language.FRENCH) {
      return frenchStem(one).equals(frenchStem(other));
    }
    String single = englishSingular(one);
    String otherSingle = englishSingular(other);
    String stem = without(single, 4, "ing", "ed");
    String otherStem = without(otherSingle, 4, "ing", "ed");
    // "close" is "closing", but "theme" is not "them".
    return stem.equals(otherStem)
        || !stem.equals(single) && otherStem.equals(stem + "e")
        || !otherStem.equals(otherSingle) && stem.equals(otherStem + "e");
  }

  private static String frenchStem(String word) {
    return without(without(word, 3, "s", "x"), 4, "ee", "er", "e");
  }

  private static String englishSingular(String word) {
    if (word.endsWith("ies") && word.length() > 5) {
      return word.substring(0, word.length() - 3) + "y";
    }
    return word.endsWith("ss") ? word : without(word, 3, "s");
  }

  /** Returns a word without the first of some endings that leaves as many letters. */
  private static String without(String word, int least, String... endings) {
    for (String ending : endings) {
      if (word.endsWith(ending) && word.length() - ending.length() >= least) {
        return word.substring(0, word.length() - ending.length());
      }
    }
    return word;
  }
}
