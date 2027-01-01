package orgami.app.views.preferences;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import orgami.app.i18n.Messages;
import orgami.app.platform.OperatingSystem;
import orgami.app.platform.SystemPresence.Place;
import orgami.engine.preferences.PreferencePath;

/** What this window calls the keys of the preferences, for what speaks of them elsewhere. */
public final class SettingTitles {
  /**
   * Some things about keys of one category.
   *
   * @param title that of the category; empty for keys that have no title
   */
  public record Group<T>(Optional<String> title, List<Named<T>> items) {
    public Group {
      items = List.copyOf(items);
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Group[" + items.size() + "]";
    }
  }

  /**
   * One of them.
   *
   * @param name the title of its key, or the key as it is written if it has none
   */
  public record Named<T>(String name, T item) {
    /** Describes nothing: a key may have a word of the user. */
    @Override
    public String toString() {
      return "Named[]";
    }
  }

  private record Found(Category category, String name) {
    /** Leaves out the name, which may have a word of the user. */
    @Override
    public String toString() {
      return "Found[" + category + "]";
    }
  }

  private final Messages messages;
  private final List<Setting> settings;

  /**
   * @param place where the item in the menu bar is on this system
   * @param system the running one
   */
  public SettingTitles(Messages messages, Place place, OperatingSystem system) {
    this.messages = messages;
    this.settings = Catalog.settings(new Host(place, system));
  }

  /**
   * Returns things by the categories of their keys, in the order of the window; those whose key has
   * no title come last. In a category they stay in their order.
   */
  public <T> List<Group<T>> group(List<T> things, Function<T, PreferencePath> key) {
    Map<Category, List<Named<T>>> known = new EnumMap<>(Category.class);
    List<Named<T>> unknown = new ArrayList<>();
    for (T thing : things) {
      PreferencePath path = key.apply(thing);
      find(path)
          .ifPresentOrElse(
              found ->
                  known
                      .computeIfAbsent(found.category(), _ -> new ArrayList<>())
                      .add(new Named<>(found.name(), thing)),
              () -> unknown.add(new Named<>(path.toString(), thing)));
    }
    List<Group<T>> groups = new ArrayList<>();
    known.forEach((category, items) ->
        groups.add(new Group<>(Optional.of(messages.text(category.titleKey())), items)));
    if (!unknown.isEmpty()) {
      groups.add(new Group<>(Optional.empty(), unknown));
    }
    return groups;
  }

  private Optional<Found> find(PreferencePath path) {
    return at(path, List.of())
        // A list as a whole has the title of its section.
        .or(() ->
            settings.stream()
                .filter(setting -> setting.isInListAt(path))
                .findFirst()
                .map(setting ->
                    new Found(
                        setting.page().category(),
                        messages.text(setting.block().titleKey(setting.page())))))
        .or(() -> above(path));
  }

  private Optional<Found> at(PreferencePath path, List<String> below) {
    return settings.stream()
        .filter(setting -> setting.isAt(path))
        .findFirst()
        .map(setting -> {
          List<String> names = new ArrayList<>(setting.names(path));
          names.addAll(below);
          String title = setting.title(messages);
          return new Found(
              setting.page().category(),
              names.isEmpty()
                  ? title
                  : messages.text("settings.change.of", title, String.join(", ", names)));
        });
  }

  /** One setting may be a table, whose keys the user chooses. */
  private Optional<Found> above(PreferencePath path) {
    for (int size = path.steps().size() - 1; size > 0; size--) {
      List<String> below =
          path.steps().subList(size, path.steps().size()).stream().map(Object::toString).toList();
      Optional<Found> found = at(new PreferencePath(path.steps().subList(0, size)), below);
      if (found.isPresent()) {
        return found;
      }
    }
    return Optional.empty();
  }
}
