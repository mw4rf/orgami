package orgami.app.views.preferences;

import java.util.List;

/**
 * A section of a page: a title, a sentence of introduction if the bundles have one, and what stands
 * below them.
 *
 * <p>The texts are at {@code preferences.block.}, the id of the page with dots, a dot and the id of
 * the block; the introduction has {@code .intro} after it. A block that begins with a list needs
 * none: it has the title and the sentence of the list.
 *
 * @param id unique in its page
 */
record Block(String id, List<Part> parts) {
  static Block of(String id, Field... fields) {
    return of(id, Part.fields(fields));
  }

  static Block of(String id, Part... parts) {
    return new Block(id, List.of(parts));
  }

  /** Returns the key of its title on a page. */
  String titleKey(Page page) {
    return parts.getFirst().titleKey().orElseGet(() -> ownKey(page));
  }

  /** Returns the key of its introduction on a page, which the bundles may not have. */
  String introKey(Page page) {
    return parts
        .getFirst()
        .titleKey()
        .map(key -> key + ".hint")
        .orElseGet(() -> ownKey(page) + ".intro");
  }

  private String ownKey(Page page) {
    return "preferences.block." + page.dotted() + "." + id;
  }
}
