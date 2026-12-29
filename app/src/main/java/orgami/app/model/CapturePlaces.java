package orgami.app.model;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import orgami.app.session.WorkspaceContent;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.store.FileSnapshot;

/**
 * The files where a new entry can go, and their headings. Only what Org would find again by its
 * titles is there: a heading that has a twin, or that skips a level, is not. Immutable.
 */
public final class CapturePlaces {
  /** Between a file and a heading of it. */
  private static final String STEP = " › ";

  /** Org skips these counters around a title when it looks for it; they change with the tasks. */
  private static final Pattern COOKIES =
      Pattern.compile("^(?:\\[[0-9%/]+\\] *)+|(?: *\\[[0-9%/]+\\])+$");

  public static final CapturePlaces EMPTY = new CapturePlaces(List.of(), List.of());

  /** What there is to see of a place, and the same without case and accents. */
  private record Known(CapturePlace place, String name, String folded) {
    Known(CapturePlace place, String name) {
      this(place, name, TypeAhead.folded(name));
    }
  }

  private final List<Path> roots;
  private final List<Known> known;
  private final Map<CapturePlace, Known> byPlace;

  private CapturePlaces(List<Path> roots, List<Known> known) {
    this.roots = roots;
    this.known = known;
    this.byPlace =
        known.stream().collect(Collectors.toMap(Known::place, place -> place, (a, _) -> a));
  }

  /** Looks at every entry: not for the JavaFX Application Thread. */
  public static CapturePlaces of(WorkspaceContent content) {
    List<Known> known = new ArrayList<>();
    for (FileSnapshot file : content.files().values()) {
      Optional<FileOutline> outline = content.outline(file.path());
      if (!file.readOnlyReasons().isEmpty() || outline.isEmpty()) {
        continue;
      }
      String name = name(content.roots(), file.path());
      known.add(new Known(new CapturePlace(file.path(), List.of()), name));
      addHeadings(outline.get(), name, known);
    }
    return new CapturePlaces(content.roots(), List.copyOf(known));
  }

  private static void addHeadings(FileOutline outline, String file, List<Known> known) {
    List<EntryInfo> entries = outline.entries();
    // Org does not tell letter case apart there.
    Map<List<String>, Integer> twins = new HashMap<>();
    List<List<String>> paths = new ArrayList<>();
    for (EntryInfo entry : entries) {
      List<String> titles =
          Stream.concat(entry.outlinePath().stream(), Stream.of(entry.title()))
              .map(title -> COOKIES.matcher(title).replaceAll(""))
              .toList();
      paths.add(titles);
      twins.merge(plain(titles), 1, Integer::sum);
    }
    for (int i = 0; i < entries.size(); i++) {
      List<String> titles = paths.get(i);
      if (entries.get(i).entry().level() == titles.size()
          && titles.stream().noneMatch(String::isBlank)
          && !entries.get(i).archived()
          && isAlone(titles, twins)) {
        known.add(
            new Known(
                new CapturePlace(outline.file().path(), titles),
                file + STEP + String.join(STEP, titles)));
      }
    }
  }

  private static boolean isAlone(List<String> titles, Map<List<String>, Integer> twins) {
    List<String> plain = plain(titles);
    for (int length = 1; length <= plain.size(); length++) {
      if (twins.getOrDefault(plain.subList(0, length), 1) > 1) {
        return false;
      }
    }
    return true;
  }

  private static List<String> plain(List<String> titles) {
    return titles.stream().map(title -> title.toLowerCase(Locale.ROOT)).toList();
  }

  /**
   * Returns the path of a file in its folder, after the name of the folder if there are several.
   */
  private static String name(List<Path> roots, Path file) {
    return roots.stream()
        .filter(file::startsWith)
        .max(Comparator.comparingInt(Path::getNameCount))
        .map(root -> {
          String path = root.relativize(file).toString();
          return roots.size() > 1 && root.getFileName() != null
              ? root.getFileName().resolve(path).toString()
              : path;
        })
        .orElseGet(file::toString);
  }

  /** Returns what to show for a place, known or not. */
  public String name(CapturePlace place) {
    return String.join(
        STEP,
        Stream.concat(Stream.of(name(roots, place.file())), place.titles().stream()).toList());
  }

  /** Whether an entry can go there. */
  public boolean has(CapturePlace place) {
    return byPlace.containsKey(place);
  }

  /** Returns the first file, if there is one. */
  public Optional<CapturePlace> first() {
    return known.stream().findFirst().map(Known::place);
  }

  /**
   * Returns the places whose name has every word of a text, in the order of the files; only the
   * files if there is no word.
   *
   * @param without places that are not wanted
   */
  public List<CapturePlace> matching(String text, Collection<CapturePlace> without, int limit) {
    List<String> words = List.of(TypeAhead.folded(text.strip()).split("\\s+"));
    boolean all = !text.isBlank();
    Set<CapturePlace> left = Set.copyOf(without);
    return known.stream()
        .filter(place -> all || place.place().titles().isEmpty())
        .filter(place -> words.stream().allMatch(place.folded()::contains))
        .map(Known::place)
        .filter(place -> !left.contains(place))
        .limit(limit)
        .toList();
  }

  /** Whether the name of a place has every word of a text. */
  public boolean matches(CapturePlace place, String text) {
    String name = TypeAhead.folded(name(place));
    return Stream.of(TypeAhead.folded(text.strip()).split("\\s+")).allMatch(name::contains);
  }

  /** Returns the new file that a text names, if it is the path of an Org file in the folders. */
  public Optional<CapturePlace> newFile(String text) {
    String path = text.strip();
    if (!path.endsWith(".org") || path.length() == ".org".length() || roots.isEmpty()) {
      return Optional.empty();
    }
    try {
      Path root = roots.getFirst();
      return Optional.of(root.resolve(path).normalize())
          .filter(file -> file.startsWith(root) && !file.getFileName().toString().equals(".org"))
          .map(file -> new CapturePlace(file, List.of()))
          .filter(place -> !has(place));
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "CapturePlaces[" + known.size() + "]";
  }
}
