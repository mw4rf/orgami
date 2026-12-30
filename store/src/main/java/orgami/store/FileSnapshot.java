package orgami.store;

import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A file as it was at one moment. Immutable; a new snapshot replaces it when the file changes.
 *
 * <p>For display and search. A write never starts from it: the file is read again (SAFETY S6).
 */
public final class FileSnapshot {
  private final Path path;
  private final Optional<Path> realPath;
  private final Optional<FileStat> stat;
  private final FileContent content;
  private final List<ReadOnlyReason> readOnlyReasons;

  /**
   * @param stat what the file system said of the real file around the reading; empty if the content
   *     could not be read, so that every comparison with the file finds a difference
   * @param circumstances reasons to be read-only that do not come from the content
   */
  FileSnapshot(
      Path path,
      Optional<Path> realPath,
      Optional<FileStat> stat,
      FileContent content,
      List<ReadOnlyReason> circumstances) {
    this.path = path;
    this.realPath = realPath;
    this.stat = stat;
    this.content = content;
    Set<ReadOnlyReason> reasons = new LinkedHashSet<>();
    content.readOnlyReason().ifPresent(reasons::add);
    reasons.addAll(circumstances);
    this.readOnlyReasons = List.copyOf(reasons);
  }

  /** The absolute path under a configured root, where links may stand. */
  public Path path() {
    return path;
  }

  /** The file itself, links resolved; empty if they could not be. */
  public Optional<Path> realPath() {
    return realPath;
  }

  Optional<FileStat> stat() {
    return stat;
  }

  public FileContent content() {
    return content;
  }

  /** Every reason not to write the file; empty if it may be written. */
  public List<ReadOnlyReason> readOnlyReasons() {
    return readOnlyReasons;
  }

  /** The content if operations may change the file, nothing if it is read-only. */
  public Optional<OrgText> writable() {
    return readOnlyReasons.isEmpty() && content instanceof OrgText text
        ? Optional.of(text)
        : Optional.empty();
  }

  /** Tells whether two snapshots differ by the {@link #stat} at most. */
  boolean showsSameAs(FileSnapshot other) {
    return FileNames.same(path, other.path)
        && realPath.map(Path::toString).equals(other.realPath.map(Path::toString))
        && content.equals(other.content)
        && readOnlyReasons.equals(other.readOnlyReasons);
  }

  /** Describes the file without its content. */
  @Override
  public String toString() {
    return "FileSnapshot[" + path + ", " + content + ", " + readOnlyReasons + "]";
  }
}
