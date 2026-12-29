package orgami.orgcore.tree;

import java.util.Locale;
import java.util.Optional;

/** The keywords that set something for a whole file (plan/ORG-FORMAT.md §7). */
public enum FileKeyword {
  TITLE,
  CATEGORY,
  FILETAGS,
  TODO,
  SEQ_TODO,
  TYP_TODO,
  TAGS,
  PRIORITIES,
  PROPERTY,
  ARCHIVE,
  STARTUP,
  LINK;

  /** Returns the keyword with a name, whatever its letter case. */
  public static Optional<FileKeyword> of(String key) {
    String name = key.toUpperCase(Locale.ROOT);
    for (FileKeyword keyword : values()) {
      if (keyword.name().equals(name)) {
        return Optional.of(keyword);
      }
    }
    return Optional.empty();
  }
}
