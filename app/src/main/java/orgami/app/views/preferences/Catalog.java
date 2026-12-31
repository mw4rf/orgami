package orgami.app.views.preferences;

import java.util.List;
import java.util.stream.Stream;

/**
 * Every page of the window, in the order in which they are shown, and through them every key of the
 * preferences (plan/CONFIG.md). A key that no page has can be edited in the file only.
 *
 * <p>To add a key, add a line with its {@link Field} to a block of the class of its category, and
 * its texts to the bundles. To add a page, add it to {@code pages()} of that class.
 */
final class Catalog {
  private static final List<Page> PAGES =
      Stream.of(
              FilesPages.pages(),
              AppearancePages.pages(),
              TaskPages.pages(),
              AgendaPages.pages(),
              CalendarPages.pages(),
              NotesPages.pages(),
              EditorPages.pages(),
              CapturePages.pages(),
              OrgTextPages.pages(),
              ReminderPages.pages(),
              SyncPages.pages(),
              SafetyPages.pages(),
              WindowPages.pages(),
              ShortcutPages.pages())
          .flatMap(List::stream)
          .toList();

  private Catalog() {}

  static List<Page> pages() {
    return PAGES;
  }

  /** Returns the pages of a category; none for one whose pages have no key yet. */
  static List<Page> pages(Category category) {
    return PAGES.stream().filter(page -> page.category() == category).toList();
  }

  /** Returns the page with an id. */
  static Page page(String id) {
    return PAGES.stream().filter(page -> page.id().equals(id)).findFirst().orElseThrow();
  }

  /**
   * Returns every key that is edited in the window, those of the items of lists included, in the
   * order of the pages. Nothing is asked of the file, and no control is made.
   */
  static List<Setting> settings(Host host) {
    return PAGES.stream()
        .flatMap(page ->
            page.blocks().stream()
                .flatMap(block ->
                    block.parts().stream()
                        .flatMap(part -> part.entries(host, ""))
                        .map(entry -> new Setting(page, block, entry))))
        .toList();
  }
}
