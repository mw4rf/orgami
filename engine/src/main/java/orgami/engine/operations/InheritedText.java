package orgami.engine.operations;

import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.PropertyValue;
import orgami.engine.settings.Settings;

/** The properties by which an entry and those below it change how Org works on them. */
final class InheritedText {
  private static final String NIL = "nil";

  private InheritedText() {}

  /**
   * Returns the value of a property with inheritance, whatever the preferences say, and {@code nil}
   * as written: for these properties it turns something off, which their absence does not.
   */
  static Optional<String> of(EntryInfo entry, String name) {
    Optional<String> value = entry.inheritedProperty(name).map(PropertyValue::text);
    return value.isPresent() || !isWritten(entry, name) ? value : Optional.of(NIL);
  }

  private static boolean isWritten(EntryInfo entry, String name) {
    for (Optional<EntryInfo> at = Optional.of(entry); at.isPresent(); at = at.get().parent()) {
      if (at.get().propertyPlace(name).isPresent()) {
        return true;
      }
    }
    // The file may say it in a #+PROPERTY: line; its drawer is seen through the value only.
    return entry.file().settings().propertyDefaults().containsKey(Settings.propertyKey(name));
  }
}
