package orgami.engine.settings;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import orgami.engine.preferences.DurationPreferences;
import orgami.engine.preferences.LogPreferences;
import orgami.engine.preferences.StartupPreferences.Folding;
import orgami.engine.preferences.TypedProperty;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.Span;

/**
 * The settings in force in one file: Org's defaults, then the preferences, then the keyword lines
 * of the file (plan/ORG-FORMAT.md §7). Immutable; {@link SettingsReader} makes it.
 *
 * @param title the {@code #+TITLE:} lines, joined by a space
 * @param category the last {@code #+CATEGORY:} line, possibly empty
 * @param propertyDefaults the values of {@code #+PROPERTY:} lines by name in upper case, {@code
 *     KEY+} lines appended. An entry sees one only if the property is inherited.
 * @param properties the properties that the preferences declare
 * @param durations how long the units of a duration are, as the preferences say
 * @param imagesShown whether the images that the text links to are shown when it is opened
 * @param log what is recorded, {@code #+STARTUP:} options included
 * @param archiveLocation as {@code org-archive-location}
 * @param linkAbbreviations what the abbreviations of {@code #+LINK:} lines stand for
 * @param oddLevels whether the file has odd levels only, so that Org counts them 1, 2, 3; only the
 *     search language reads it
 * @param setupFiles where the values of {@code #+SETUPFILE:} lines are. orgami does not read the
 *     files they name, so these settings may differ from those of Emacs.
 */
public record Settings(
    TodoKeywords keywords,
    PriorityRange priorities,
    TagSettings tags,
    Optional<String> title,
    Optional<String> category,
    Map<String, String> propertyDefaults,
    List<TypedProperty> properties,
    DurationPreferences durations,
    Folding folded,
    boolean imagesShown,
    LogPreferences log,
    String archiveLocation,
    Map<String, String> linkAbbreviations,
    boolean oddLevels,
    List<Span> setupFiles) {
  public Settings {
    propertyDefaults = Collections.unmodifiableMap(new LinkedHashMap<>(propertyDefaults));
    properties = List.copyOf(properties);
    linkAbbreviations = Collections.unmodifiableMap(new LinkedHashMap<>(linkAbbreviations));
    setupFiles = List.copyOf(setupFiles);
  }

  /** Returns the name under which a property is looked up: letter case does not matter. */
  public static String propertyKey(String name) {
    return name.toUpperCase(Locale.ROOT);
  }

  /** Returns the declaration of a property, whatever the letter case of its name. */
  public Optional<TypedProperty> property(String name) {
    return properties.stream()
        .filter(property -> property.key().equalsIgnoreCase(name))
        .findFirst();
  }

  /** Returns whether the preferences declare that a property is inherited. */
  public boolean isInherited(String name) {
    return properties.stream()
        .anyMatch(property -> property.inherit() && property.key().equalsIgnoreCase(name));
  }

  /** Returns what the parser needs. A keyword that no headline could have is left out. */
  public SyntaxSettings syntax() {
    return syntax(keywords);
  }

  static SyntaxSettings syntax(TodoKeywords keywords) {
    Set<String> words =
        keywords.words().stream()
            .filter(word -> word.chars().noneMatch(Character::isWhitespace))
            .collect(Collectors.toSet());
    return new SyntaxSettings(words);
  }

  /**
   * Whether a file with the other settings is read and changed in the same way. Only the places of
   * the {@code #+SETUPFILE:} lines may differ, as orgami does nothing with them.
   */
  public boolean isSameAs(Settings other) {
    return keywords.isSameAs(other.keywords)
        && priorities.equals(other.priorities)
        && tags.equals(other.tags)
        && title.equals(other.title)
        && category.equals(other.category)
        && propertyDefaults.equals(other.propertyDefaults)
        && properties.equals(other.properties)
        && durations.equals(other.durations)
        && folded == other.folded
        && imagesShown == other.imagesShown
        && log.equals(other.log)
        && archiveLocation.equals(other.archiveLocation)
        && linkAbbreviations.equals(other.linkAbbreviations);
  }

  /** Describes nothing of the content: it never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Settings[" + keywords + ", " + tags + "]";
  }
}
