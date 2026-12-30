package orgami.engine.ical;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.index.WrittenPath;

/**
 * What names an entry from one export to the next.
 *
 * <p>It is the property {@code ID}. An entry without one, or with one that another entry of the
 * files has too, is named by a digest of its place: the path of the file from the folder of the
 * workspace, the titles above the entry and its own, as {@link PlainTitle} gives them, and its rank
 * among the entries that have all of this in common.
 *
 * <p>So the name of an entry without {@code ID} does not change with keywords, priorities, tags,
 * dates, bodies, cookies or other entries. It changes when the entry or one above it gets another
 * title or place, when the file is renamed or moved, when an entry with the same titles comes or
 * goes before it, and when the entry gets an {@code ID}. The digest does not reveal the title.
 */
public final class EntryIdentities {
  private static final String ID = "ID";

  private final List<FileOutline> files;
  private final List<Path> roots;
  private final Map<String, Integer> ids = new HashMap<>();

  /** Made when the first entry without a usable identifier comes. */
  private Map<EntryInfo, String> places;

  /**
   * @param files those among which an {@code ID} must be the only one, in a stable order
   * @param roots the folders of the workspace; without the one of a file, its whole path counts
   */
  public EntryIdentities(List<FileOutline> files, List<Path> roots) {
    this.files = files;
    // The innermost first.
    this.roots =
        roots.stream().sorted(Comparator.comparing(Path::getNameCount).reversed()).toList();
    for (FileOutline file : files) {
      for (EntryInfo entry : file.entries()) {
        id(entry).ifPresent(id -> ids.merge(id, 1, Integer::sum));
      }
    }
  }

  /** Returns the name of an entry of the files. */
  public String of(EntryInfo entry) {
    Optional<String> id = id(entry).filter(value -> ids.get(value) == 1);
    if (id.isPresent()) {
      return id.get();
    }
    if (places == null) {
      places = places();
    }
    return places.get(entry);
  }

  private static Optional<String> id(EntryInfo entry) {
    return entry.ownProperty(ID).map(PropertyValue::text).filter(id -> !id.isBlank());
  }

  private Map<EntryInfo, String> places() {
    Map<EntryInfo, String> found = new IdentityHashMap<>();
    Map<EntryInfo, String> titles = new IdentityHashMap<>();
    Map<String, Integer> ranks = new HashMap<>();
    for (FileOutline file : files) {
      String path = path(file.file().path());
      for (EntryInfo entry : file.entries()) {
        String above = entry.parent().map(titles::get).orElse(path);
        // No title holds a line break.
        String all = above + "\n" + PlainTitle.of(entry);
        titles.put(entry, all);
        int rank = ranks.merge(all, 1, Integer::sum);
        found.put(entry, "place-" + digest(all + "\n\n" + rank));
      }
    }
    return found;
  }

  /** Two machines that share a workspace seldom have it at the same place. */
  private String path(Path file) {
    Path shown =
        roots.stream()
            .filter(file::startsWith)
            .findFirst()
            .map(root -> root.relativize(file))
            .orElse(file);
    return WrittenPath.of(shown);
  }

  private static String digest(String text) {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash, 0, 16);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("every Java platform has SHA-256", e);
    }
  }
}
