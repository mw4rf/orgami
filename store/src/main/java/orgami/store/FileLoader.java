package orgami.store;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import orgami.orgcore.parser.OrgParser;
import orgami.store.ReadOnlyReason.Archive;
import orgami.store.ReadOnlyReason.NoFingerprint;
import orgami.store.ReadOnlyReason.OutsideRoots;
import orgami.store.ReadOnlyReason.TooLarge;
import orgami.store.ReadOnlyReason.WriteProtected;

/**
 * Reads one file into a {@link FileSnapshot}, with every read-only condition of plan/SAFETY.md §9.
 * Holds no state: may be used by several threads.
 */
final class FileLoader {
  /** The result of {@link #load}. */
  sealed interface LoadResult {
    /** The bytes and the description in the snapshot belong together. */
    record Loaded(FileSnapshot snapshot) implements LoadResult {}

    /** No regular file has this name. */
    record Missing() implements LoadResult {}

    /** The file changed during each attempt to read it: try again later. */
    record Unstable() implements LoadResult {}
  }

  static final int ATTEMPTS = 5;

  /**
   * A file up to this size is read and shown even if it is larger than the configured limit. Beyond
   * both, it is not read: it could exhaust the memory.
   */
  static final long ALWAYS_READ = 64L << 20;

  /** About the longest array the platform can allocate. */
  private static final long NEVER_READ = Integer.MAX_VALUE - 8L;

  private final FileOps ops;
  private final WorkspaceSettings settings;
  private final PathPatterns archives;
  private final SyntaxResolver resolver;
  private final OrgText.Parser parser;

  FileLoader(FileOps ops, WorkspaceSettings settings, SyntaxResolver resolver) {
    this(ops, settings, resolver, OrgParser::parse);
  }

  FileLoader(
      FileOps ops, WorkspaceSettings settings, SyntaxResolver resolver, OrgText.Parser parser) {
    this.ops = ops;
    this.settings = settings;
    this.archives = new PathPatterns(settings.archives());
    this.resolver = resolver;
    this.parser = parser;
  }

  /**
   * Loads a file.
   *
   * @param path absolute, under a configured root
   * @param known an earlier snapshot whose content is taken over, without parsing, if the bytes are
   *     still the same; empty to parse in any case
   */
  LoadResult load(Path path, Optional<FileSnapshot> known) {
    for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
      try {
        Path real = ops.realPath(path);
        FileStat before = ops.stat(real);
        if (before.type() != FileStat.Type.FILE) {
          return new LoadResult.Missing();
        }
        if (before.size() > readLimit()) {
          UnreadContent unread =
              new UnreadContent(new TooLarge(before.size(), settings.maxFileSize()));
          return loaded(path, real, before, unread);
        }
        byte[] bytes = ops.read(real);
        // Links are resolved again: another file may have taken the place of the one read.
        if (bytes.length == before.size() && before.equals(ops.stat(ops.realPath(path)))) {
          return loaded(path, real, before, content(path, bytes, known));
        }
      } catch (FileOpsException e) {
        return e.kind() == FileOpsException.Kind.NOT_FOUND
            ? new LoadResult.Missing()
            : new LoadResult.Loaded(unreadable(path, e.getMessage()));
      }
    }
    return new LoadResult.Unstable();
  }

  /** The snapshot of a file that exists and could not be read. */
  FileSnapshot unreadable(Path path, String problem) {
    return new FileSnapshot(
        path,
        Optional.empty(),
        Optional.empty(),
        new UnreadContent(new NoFingerprint(problem)),
        isArchive(path, settings.roots()) ? List.of(new Archive()) : List.of());
  }

  private long readLimit() {
    return Math.min(Math.max(settings.maxFileSize(), ALWAYS_READ), NEVER_READ);
  }

  private FileContent content(Path path, byte[] bytes, Optional<FileSnapshot> known) {
    Fingerprint fingerprint = Fingerprint.of(bytes);
    return known
        .map(FileSnapshot::content)
        .filter(content -> content.fingerprint().equals(Optional.of(fingerprint)))
        .orElseGet(() -> OrgText.read(path, bytes, fingerprint, resolver, parser));
  }

  private LoadResult.Loaded loaded(Path path, Path real, FileStat stat, FileContent content) {
    List<ReadOnlyReason> circumstances = new ArrayList<>();
    if (stat.size() > settings.maxFileSize()) {
      circumstances.add(new TooLarge(stat.size(), settings.maxFileSize()));
    }
    circumstances.addAll(reasonsOfPlace(path, real));
    // A write renames a new file over the old one, which needs the right to change the directory.
    if (!ops.isWritable(real) || !ops.isWritable(real.getParent())) {
      circumstances.add(new WriteProtected());
    }
    return new LoadResult.Loaded(
        new FileSnapshot(path, Optional.of(real), Optional.of(stat), content, circumstances));
  }

  /**
   * The reasons not to create a file there.
   *
   * @param real the path with the links of its directory resolved
   */
  List<ReadOnlyReason> reasonsNotToCreate(Path path, Path real) {
    List<ReadOnlyReason> reasons = new ArrayList<>(reasonsOfPlace(path, real));
    if (!ops.isWritable(real.getParent())) {
      reasons.add(new WriteProtected());
    }
    return reasons;
  }

  private List<ReadOnlyReason> reasonsOfPlace(Path path, Path real) {
    List<ReadOnlyReason> reasons = new ArrayList<>();
    List<Path> realRoots = realRoots();
    if (realRoots.stream().noneMatch(real::startsWith)) {
      reasons.add(new OutsideRoots(real));
    }
    // By its own name too: a link must not make an archive look like an ordinary file.
    if (isArchive(path, settings.roots()) || isArchive(real, realRoots)) {
      reasons.add(new Archive());
    }
    return reasons;
  }

  /** What would be made of these bytes if the file held them. */
  FileContent read(Path path, byte[] bytes) {
    return OrgText.read(path, bytes, Fingerprint.of(bytes), resolver, parser);
  }

  private List<Path> realRoots() {
    List<Path> found = new ArrayList<>();
    for (Path root : settings.roots()) {
      try {
        found.add(ops.realPath(root));
      } catch (FileOpsException e) {
        // Nothing is inside a root that cannot be resolved.
      }
    }
    return found;
  }

  /** Tells whether a file of this path is an archive, if there is one. */
  boolean isArchive(Path file) {
    return isArchive(file, settings.roots());
  }

  private boolean isArchive(Path file, List<Path> roots) {
    return roots.stream()
        .anyMatch(root -> file.startsWith(root) && archives.match(root.relativize(file)));
  }
}
