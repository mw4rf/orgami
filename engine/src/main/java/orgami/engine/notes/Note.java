package orgami.engine.notes;

import java.nio.file.Path;
import java.util.Objects;

/**
 * A file of the folders of notes.
 *
 * @param title the {@code #+TITLE:} lines of the file, joined by a space, as {@code org-get-title}
 *     gives them; the name of the file without its extension if there is none, or a blank one, as
 *     {@code org-publish-find-title} does
 */
public record Note(Path file, String title) {
  public Note {
    Objects.requireNonNull(file);
    Objects.requireNonNull(title);
  }

  /** Describes nothing of the content (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Note[]";
  }
}
