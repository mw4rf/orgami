package orgami.engine.operations;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import orgami.engine.settings.OrgFile;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.ZerothSection;

/** The property {@code ID} in a file. */
final class Identifiers {
  static final String KEY = "ID";

  /** The word that stands for the absence of a value. */
  private static final String NIL = "nil";

  private Identifiers() {}

  /** Returns whether a text can be an identifier that orgami writes. */
  static boolean isValid(String id) {
    return !id.isEmpty() && !id.equals(NIL) && !PropertyRules.hasWhitespace(id);
  }

  /**
   * Returns the identifiers of a drawer, those of the lines {@code :ID+:} included, which count for
   * Org (oracle {@code id-existing-plus}). An empty one and {@code nil} are none (oracle {@code
   * id-existing-empty}, {@code id-existing-nil}).
   *
   * <p>Of several lines Org sees the last one only, and replaces the first one if the last is empty
   * (oracle {@code id-existing-then-empty}). Links may lead to any of them, so all count here.
   */
  static List<String> of(Optional<PropertyDrawer> drawer, SourceText source) {
    return written(drawer, source).filter(value -> !value.equals(NIL)).toList();
  }

  /** Returns the same with {@code nil}, by which the store may know an entry all the same. */
  private static Stream<String> written(Optional<PropertyDrawer> drawer, SourceText source) {
    return drawer.map(PropertyDrawer::properties).orElse(List.of()).stream()
        .filter(line ->
            orgami.engine.operations.PropertyDrawer.isSameKey(
                line.name(source).map(source::text).orElse(""), KEY))
        .map(NodeProperty::value)
        .flatMap(Optional::stream)
        .map(source::text)
        .filter(value -> !value.chars().allMatch(c -> OrgCharacters.isWhitespace((char) c)));
  }

  /** Returns those of the entries and of the file itself. */
  static Set<String> in(OrgFile file) {
    return in(file.document());
  }

  static Set<String> in(Document document) {
    Set<String> found = new HashSet<>(ofFile(document));
    for (Entry entry : document.allEntries()) {
      found.addAll(of(entry.propertyDrawer(), document.source()));
    }
    return found;
  }

  /** Returns those of the file itself. */
  static List<String> ofFile(Document document) {
    return of(document.zerothSection().flatMap(ZerothSection::propertyDrawer), document.source());
  }

  /** Whether an entry has something for an identifier, {@code nil} included. */
  static boolean hasText(Document document, Optional<PropertyDrawer> drawer) {
    return written(drawer, document.source()).findAny().isPresent();
  }

  static boolean hasOne(Document document, Optional<PropertyDrawer> drawer) {
    return !of(drawer, document.source()).isEmpty();
  }
}
