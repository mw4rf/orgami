package orgami.app.views.preferences;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;

/**
 * Finds settings by their words: the title, the explanation, the names of the choices, the key, the
 * Org variables and the titles of the category, the page and the section. It knows the catalogue
 * alone: nothing that the user has entered is looked at, nor found. Immutable.
 */
final class SettingSearch {
  /** What is shown of an explanation. */
  private static final int EXCERPT = 150;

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
      List<String> words) {}

  /** The texts of a setting. */
  private record Texts(
      Setting setting,
      FoldedText title,
      FoldedText path,
      FoldedText key,
      FoldedText details,
      FoldedText explanation,
      List<FoldedText> choices) {
    static Texts of(Setting setting, Messages messages) {
      return new Texts(
          setting,
          FoldedText.of(setting.title(messages)),
          FoldedText.of(String.join(" › ", setting.path(messages))),
          FoldedText.of(setting.key()),
          FoldedText.of(
              String.join(
                  "  ·  ",
                  Stream.concat(Stream.of(setting.key()), setting.org().stream()).toList())),
          // All the commands have the same: how a shortcut is replaced.
          FoldedText.of(setting.field().flatMap(_ -> setting.explanation(messages)).orElse("")),
          setting.field().stream()
              .flatMap(field -> field.choiceNames(messages))
              .map(FoldedText::of)
              .toList());
    }

    /** Whether the title or the key has every word. */
    boolean isNamed(List<String> words) {
      return title.hasAll(words) || key.hasAll(words);
    }

    /** Whether a word is in what is shown of each setting. */
    boolean isSeen(String word) {
      return title.has(word) || path.has(word) || details.has(word);
    }

    boolean has(String word) {
      return isSeen(word)
          || explanation.has(word)
          || choices.stream().anyMatch(choice -> choice.has(word));
    }

    Hit hit(List<String> words, Messages messages) {
      List<String> unseen = words.stream().filter(word -> !isSeen(word)).toList();
      Optional<FoldedText> excerpt = Optional.empty();
      if (unseen.stream().anyMatch(explanation::has)) {
        excerpt = Optional.of(FoldedText.of(explanation.around(unseen, EXCERPT)));
      } else if (!unseen.isEmpty()) {
        excerpt =
            choices.stream()
                .filter(choice -> unseen.stream().anyMatch(choice::has))
                .findFirst()
                .map(choice ->
                    FoldedText.of(messages.text("preferences.search.choice", choice.text())));
      }
      return new Hit(setting, title, path, details, excerpt, words);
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
   * Returns the settings that have every word that is typed: first those whose title or key has
   * them all, then the others.
   *
   * @param wanted which settings count
   */
  List<Hit> find(String typed, Predicate<Setting> wanted) {
    List<String> words = FoldedText.words(typed);
    if (words.isEmpty()) {
      return List.of();
    }
    List<Texts> found =
        all.stream()
            .filter(texts -> wanted.test(texts.setting()))
            .filter(texts -> words.stream().allMatch(texts::has))
            .toList();
    return Stream.concat(
            found.stream().filter(texts -> texts.isNamed(words)),
            found.stream().filter(texts -> !texts.isNamed(words)))
        .map(texts -> texts.hit(words, messages))
        .toList();
  }
}
