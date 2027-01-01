package orgami.app.views.preferences;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;
import orgami.engine.preferences.PreferencePath;
import orgami.engine.preferences.PreferencesDocument;

/**
 * A key of the file with its place in the window: what a search needs to know of it. A page that
 * shows no key has an entry of its own, with an empty key ({@link CommandSection.Offered}).
 */
record Setting(Page page, Block block, Part.Entry entry) {
  /** What stands in a key for any item of a list, and for any name that the user has chosen. */
  private static final String ITEM = "[]";

  private static final String NAME = "<name>";

  /** Returns the key as the file writes it, such as {@code capture.template[].name}. */
  String key() {
    return entry.key();
  }

  /** Returns how it is edited; empty for the shortcut of a command. */
  Optional<Field> field() {
    return entry.field();
  }

  String title(Messages messages) {
    return messages.text(entry.titleKey());
  }

  Optional<String> explanation(Messages messages) {
    return messages.find(entry.hintKey());
  }

  /**
   * Returns the words by which people look for it that its title does not have; none for the
   * shortcut of a command. The bundles write them with commas between them.
   */
  List<String> words(Messages messages) {
    return wordsKey().flatMap(messages::find).stream()
        .flatMap(words -> Stream.of(words.split(",", -1)))
        .map(String::strip)
        .toList();
  }

  /** Returns the key of these words, which the bundles may not have. */
  Optional<String> wordsKey() {
    return isKeyless() ? Optional.of(entry.titleKey() + ".words") : field().map(Field::wordsKey);
  }

  /** Whether it is what a page offers beside the keys of the file, and not one of them. */
  boolean isKeyless() {
    return key().isEmpty();
  }

  /** Returns the Org variables that it stands for. */
  List<String> org() {
    return entry.org();
  }

  /** Whether a change applies at the next start only. */
  boolean nextStart() {
    return entry.nextStart();
  }

  /** Returns the titles of the category, the page and the section, each different from the last. */
  List<String> path(Messages messages) {
    return Stream.of(page.category().titleKey(), page.titleKey(), block.titleKey(page))
        .map(messages::text)
        .distinct()
        .toList();
  }

  // --- Its places in a file --------------------------------------------------

  private List<String> steps() {
    return Stream.of(key().split("\\."))
        .flatMap(step ->
            step.endsWith(ITEM)
                ? Stream.of(step.substring(0, step.length() - ITEM.length()), ITEM)
                : Stream.of(step))
        .toList();
  }

  /** Whether a path is one of its places. */
  boolean isAt(PreferencePath path) {
    return path.steps().size() == steps().size() && isIn(path);
  }

  /** Whether one of its places is in what stands at a path, such as a list or an item of it. */
  boolean isIn(PreferencePath path) {
    List<String> steps = steps();
    if (path.steps().size() > steps.size()) {
      return false;
    }
    for (int i = 0; i < path.steps().size(); i++) {
      Object step = path.steps().get(i);
      String wanted = steps.get(i);
      if (step instanceof Integer
          ? !wanted.equals(ITEM)
          : !wanted.equals(NAME) && !wanted.equals(step)) {
        return false;
      }
    }
    return true;
  }

  /** Whether a path is that of a list whose items have it. */
  boolean isInListAt(PreferencePath path) {
    int size = path.steps().size();
    return steps().size() > size && steps().get(size).equals(ITEM) && isIn(path);
  }

  /** Returns the names in one of its places that the user has chosen. */
  List<String> names(PreferencePath place) {
    List<String> steps = steps();
    return IntStream.range(0, steps.size())
        .filter(i -> steps.get(i).equals(NAME))
        .mapToObj(i -> place.steps().get(i).toString())
        .toList();
  }

  /** Whether a file has the key, for one item or one name at least. */
  boolean isSet(PreferencesDocument document) {
    return isSetIn(Part.TOP, document);
  }

  /** Whether a file has the key in what stands at a path, which {@link #isIn} has accepted. */
  boolean isSetIn(PreferencePath path, PreferencesDocument document) {
    List<String> below = steps().subList(path.steps().size(), steps().size());
    return document.value(path).filter(value -> isSet(value, below)).isPresent();
  }

  private static boolean isSet(Object value, List<String> steps) {
    if (steps.isEmpty()) {
      return true;
    }
    List<String> rest = steps.subList(1, steps.size());
    return switch (value) {
      case List<?> items when steps.getFirst().equals(ITEM) ->
          items.stream().anyMatch(item -> isSet(item, rest));
      case Map<?, ?> table when steps.getFirst().equals(NAME) ->
          table.values().stream().anyMatch(part -> isSet(part, rest));
      case Map<?, ?> table when table.get(steps.getFirst()) != null ->
          isSet(table.get(steps.getFirst()), rest);
      default -> false;
    };
  }
}
