package orgami.app.views.preferences;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.app.i18n.Messages;

/** A key of the file with its place in the window: what a search needs to know of it. */
record Setting(Page page, Block block, Part.Entry entry) {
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
}
