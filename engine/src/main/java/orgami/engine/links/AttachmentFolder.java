package orgami.engine.links;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;

/**
 * Finds what an {@code attachment:} link means, as {@code org-attach-expand} does (oracle {@code
 * attachments/folders}). Immutable and pure: what is on the disk is asked of its caller.
 *
 * <p>Org also looks in the folder of the file that a symbolic link leads to; this does not.
 */
public final class AttachmentFolder {
  /** Where Org looks too, if the preferences have another folder. */
  private static final String STANDARD = "data";

  private final String directory;
  private final Path home;
  private final Predicate<Path> isFolder;

  /**
   * What an entry, or the part of a file before the first one, says of its attachments. The values
   * are inherited if the preferences say so, as those of any property.
   *
   * @param folders the values of {@code DIR} and {@code ATTACH_DIR}, of which the first counts
   * @param identifier the value of {@code ID}
   */
  public record Holder(Optional<String> folders, Optional<String> identifier) {
    public Holder {
      Objects.requireNonNull(folders);
      Objects.requireNonNull(identifier);
    }

    public static Holder of(EntryInfo entry) {
      return of(name -> entry.property(name).map(PropertyValue::text));
    }

    /** That of what is before the first headline. */
    public static Holder of(FileOutline outline) {
      return of(name ->
          outline.file().settings().isInherited(name)
              ? outline.inheritedProperty(name)
              : outline.property(name));
    }

    private static Holder of(Function<String, Optional<String>> property) {
      // The second name is the one that Org had before.
      return new Holder(
          property.apply("DIR").or(() -> property.apply("ATTACH_DIR")), property.apply("ID"));
    }

    /** Without the values: file content never reaches a log (plan/TESTING.md §7). */
    @Override
    public String toString() {
      return "Holder[" + folders.isPresent() + ", " + identifier.isPresent() + "]";
    }
  }

  /**
   * @param directory the preference {@code attach.directory}
   * @param home what {@code ~} stands for
   * @param isFolder whether there is a folder at a path
   */
  public AttachmentFolder(String directory, Path home, Predicate<Path> isFolder) {
    this.directory = Objects.requireNonNull(directory);
    this.home = Objects.requireNonNull(home);
    this.isFolder = Objects.requireNonNull(isFolder);
  }

  /**
   * Returns the file that a link means. Without a folder for the attachments, it is looked for
   * beside the file that has the link.
   *
   * @param from the file that has the link
   * @param path as the link gives it
   * @return nothing if the system has no such path
   */
  public Optional<Path> file(Path from, Holder holder, String path) {
    return folder(from, holder)
        .or(() -> Optional.of(from.toAbsolutePath().normalize().getParent()))
        .flatMap(folder -> expand(folder, path, home));
  }

  /** Returns the folder of the attachments, if there is one. */
  public Optional<Path> folder(Path from, Holder holder) {
    Path beside = from.toAbsolutePath().normalize().getParent();
    if (holder.folders().isPresent()) {
      // One that is not there does not make Org look for that of the identifier.
      return expand(beside, holder.folders().get(), home).filter(isFolder);
    }
    if (holder.identifier().isEmpty()) {
      return Optional.empty();
    }
    List<Path> bases = new ArrayList<>();
    expand(beside, directory, home).ifPresent(bases::add);
    expand(beside, STANDARD, home).filter(base -> !bases.contains(base)).ifPresent(bases::add);
    return names(holder.identifier().get()).stream()
        .flatMap(name -> bases.stream().flatMap(base -> expand(base, name, home).stream()))
        .filter(isFolder)
        .findFirst();
  }

  /** The names that a folder may have, as {@code org-attach-id-to-path-function-list} has them. */
  private static List<String> names(String identifier) {
    int length = identifier.codePointCount(0, identifier.length());
    List<String> names = new ArrayList<>();
    for (int start : new int[] {2, 6}) {
      if (length > start) {
        int cut = identifier.offsetByCodePoints(0, start);
        names.add(identifier.substring(0, cut) + "/" + identifier.substring(cut));
      }
    }
    if (length > 0) {
      int first = identifier.offsetByCodePoints(0, 1);
      names.add("__/" + identifier.substring(0, first) + "/" + identifier);
    }
    return names;
  }

  /**
   * Returns the file that the path of a {@code file:} link means.
   *
   * @param folder where a relative path starts
   * @return nothing if the system has no such path
   */
  public static Optional<Path> expand(Path folder, String path, Path home) {
    try {
      if (path.startsWith("~")) {
        // The home of another user is not known here.
        return path.equals("~") || path.startsWith("~/")
            ? Optional.of(home.resolve(path.substring(Math.min(2, path.length()))).normalize())
            : Optional.empty();
      }
      return Optional.of(folder.resolve(path).normalize());
    } catch (InvalidPathException e) {
      return Optional.empty();
    }
  }
}
