package orgami.engine.index;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.engine.settings.Settings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.NodeProperty;
import orgami.orgcore.tree.PropertyDrawer;

/**
 * The properties written in one drawer. Of several lines {@code :KEY:} the last one counts; each
 * line {@code :KEY+:} adds to the value, wherever it is in the drawer.
 */
final class LocalProperties {
  static final LocalProperties NONE = new LocalProperties(Map.of());

  /** What Org puts between the parts of a value. */
  private static final String SEPARATOR = " ";

  /** The word that stands for the absence of a value. */
  private static final String NIL = "nil";

  /**
   * What a drawer says of one property.
   *
   * @param base the value of {@code :KEY:}
   * @param added the values of {@code :KEY+:} in order
   * @param place the value of the line {@code :KEY:} that counts, else of the first {@code :KEY+:}
   */
  private record Lines(Optional<String> base, List<String> added, Optional<Span> place) {
    private static final Lines NONE = new Lines(Optional.empty(), List.of(), Optional.empty());
  }

  private final Map<String, Lines> lines;

  private LocalProperties(Map<String, Lines> lines) {
    this.lines = lines;
  }

  static LocalProperties of(Optional<PropertyDrawer> drawer, SourceText source) {
    if (drawer.isEmpty()) {
      return NONE;
    }
    Map<String, Lines> lines = new LinkedHashMap<>();
    for (NodeProperty property : drawer.get().properties()) {
      String key = Settings.propertyKey(source.text(property.name(source).orElseThrow()));
      String value = property.value().map(source::text).orElse("");
      Optional<Span> place = Optional.of(property.value().orElse(property.span()));
      Lines before = lines.getOrDefault(key, Lines.NONE);
      if (property.extendsValue(source)) {
        List<String> added = new ArrayList<>(before.added());
        added.add(value);
        lines.put(key, new Lines(before.base(), added, before.place().or(() -> place)));
      } else {
        lines.put(key, new Lines(Optional.of(value), before.added(), place));
      }
    }
    return new LocalProperties(lines);
  }

  /** Returns the names of the properties, in upper case, in text order. */
  Set<String> keys() {
    return Collections.unmodifiableSet(lines.keySet());
  }

  /** Returns where the value of a property is, its whole line if the value is empty. */
  Optional<Span> place(String key) {
    return lines.getOrDefault(key, Lines.NONE).place();
  }

  /** Returns whether there is a line {@code :KEY:}, which hides any inherited value. */
  boolean hasBase(String key) {
    return lines.getOrDefault(key, Lines.NONE).base().isPresent();
  }

  /** Returns the value here, without inheritance. */
  Optional<String> value(String key) {
    Lines found = lines.getOrDefault(key, Lines.NONE);
    List<String> parts = new ArrayList<>();
    found.base().filter(base -> !base.equals(NIL)).ifPresent(parts::add);
    parts.addAll(found.added());
    return parts.isEmpty() ? Optional.empty() : meaning(Optional.of(String.join(SEPARATOR, parts)));
  }

  /**
   * Returns the value as it is passed on to child entries: {@code nil} is still a word in it.
   *
   * @param inherited the same for what contains this drawer
   */
  Optional<String> literal(String key, Optional<String> inherited) {
    Lines found = lines.get(key);
    if (found == null) {
      return inherited;
    }
    List<String> parts = new ArrayList<>();
    found.base().or(() -> inherited).ifPresent(parts::add);
    parts.addAll(found.added());
    return Optional.of(String.join(SEPARATOR, parts));
  }

  /** Returns what a literal value means: {@code nil} is no value. */
  static Optional<String> meaning(Optional<String> literal) {
    return literal.filter(value -> !value.equals(NIL));
  }
}
