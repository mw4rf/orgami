package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.app.views.preferences.QueryWords.Match;

/**
 * Finds settings by their words, as {@link QueryWords} looks for them: those of the title, the
 * extra words that the bundles give a field, the titles of the category, the page and the section,
 * the names of the choices, the explanation, the key and the Org variables. It knows the catalogue
 * alone: nothing that the user has entered is looked at, nor found. Immutable.
 *
 * <p>Those found are in an order that depends on nothing but what is typed:
 *
 * <ol>
 *   <li>by the texts that are needed to have every word, in the order above: the title alone first,
 *       then the title and the extra words, and so on. What looks like a key or an Org variable is
 *       looked for in these first. The name of a command counts as the title of a section, so that
 *       a shortcut comes after the settings of what the command does;
 *   <li>then a title, or one of the extra words, that is what is typed; one that begins with it;
 *       one that has whole words of it, not beginnings alone;
 *   <li>then by the catalogue.
 * </ol>
 *
 * <p>A word that is typed with an accent comes last where the text has none: "barré" is not
 * "barre".
 */
final class SettingSearch {
  /** What is shown of an explanation. */
  private static final int EXCERPT = 150;

  /** The texts of a setting, in the order in which they count. */
  private enum Place {
    TITLE,
    WORDS,
    PATH,
    CHOICES,
    EXPLANATION,
    KEY
  }

  /** How near the title is to what is typed. */
  private enum Nearness {
    EQUAL,
    BEGINS,
    WHOLE,
    OTHER
  }

  /**
   * A setting that has every word.
   *
   * @param details the key and the Org variables
   * @param excerpt what has the words that none of the others has; empty if they have them all
   * @param words those that were looked for
   */
  record Hit(
      Setting setting,
      FoldedText title,
      FoldedText path,
      FoldedText details,
      Optional<FoldedText> excerpt,
      QueryWords words) {}

  private record Found(Texts texts, boolean otherAccent, int place, Nearness nearness) {
    static final Comparator<Found> ORDER =
        Comparator.comparing(Found::otherAccent)
            .thenComparing(Found::place)
            .thenComparing(Found::nearness);
  }

  /** How a word is found, and in which text. */
  private record Spot(int place, Match match) {}

