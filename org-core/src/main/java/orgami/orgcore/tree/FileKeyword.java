package orgami.orgcore.tree;

import java.util.Optional;
import orgami.orgcore.text.OrgCharacters;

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
    for (FileKeyword keyword : values()) {
      if (key.length() == keyword.name().length()
          && OrgCharacters.startsWithIgnoringCase(key, 0, keyword.name())) {
        return Optional.of(keyword);
      }
    }
    return Optional.empty();
  }
}
