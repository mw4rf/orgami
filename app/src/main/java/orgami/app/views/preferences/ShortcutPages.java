package orgami.app.views.preferences;

import java.util.List;

/** Shortcuts: the table {@code [shortcuts]}. */
final class ShortcutPages {
  private ShortcutPages() {}

  static List<Page> pages() {
    return List.of(
        Page.of(
            Category.SHORTCUTS,
            "shortcuts",
            Block.of("commands", new ShortcutsSection.Commanded())));
  }
}
