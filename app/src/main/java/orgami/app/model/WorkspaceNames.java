package orgami.app.model;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import orgami.app.session.WorkspaceContent;
import orgami.app.work.Background;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.links.LinkWriter;

/**
 * Finds the files of the workspace by their name and their title, and its entries by their title.
 * It asks the index only, and keeps the names as they are compared: those of a file are made again
 * when the file has changed, no other. It may be used by several threads, one after the other.
 *
 * <p>What is archived is left out, as from the searches: the entries are those of {@link
 * WorkspaceContent#listedFiles} that are not {@link EntryInfo#hidden}.
 */
public final class WorkspaceNames {
  /** How many are given of each kind. */
  public static final int LIMIT = 20;

  /** An entry is looked for by that many letters: one finds nearly all of them. */
  public static final int LETTERS = 2;

  /**
   * A file or an entry.
   *
   * @param name the title of an entry with what is shown of its links; that of a file, or its name
   * @param entry nothing for a file
   */
  public record Named(String name, Path file, Optional<EntryInfo> entry) {
    /** Describes the kind only: names come from the files (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Named[entry=" + entry.isPresent() + "]";
    }
  }

  /**
   * What is found of one kind.
   *
   * @param best the first ones, the best match first, then in the order of the workspace
   * @param more how many others there are
   * @param close whether the first one has more than the letters in order
   */
  public record Matches(List<Named> best, int more, boolean close) {
    private static final Matches NONE = new Matches(List.of(), 0, false);
  }

  public record Found(Matches files, Matches entries) {}

  /**
   * How much work was done, whatever the machine.
   *
   * @param made the names that were made ready to be compared
   * @param compared the names of entries that were compared
   */
  public record Work(long made, long compared) {}

  /** A name of an entry as it is compared; what is shown is made for the few that are found. */
  private record Known(EntryInfo entry, String name) {}

  private record KnownFile(Named file, List<String> names) {}

  private WorkspaceContent content;
  private List<KnownFile> files = List.of();
  private Map<FileOutline, List<Known>> entries = new IdentityHashMap<>();
  private long made;
  private long compared;

  /** Finds what matches a text. Not on the JavaFX Application Thread. */
  public Found find(String typed, WorkspaceContent now) {
    return find(typed, true, true, now);
  }

  /**
   * Finds what matches a text among the files, the entries or both; the others are not looked at.
   */
  public synchronized Found find(
      String typed, boolean amongFiles, boolean amongEntries, WorkspaceContent now) {
    Background.requireBackground();
    NameMatch match = new NameMatch(typed);
    if (match.length() == 0) {
      return new Found(Matches.NONE, Matches.NONE);
    }
    follow(now);
    Best<Named> bestFiles = new Best<>();
    for (KnownFile file : amongFiles ? files : List.<KnownFile>of()) {
      int rank = NameMatch.NONE;
      for (String name : file.names()) {
        int found = match.rank(name);
        rank = rank == NameMatch.NONE || found != NameMatch.NONE && found < rank ? found : rank;
      }
      bestFiles.add(file.file(), rank);
    }
    return new Found(
        new Matches(bestFiles.first(), bestFiles.more(), bestFiles.isClose()),
        !amongEntries || match.length() < LETTERS ? Matches.NONE : entries(match));
  }

  /**
   * Returns the names of some places, in their order, without those that are not in the workspace
   * or are archived. Not on the JavaFX Application Thread.
   */
  public synchronized Found of(List<Path> paths, List<EntryInfo> places, WorkspaceContent now) {
    Background.requireBackground();
    follow(now);
    Map<Path, Named> named = new HashMap<>();
    files.forEach(file -> named.put(file.file().file(), file.file()));
    return new Found(
        new Matches(paths.stream().map(named::get).filter(Objects::nonNull).toList(), 0, false),
        new Matches(
            places.stream()
                .filter(entry -> !entry.hidden() && named.containsKey(entry.file().path()))
                .map(WorkspaceNames::named)
                .toList(),
            0,
            false));
  }

  private void follow(WorkspaceContent now) {
    if (now != content) {
      files = files(now);
      content = now;
    }
  }

  private static Named named(EntryInfo entry) {
    return new Named(LinkWriter.description(entry), entry.file().path(), Optional.of(entry));
  }

  private Matches entries(NameMatch match) {
    Map<FileOutline, List<Known>> kept = new IdentityHashMap<>();
    Best<EntryInfo> best = new Best<>();
    for (FileOutline file : content.listedFiles()) {
      List<Known> known = entries.get(file);
      if (known == null) {
        known = known(file);
      }
      kept.put(file, known);
      for (Known one : known) {
        best.add(one.entry(), match.rank(one.name()));
      }
      compared += known.size();
    }
    // Those of files that have changed or are gone are not kept.
    entries = kept;
    return new Matches(
        best.first().stream().map(WorkspaceNames::named).toList(), best.more(), best.isClose());
  }

  private List<Known> known(FileOutline file) {
    List<Known> known = new ArrayList<>();
    for (EntryInfo entry : file.entries()) {
      if (!entry.hidden()) {
        String name = NameMatch.plain(LinkWriter.description(entry));
        if (!name.isEmpty()) {
          known.add(new Known(entry, name));
        }
      }
    }
    made += known.size();
    return List.copyOf(known);
  }

  private static List<KnownFile> files(WorkspaceContent content) {
    List<KnownFile> files = new ArrayList<>();
    for (Path path : content.files().keySet()) {
      Optional<FileOutline> outline = content.outline(path);
      if (content.isArchive(path) || outline.filter(WorkspaceNames::isArchived).isPresent()) {
        continue;
      }
      String name = path.getFileName().toString();
      Optional<String> title =
          outline.flatMap(file -> file.file().settings().title()).filter(text -> !text.isBlank());
      files.add(
          new KnownFile(
              new Named(title.orElse(name), path, Optional.empty()),
              Stream.concat(title.stream(), Stream.of(name)).map(NameMatch::plain).toList()));
    }
    return files;
  }

  /** Whether {@code #+FILETAGS:} archives the whole file. */
  private static boolean isArchived(FileOutline file) {
    return file.file().settings().tags().fileTags().contains(EntryInfo.ARCHIVE_TAG);
  }

  /** What was done since it was made. */
  public synchronized Work work() {
    return new Work(made, compared);
  }

  /** The first ones of each rank, and how many there are. */
  private static final class Best<T> {
    private final List<List<T>> ranks =
        Stream.generate(() -> (List<T>) new ArrayList<T>()).limit(NameMatch.RANKS).toList();
    private int count;

    void add(T one, int rank) {
      if (rank != NameMatch.NONE) {
        count++;
        List<T> same = ranks.get(rank);
        if (same.size() < LIMIT) {
          same.add(one);
        }
      }
    }

    List<T> first() {
      return ranks.stream().flatMap(List::stream).limit(LIMIT).toList();
    }

    boolean isClose() {
      return ranks.subList(0, NameMatch.LOOSE).stream().anyMatch(same -> !same.isEmpty());
    }

    int more() {
      return Math.max(0, count - LIMIT);
    }
  }

  /** Describes the size only: names come from the files (plan/TESTING.md §7). */
  @Override
  public synchronized String toString() {
    return "WorkspaceNames[files=" + files.size() + "]";
  }
}
