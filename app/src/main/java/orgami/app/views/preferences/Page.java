package orgami.app.views.preferences;

import java.util.List;

/**
 * A page of the window.
 *
 * @param id the id of its category, a slash and a name, such as {@code files/folders}; that of the
 *     category alone for the only page that it will ever have
 */
record Page(String id, Category category, List<Block> blocks) {
  Page {
    if (!id.equals(category.id()) && !id.startsWith(category.id() + "/")) {
      throw new IllegalArgumentException(id + " is not in " + category.id());
    }
  }

  static Page of(Category category, String id, Block... blocks) {
    return new Page(id, category, List.of(blocks));
  }

  /** Returns the key of its title. */
  String titleKey() {
    return "preferences.page." + dotted();
  }

  /** Returns its id as the keys of the texts have it. */
  String dotted() {
    return id.replace('/', '.');
  }

  @Override
  public String toString() {
    return id;
  }
}
