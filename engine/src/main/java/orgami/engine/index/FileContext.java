package orgami.engine.index;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.Settings;
import orgami.orgcore.tree.ZerothSection;

/**
 * What the entries of a file inherit from it.
 *
 * @param properties those of the drawer before the first headline
 */
record FileContext(OrgFile file, LocalProperties properties) {
  static final String CATEGORY = "CATEGORY";

  static FileContext of(OrgFile file) {
    return new FileContext(
        file,
        LocalProperties.of(
            file.document().zerothSection().flatMap(ZerothSection::propertyDrawer),
            file.document().source()));
  }

  /** Returns the literal value of a property for the whole file. */
  Optional<String> literal(String key) {
    // Org gives the file a category before it looks at #+PROPERTY: lines, so these never do.
    Optional<String> standard =
        key.equals(CATEGORY)
            ? Optional.of(standardCategory())
            : Optional.ofNullable(settings().propertyDefaults().get(key));
    return properties.literal(key, standard);
  }

  /** Returns the category of an entry when no drawer gives one. */
  private String standardCategory() {
    return settings().category().orElseGet(() -> nameWithoutExtension(file.path()));
  }

  private static String nameWithoutExtension(Path path) {
    String name = path.getFileName() == null ? "" : path.getFileName().toString();
    int dot = name.lastIndexOf('.');
    return dot > 0 ? name.substring(0, dot) : name;
  }

  /** Returns the tags of a list that are passed on, the list itself when all are. */
  List<String> inheritable(List<String> tags) {
    Set<String> excluded = settings().tags().excludedFromInheritance();
    return tags.stream().noneMatch(excluded::contains)
        ? tags
        : tags.stream().filter(tag -> !excluded.contains(tag)).toList();
  }

  Settings settings() {
    return file.settings();
  }
}