  /**
   * The texts of a setting.
   *
   * @param words the extra words, each phrase apart
   * @param names the key and the Org variables, each apart
   */
  private record Texts(
      Setting setting,
      FoldedText title,
      List<FoldedText> words,
      FoldedText path,
      List<FoldedText> choices,
      FoldedText explanation,
      List<FoldedText> names,
      FoldedText details) {
    static Texts of(Setting setting, Messages messages) {
      List<String> names =
          Stream.concat(Stream.of(setting.key()), setting.org().stream())
              .filter(name -> !name.isEmpty())
              .toList();
      return new Texts(
          setting,
          FoldedText.of(setting.title(messages)),
          setting.words(messages).stream().map(FoldedText::of).toList(),
          FoldedText.of(String.join(" › ", setting.path(messages))),
          setting.field().stream()
              .flatMap(field -> field.choiceNames(messages))
              .map(FoldedText::of)
              .toList(),
          // All the commands have the same: how a shortcut is replaced.
          FoldedText.of(isNamed(setting) ? setting.explanation(messages).orElse("") : ""),
          names.stream().map(FoldedText::of).toList(),
          FoldedText.of(String.join("  ·  ", names)));
    }

    /** Whether the title is its own: not that of a command, of which this is the shortcut. */
    private static boolean isNamed(Setting setting) {
      return setting.field().isPresent() || setting.isKeyless();
    }

    private List<FoldedText> at(Place place) {
      return switch (place) {
        case TITLE -> isNamed(setting) ? List.of(title) : List.of();
        case WORDS -> words;
        case PATH -> isNamed(setting) ? List.of(path) : List.of(title, path);
        case CHOICES -> choices;
        case EXPLANATION -> List.of(explanation);
        case KEY -> names;
      };
    }

    private static Match best(List<FoldedText> texts, FoldedText word, QueryWords typed) {
      return texts.stream().map(text -> typed.in(text, word)).reduce(Match.NONE, Match::orBetter);
    }

    /** Returns the first text that has a word, one with the accents that were typed if any has. */
    private Optional<Spot> spot(FoldedText word, QueryWords typed) {
      Optional<Spot> other = Optional.empty();
      for (Place place : Place.values()) {
        Match match = best(at(place), word, typed);
        int order = place == Place.KEY && typed.key().isPresent() ? -1 : place.ordinal();
        if (match.isFound() && match != Match.OTHER_ACCENT) {
          return Optional.of(new Spot(order, match));
        }
        if (match.isFound() && other.isEmpty()) {
          other = Optional.of(new Spot(order, match));
        }
      }
      return other;
    }

    Optional<Found> find(QueryWords typed) {
      if (typed.key().isPresent()) {
        FoldedText key = typed.all().getFirst();
        Match match = best(names, key, typed);
        if (match.isFound()) {
          Nearness nearness =
              names.stream().anyMatch(name -> name.folded().equals(key.folded()))
                  ? Nearness.EQUAL
                  : names.stream().anyMatch(name -> name.folded().startsWith(key.folded()))
                      ? Nearness.BEGINS
                      : match == Match.WHOLE ? Nearness.WHOLE : Nearness.OTHER;
          return Optional.of(new Found(this, false, -1, nearness));
        }
      }
      List<Spot> spots = new ArrayList<>();
      for (FoldedText word : typed.all()) {
        Optional<Spot> spot = spot(word, typed);
        if (spot.isEmpty()) {
          return Optional.empty();
        }
        spots.add(spot.get());
      }
      int last = spots.stream().mapToInt(Spot::place).max().orElseThrow();
      List<FoldedText> named =
          last == Place.TITLE.ordinal()
              ? List.of(title)
              : last == Place.WORDS.ordinal() ? words : List.of();
      Nearness nearness =
          Stream.concat(
                  named.stream().map(name -> nearness(name, typed)),
                  Stream.of(
                      spots.stream().allMatch(spot -> spot.match() == Match.WHOLE)
                          ? Nearness.WHOLE
                          : Nearness.OTHER))
              .min(Comparator.naturalOrder())
              .orElseThrow();
      return Optional.of(
          new Found(
              this,
              spots.stream().anyMatch(spot -> spot.match() == Match.OTHER_ACCENT),
              last,
              nearness));
    }

    /** Compares the words that count of a title with those that are typed, one by one. */
    private static Nearness nearness(FoldedText name, QueryWords typed) {
      List<FoldedText> here = typed.wordsOf(name.text());
      List<FoldedText> wanted = typed.all();
      if (here.size() < wanted.size()) {
        return Nearness.OTHER;
      }
      List<Match> matches =
          IntStream.range(0, wanted.size())
              .mapToObj(i -> typed.in(here.get(i), wanted.get(i)))
              .toList();
      if (matches.contains(Match.NONE)) {
        return Nearness.OTHER;
      }
      return here.size() == wanted.size() && matches.stream().allMatch(Match.WHOLE::equals)
          ? Nearness.EQUAL
          : Nearness.BEGINS;
    }

    Hit hit(QueryWords typed, Messages messages) {
      List<FoldedText> unseen =
          typed.all().stream()
              .filter(word -> !best(List.of(title, path, details), word, typed).isFound())
              .toList();
      // The text that says most of why it is here, the first one if several do.
      Place shown = null;
      long most = 0;
      for (Place place : List.of(Place.WORDS, Place.CHOICES, Place.EXPLANATION)) {
        long count = unseen.stream().filter(word -> best(at(place), word, typed).isFound()).count();
        if (count > most) {
          shown = place;
          most = count;
        }
      }
      return new Hit(
          setting,
          title,
          path,
          details,
          Optional.ofNullable(shown).map(place -> excerpt(place, unseen, typed, messages)),
          typed);
    }

    private FoldedText excerpt(
        Place place, List<FoldedText> unseen, QueryWords typed, Messages messages) {
      if (place == Place.EXPLANATION) {
        int first = typed.ranges(explanation, unseen).getFirst().start();
        return FoldedText.of(explanation.around(first, EXCERPT));
      }
      // One that has them all says more than several that have some.
      List<FoldedText> having =
          at(place).stream()
              .filter(text -> unseen.stream().allMatch(word -> typed.in(text, word).isFound()))
              .toList();
      if (having.isEmpty()) {
        having =
            at(place).stream()
                .filter(text -> unseen.stream().anyMatch(word -> typed.in(text, word).isFound()))
                .toList();
      }
      return FoldedText.of(
          place == Place.WORDS
              ? messages.text(
                  "preferences.search.words",
                  having.stream().map(FoldedText::text).collect(Collectors.joining(", ")))
              : messages.text("preferences.search.choice", having.getFirst().text()));
    }
  }

  private final Messages messages;
  private final List<Texts> all;

  /**
   * @param settings in the order in which they are found
   */
  SettingSearch(List<Setting> settings, Messages messages) {
    this.messages = messages;
    this.all = settings.stream().map(setting -> Texts.of(setting, messages)).toList();
  }

  /**
   * Returns the settings that have every word that is typed, the likeliest first.
   *
   * @param wanted which settings count
   */
  List<Hit> find(String typed, Predicate<Setting> wanted) {
    QueryWords words = QueryWords.of(typed, messages.language());
    if (words.all().isEmpty()) {
      return List.of();
    }
    return all.stream()
        .filter(texts -> wanted.test(texts.setting()))
        .flatMap(texts -> texts.find(words).stream())
        .sorted(Found.ORDER)
        .map(found -> found.texts().hit(words, messages))
        .toList();
  }
}
