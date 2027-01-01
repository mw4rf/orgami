package orgami.engine.links;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.links.Resolution.Found;
import orgami.orgcore.inline.Link;

/**
 * What links to each entry and each file of a workspace. Immutable, and a pure function of the
 * {@link LinkResolver} it is made with, whatever the states that it went through.
 *
 * <p>Whoever holds a {@link LinkIndex} holds this beside it, and calls {@link #update} with a
 * resolver for each new one. The links of the files that did not change are not read again. Where
 * they lead is, for all of them: a change in one file can give a link of another one a second
 * identifier to choose from, or take its heading away. A look-up costs much less than reading, but
 * this is still not for the thread of the interface.
 *
 * <p>Results are in the order of the paths of the files that have the links, then of the text.
 */
public final class Backlinks {
  /**
   * A link that leads somewhere.
   *
   * @param destination where; it may be a target or a line inside the entry
   */
  public record Backlink(FoundLink link, Found destination) {
    public Backlink {
      Objects.requireNonNull(link);
      Objects.requireNonNull(destination);
    }

    /** Describes the place only: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Backlink[link=" + link + "]";
    }
  }

  public static final Backlinks EMPTY = new Backlinks(Map.of(), Map.of(), Map.of(), Map.of());

  /** By the index of the file, which has no equality but identity. */
  private final Map<FileIndex, List<FoundLink>> links;

  private final Map<EntryInfo, List<Backlink>> toEntries;
  private final Map<Path, List<Backlink>> toFiles;

  /** Those that name a day, whether it has a note or not. */
  private final Map<LocalDate, List<FoundLink>> toDays;

  private Backlinks(
      Map<FileIndex, List<FoundLink>> links,
      Map<EntryInfo, List<Backlink>> toEntries,
      Map<Path, List<Backlink>> toFiles,
      Map<LocalDate, List<FoundLink>> toDays) {
    this.links = links;
    this.toEntries = toEntries;
    this.toFiles = toFiles;
    this.toDays = toDays;
  }

  public static Backlinks of(LinkResolver resolver) {
    return EMPTY.update(resolver);
  }

  /** Returns the links of another state of the workspace. */
  public Backlinks update(LinkResolver resolver) {
    Map<FileIndex, List<FoundLink>> all = new IdentityHashMap<>();
    Map<EntryInfo, List<Backlink>> entries = new IdentityHashMap<>();
    Map<Path, List<Backlink>> files = new HashMap<>();
    Map<LocalDate, List<FoundLink>> days = new HashMap<>();
    for (FileIndex file : resolver.index().workspace().files()) {
      List<FoundLink> known = links.get(file);
      List<FoundLink> found = known == null ? FoundLink.all(file.outline()) : known;
      all.put(file, found);
      for (FoundLink link : found) {
        if (resolver.resolve(link) instanceof Found destination) {
          Optional<EntryInfo> entry = destination.entry();
          List<Backlink> others =
              entry.isPresent()
                  ? entries.computeIfAbsent(entry.get(), _ -> new ArrayList<>(1))
                  : files.computeIfAbsent(destination.file(), _ -> new ArrayList<>(1));
          others.add(new Backlink(link, destination));
        }
        if (link.link().kind() != Link.Kind.EXTERNAL || link.link().form() == Link.Form.BRACKET) {
          // One between brackets may be an abbreviation.
          resolver
              .day(link)
              .ifPresent(day -> days.computeIfAbsent(day, _ -> new ArrayList<>(1)).add(link));
        }
      }
    }
    return new Backlinks(all, entries, files, days);
  }

  /**
   * Returns the links to an entry, and to the targets, names and lines of its own text. The entry
   * itself may have some of them. The links to its children are not here, but with these.
   *
   * @param entry one of the index that this was made with; there is nothing for another state of it
   */
  public List<Backlink> to(EntryInfo entry) {
    return Collections.unmodifiableList(toEntries.getOrDefault(entry, List.of()));
  }

  /**
   * Returns the links to a file as a whole, by its path or its identifier, and to the places before
   * its first headline. The links to its entries are with these.
   */
  public List<Backlink> to(Path file) {
    return Collections.unmodifiableList(toFiles.getOrDefault(file, List.of()));
  }

  /**
   * Returns the links that lead to a day as {@link LinkResolver#day} says: by its name, by the file
   * of its note or by its heading in a date tree, whether the day has a note or not.
   */
  public List<FoundLink> toDay(LocalDate day) {
    return Collections.unmodifiableList(toDays.getOrDefault(day, List.of()));
  }

  /** Returns all links that lead somewhere, each once, in no order. */
  Stream<Backlink> all() {
    return Stream.concat(toEntries.values().stream(), toFiles.values().stream())
        .flatMap(List::stream);
  }

  /** Describes the sizes only: file content never reaches a log (plan/TESTING.md §7). */
  @Override
  public String toString() {
    return "Backlinks[entries=" + toEntries.size() + ", files=" + toFiles.size() + "]";
  }
}
