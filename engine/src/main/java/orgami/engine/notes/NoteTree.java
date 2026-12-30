package orgami.engine.notes;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import orgami.engine.index.PlainText;

/**
 * The notes of a workspace in their folders. Immutable. Every note is there once: under the length
 * of time that its name says it is for, else in the folder that it is in.
 *
 * @param periods the notes of days, weeks, months and years, by length; a length without notes is
 *     left out
 * @param tops the folders of notes that are there. One that is in another is only a folder of it
 */
public record NoteTree(Map<Length, List<Note>> periods, List<Folder> tops) {
  /** How long the time is that a note is for. */
  public enum Length {
    DAY,
    WEEK,
    MONTH,
    YEAR
  }

  /**
   * A folder. Those in it are in the order of their names, without regard to letter case and
   * accents; the notes are in the order that they were given in.
   *
   * @param count how many notes are in it, at any depth
   */
  public record Folder(Path path, List<Folder> folders, List<Note> notes, int count) {
    public Folder {
      folders = List.copyOf(folders);
      notes = List.copyOf(notes);
    }

    /** Describes the sizes only: names come from the files (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Folder[folders=" + folders.size() + ", count=" + count + "]";
    }
  }

  private static final Comparator<Path> BY_NAME =
      Comparator.comparing((Path path) -> PlainText.of(name(path)))
          .thenComparing(NoteTree::name)
          .thenComparing(Path::toString);

  public NoteTree {
    Map<Length, List<Note>> copy = new EnumMap<>(Length.class);
    periods.forEach((length, notes) -> copy.put(length, List.copyOf(notes)));
    periods = copy;
    tops = List.copyOf(tops);
  }

  private static String name(Path path) {
    return Objects.toString(path.getFileName(), path.toString());
  }

  /**
   * Puts notes in their folders.
   *
   * @param notes each in one of the folders of notes, unless it is for a length of time
   * @param noteFolders the folders of notes, whether they exist or not
   * @param existing folders that are there, with or without notes; those elsewhere do not matter
   * @param length for how long a time a file is, by its name
   */
  static NoteTree of(
      List<Note> notes,
      Collection<Path> noteFolders,
      Collection<Path> existing,
      Function<Path, Optional<Length>> length) {
    List<Path> tops =
        noteFolders.stream()
            .distinct()
            .filter(one ->
                noteFolders.stream()
                    .noneMatch(other -> !other.equals(one) && one.startsWith(other)))
            .toList();
    Map<Length, List<Note>> periods = new EnumMap<>(Length.class);
    Builder builder = new Builder(tops);
    existing.forEach(builder::add);
    for (Note note : notes) {
      Path folder = note.file().getParent();
      builder.add(folder);
      Optional<Length> of = length.apply(note.file());
      if (of.isPresent()) {
        periods.computeIfAbsent(of.get(), _ -> new ArrayList<>()).add(note);
        builder.timed.add(folder);
      } else {
        builder.notes.computeIfAbsent(folder, _ -> new ArrayList<>()).add(note);
      }
    }
    return new NoteTree(
        periods, tops.stream().flatMap(top -> builder.folder(top).stream()).toList());
  }

  /** What is in each folder, before the folders are made from the inside. */
  private static final class Builder {
    private final List<Path> tops;
    private final Set<Path> known = new HashSet<>();
    private final Map<Path, Set<Path>> inside = new HashMap<>();
    private final Map<Path, List<Note>> notes = new HashMap<>();

    /** The folders that a note of a length of time is in. */
    private final Set<Path> timed = new HashSet<>();

    Builder(List<Path> tops) {
      this.tops = tops;
    }

    /** Adds a folder with those above it, if it is in a folder of notes. */
    void add(Path folder) {
      tops.stream()
          .filter(folder::startsWith)
          .findFirst()
          .ifPresent(top -> {
            for (Path at = folder; known.add(at) && !at.equals(top); at = at.getParent()) {
              inside.computeIfAbsent(at.getParent(), _ -> new HashSet<>()).add(at);
            }
          });
    }

    /**
     * Returns nothing for a folder that is not there, and for one whose only notes are for a length
     * of time: they are listed elsewhere, and it would seem to be empty.
     */
    Optional<Folder> folder(Path path) {
      if (!known.contains(path)) {
        return Optional.empty();
      }
      List<Folder> folders =
          inside.getOrDefault(path, Set.of()).stream()
              .sorted(BY_NAME)
              .flatMap(one -> folder(one).stream())
              .toList();
      List<Note> own = notes.getOrDefault(path, List.of());
      int count = own.size() + folders.stream().mapToInt(Folder::count).sum();
      return count == 0 && isTimed(path)
          ? Optional.empty()
          : Optional.of(new Folder(path, folders, own, count));
    }

    private boolean isTimed(Path folder) {
      return timed.stream().anyMatch(one -> one.startsWith(folder));
    }
  }
}
