package orgami.engine.index;

import java.util.Collection;
import java.util.List;

/** What the entries of a workspace can be looked up by. Except for properties, case matters. */
public enum Facet {
  /** A tag of the headline itself. */
  OWN_TAG,
  /** A tag of the headline, of an ancestor or of the file, as far as tags are inherited. */
  TAG,
  /** The task keyword. */
  KEYWORD,
  /** The category, inherited or not. Every entry has one. */
  CATEGORY,
  /** The name of a property of the drawer of the entry, in upper case. */
  PROPERTY;

  /** Returns the keys under which an entry is found; one may be repeated. */
  Collection<String> keys(EntryInfo entry) {
    return switch (this) {
      case OWN_TAG -> entry.ownTags();
      case TAG -> entry.tags();
      case KEYWORD -> entry.keyword().map(List::of).orElse(List.of());
      case CATEGORY -> List.of(entry.category());
      case PROPERTY -> entry.propertyKeys();
    };
  }
}
