package orgami.engine.index;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import orgami.engine.settings.OrgFile;

/**
 * What one file contributes to a {@link WorkspaceIndex}. Immutable, and a pure function of the
 * file: it can be made on any thread, and stays valid when other files change.
 */
public final class FileIndex {
  private static final String ID = "ID";

  private final FileOutline outline;
  private final Map<String, List<IdHolder>> ids;
  private final List<IdLink> links;

  /** The links by target without search option, and those with one by their whole target. */
  private final Map<String, List<IdLink>> linksById;

  private final Map<String, List<IdLink>> linksWithOption;
  private final Map<Facet, Map<String, List<EntryInfo>>> facets = new EnumMap<>(Facet.class);

  private FileIndex(FileOutline outline) {
    this.outline = outline;
    Map<String, List<IdHolder>> ids = new HashMap<>();
    outline.property(ID).ifPresent(id -> addId(ids, Optional.empty(), id));
    for (EntryInfo entry : outline.entries()) {
      entry.ownProperty(ID).ifPresent(id -> addId(ids, Optional.of(entry), id.text()));
    }
    this.ids = frozen(ids);
    this.links = IdLinkFinder.links(outline);
    Map<String, List<IdLink>> linksById = new HashMap<>();
    Map<String, List<IdLink>> linksWithOption = new HashMap<>();
    for (IdLink link : links) {
      String id = IdLink.withoutOption(link.target());
      add(linksById, id, link);
      if (!id.equals(link.target())) {
        add(linksWithOption, link.target(), link);
      }
    }
    this.linksById = frozen(linksById);
    this.linksWithOption = frozen(linksWithOption);
    for (Facet facet : Facet.values()) {
      Map<String, List<EntryInfo>> entries = new HashMap<>();
      for (EntryInfo entry : outline.entries()) {
        Set<String> keys = new LinkedHashSet<>(facet.keys(entry));
        keys.forEach(key -> add(entries, key, entry));
      }
      facets.put(facet, frozen(entries));
    }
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

  /** Returns the {@code id:} links of the file, in text order. */
  public List<IdLink> links() {
    return links;
  }

  List<IdLink> linksTo(String id) {
    return linksById.getOrDefault(id, List.of());
  }

  List<IdLink> linksWithOption(String target) {
    return linksWithOption.getOrDefault(target, List.of());
  }

  Map<String, List<EntryInfo>> entries(Facet facet) {
    return facets.get(facet);
  }

  /** A blank value is no identifier, as for Org. */
  private void addId(Map<String, List<IdHolder>> ids, Optional<EntryInfo> entry, String id) {
    if (!id.isBlank()) {
      var span = entry.isPresent() ? entry.get().propertyPlace(ID) : outline.propertyPlace(ID);
      add(ids, id, new IdHolder(outline.file().path(), entry, id, span.orElseThrow()));
    }
  }

  private static <T> void add(Map<String, List<T>> map, String key, T value) {
    map.computeIfAbsent(key, _ -> new ArrayList<>(1)).add(value);
  }

  private static <T> Map<String, List<T>> frozen(Map<String, List<T>> map) {
    map.replaceAll((_, values) -> List.copyOf(values));
    return Map.copyOf(map);
  }

  /** Describes the size only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "FileIndex[entries=" + outline.entries().size() + ", ids=" + ids.size() + "]";
  }
}
