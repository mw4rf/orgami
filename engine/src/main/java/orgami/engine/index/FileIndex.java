package orgami.engine.index;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.Settings;
import orgami.orgcore.text.OrgCharacters;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.text.Span;
import orgami.orgcore.tree.PropertyDrawer;
import orgami.orgcore.tree.ZerothSection;

/**
 * What one file contributes to a {@link WorkspaceIndex}. Immutable, and a pure function of the
 * file: it can be made on any thread, and stays valid when other files change.
 */
public final class FileIndex {
  private static final String ID = "ID";

  private final FileOutline outline;
  private final Map<String, List<IdHolder>> ids;

  /** What an {@code id:} link can lead to, by the identifier without its letter case. */
  private final Map<String, List<IdHolder>> linkIds;

  private final Map<Facet, Map<String, List<EntryInfo>>> facets = new EnumMap<>(Facet.class);

  /** The inactive timestamps of one day, by that day. */
  private final Map<LocalDate, List<NamedDay>> days;

  /** Those of several days. Their days are not written out: a range may have thousands. */
  private final List<NamedDay> periods;

  private FileIndex(FileOutline outline) {
    this.outline = outline;
    Map<String, List<IdHolder>> ids = new HashMap<>();
    outline.property(ID).ifPresent(id -> addId(ids, Optional.empty(), id));
    for (EntryInfo entry : outline.entries()) {
      entry.ownProperty(ID).ifPresent(id -> addId(ids, Optional.of(entry), id.text()));
    }
    this.ids = frozen(ids);
    this.linkIds = frozen(linkIds(outline));
    for (Facet facet : Facet.values()) {
      Map<String, List<EntryInfo>> entries = new HashMap<>();
      for (EntryInfo entry : outline.entries()) {
        Set<String> keys = new LinkedHashSet<>(facet.keys(entry));
        keys.forEach(key -> add(entries, key, entry));
      }
      facets.put(facet, frozen(entries));
    }
    Map<LocalDate, List<NamedDay>> days = new HashMap<>();
    List<NamedDay> periods = new ArrayList<>();
    for (NamedDay named : NamedDay.all(outline)) {
      if (named.first().equals(named.last())) {
        add(days, named.first(), named);
      } else {
        periods.add(named);
      }
    }
    this.days = frozen(days);
    this.periods = List.copyOf(periods);
  }

  public static FileIndex of(OrgFile file) {
    return new FileIndex(FileOutline.of(file));
  }

  public FileOutline outline() {
    return outline;
  }

  /** Returns the identifiers of the file with what has them, more than one for a duplicate. */
  public Map<String, List<IdHolder>> ids() {
    return ids;
  }

  /**
   * Returns what an {@code id:} link can lead to here, in the order of the text, by the identifier
   * after {@link OrgCharacters#foldCase(String)}. Something with two lines may be there twice.
   */
  Map<String, List<IdHolder>> linkIds() {
    return linkIds;
  }

  /**
   * Every line {@code :ID:} counts, and by itself: the search of Org does not join the values that
   * {@code :ID+:} adds, nor prefer the last line, as the value of the property does (oracle {@code
   * links/ids}).
   */
  private static Map<String, List<IdHolder>> linkIds(FileOutline outline) {
    Map<String, List<IdHolder>> found = new HashMap<>();
    outline
        .file()
        .document()
        .zerothSection()
        .flatMap(ZerothSection::propertyDrawer)
        .ifPresent(drawer -> addLines(found, outline, Optional.empty(), drawer));
    for (EntryInfo entry : outline.entries()) {
      entry
          .entry()
          .propertyDrawer()
          .ifPresent(drawer -> addLines(found, outline, Optional.of(entry), drawer));
    }
    return found;
  }

  private static void addLines(
      Map<String, List<IdHolder>> found,
      FileOutline outline,
      Optional<EntryInfo> entry,
      PropertyDrawer drawer) {
    SourceText source = outline.file().document().source();
    drawer.properties().stream()
        .filter(property -> !property.extendsValue(source) && property.value().isPresent())
        .filter(property ->
            Settings.propertyKey(source.text(property.name(source).orElseThrow())).equals(ID))
        .forEach(property -> {
          Span span = property.value().orElseThrow();
          String id = source.text(span);
          add(
              found,
              OrgCharacters.foldCase(id),
              new IdHolder(outline.file().path(), entry, id, span));
        });
  }

  Map<String, List<EntryInfo>> entries(Facet facet) {
    return facets.get(facet);
  }

  /** Returns the inactive timestamps that name a day, in text order. */
  public List<NamedDay> naming(LocalDate day) {
    List<NamedDay> alone = days.getOrDefault(day, List.of());
    return periods.isEmpty()
        ? alone
        : Stream.concat(alone.stream(), periods.stream().filter(period -> period.names(day)))
            .sorted(Comparator.comparingInt(named -> named.stamp().start()))
            .toList();
  }

  /** A blank value is no identifier, as for Org. */
  private void addId(Map<String, List<IdHolder>> ids, Optional<EntryInfo> entry, String id) {
    if (!id.isBlank()) {
      var span = entry.isPresent() ? entry.get().propertyPlace(ID) : outline.propertyPlace(ID);
      add(ids, id, new IdHolder(outline.file().path(), entry, id, span.orElseThrow()));
    }
  }

  private static <K, T> void add(Map<K, List<T>> map, K key, T value) {
    map.computeIfAbsent(key, _ -> new ArrayList<>(1)).add(value);
  }

  private static <K, T> Map<K, List<T>> frozen(Map<K, List<T>> map) {
    map.replaceAll((_, values) -> List.copyOf(values));
    return Map.copyOf(map);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FileIndex[entries=" + outline.entries().size() + ", ids=" + ids.size() + "]";
  }
}
