package orgami.store;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import orgami.orgcore.text.Utf8;

/**
 * Where the application puts an Org file, or a folder with all that is in it, that the user wants
 * no longer (DEC-043): nothing here ever removes one, and no synchronisation carries it.
 *
 * <p>Layout: {@code trash/<number>/trashed.toml} says the path that the file had and the time, and
 * {@code trash/<number>/<name of the file>} is the file or the folder itself, under its own name so
 * that it can be found without the application. The first is flushed before the second comes. A
 * place without its file is that of one that was restored, or never came: it is not listed, and is
 * used again if the restoration is undone.
 */
final class Trash {
  private static final Pattern NUMBER = Pattern.compile("[0-9]{10}");
  private static final String RECORD = "trashed.toml";
  private static final Set<String> OF_NOBODY =
      Set.of(RECORD, ".DS_Store", "desktop.ini", "Thumbs.db");

  private final SafetyDirectory directory;
  private final FileOps ops;
  private final InstantSource clock;
  private final Path root;

  Trash(SafetyDirectory directory, InstantSource clock) {
    this.directory = directory;
    this.ops = directory.ops();
    this.clock = clock;
    this.root = directory.resolve("trash");
  }

  /** Tells whether a path is one of a file in the trash. */
  boolean holds(Path path) {
    return path.startsWith(root);
  }

  /**
   * Tells whether a path leads into the trash through links, or by other letters where the file
   * system takes them for the same. What is not there is looked for by the folder that is.
   */
  boolean holdsReally(Path path) throws FileOpsException {
    Optional<Path> real = realPath(root);
    if (real.isEmpty()) {
      return false;
    }
    for (Path at = path; at != null; at = at.getParent()) {
      Optional<Path> found = realPath(at);
      if (found.isPresent()) {
        return found.get().startsWith(real.get());
      }
    }
    return false;
  }

  private Optional<Path> realPath(Path path) throws FileOpsException {
    try {
      return Optional.of(ops.realPath(path));
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return Optional.empty();
      }
      throw e;
    }
  }

  /**
   * Tells whether a path is the one that {@link #reserve} has given for a file, by the record that
   * is beside it. Whether the file is there is not asked.
   */
  boolean isPlaceOf(Path path, Path file) throws FileOpsException {
    Path place = path.getParent();
    return place != null
        && root.equals(place.getParent())
        && NUMBER.matcher(place.getFileName().toString()).matches()
        && realPath(place).equals(realPath(root).map(real -> real.resolve(place.getFileName())))
        && about(place)
            .filter(one -> one.place().equals(path) && one.file().equals(file))
            .isPresent();
  }

  /**
   * Makes a place for a file or a folder.
   *
   * @param file its path in the workspace
   * @return where it is to go; nothing is there
   */
  Path reserve(Path file) throws FileOpsException {
    directory.ensure(root);
    List<Path> places = places();
    long last = places.isEmpty() ? 0 : Long.parseLong(places.getLast().getFileName().toString());
    Path place = root.resolve(String.format(Locale.ROOT, "%010d", last + 1));
    ops.createDirectory(place);
    Path about = place.resolve(RECORD);
    try {
      ops.create(about);
      ops.append(about, Utf8.encode(text(file, clock.instant())));
      ops.force(about);
      ops.forceDirectory(place);
      ops.forceDirectory(root);
    } catch (FileOpsException e) {
      release(about);
      throw e;
    }
    return place.resolve(file.getFileName().toString());
  }

  /** Takes a place away that no file has come to. If that fails, an empty place stays. */
  void release(Path reserved) {
    Path place = reserved.getParent();
    try {
      if (ops.list(place).stream().allMatch(path -> path.equals(place.resolve(RECORD)))) {
        if (!ops.list(place).isEmpty()) {
          ops.delete(place.resolve(RECORD));
        }
        ops.deleteDirectory(place);
      }
    } catch (FileOpsException e) {
      // It is not listed: only a file makes it one of the trash.
    }
  }

  /**
   * Lists the files and the folders, the last one put there first. No place keeps the others from
   * being seen.
   *
   * @param isOfWorkspace tells of a former path whether a file there is one of the workspace
   */
  TrashList.Found list(Predicate<Path> isOfWorkspace) throws FileOpsException {
    List<TrashedFile> found = new ArrayList<>();
    int unreadable = 0;
    for (Path place : places().reversed()) {
      Optional<TrashedFile> file = about(place).flatMap(one -> present(one, isOfWorkspace));
      if (file.isPresent()) {
        found.add(file.get());
      } else if (hasSomething(place)) {
        unreadable++;
      }
    }
    return new TrashList.Found(found, unreadable);
  }

  /** Whether there is more in a place than its record and what a system puts anywhere. */
  private boolean hasSomething(Path place) {
    try {
      return ops.list(place).stream()
          .anyMatch(path ->
              !TempFileName.matches(path) && !OF_NOBODY.contains(path.getFileName().toString()));
    } catch (FileOpsException e) {
      return true;
    }
  }

  /** The directory that the application keeps its files in, the trash among them. */
  Path application() {
    return root.getParent();
  }

  /** The directories of the files, in the order in which they were made. */
  List<Path> places() throws FileOpsException {
    try {
      return ops.list(root).stream()
          .filter(path -> NUMBER.matcher(path.getFileName().toString()).matches())
          .toList();
    } catch (FileOpsException e) {
      if (e.kind() == FileOpsException.Kind.NOT_FOUND) {
        return List.of();
      }
      throw e;
    }
  }

  private Optional<TrashedFile> present(TrashedFile one, Predicate<Path> isOfWorkspace) {
    try {
      return switch (ops.stat(one.place()).type()) {
        case FILE -> Optional.of(one);
        case DIRECTORY -> {
          List<Path> files = FolderTree.of(ops, one.place()).files();
          int known = (int) files.stream().map(one.file()::resolve).filter(isOfWorkspace).count();
          yield Optional.of(
              new TrashedFile(
                  one.place(),
                  one.file(),
                  one.time(),
                  Optional.of(new TrashedFile.Contents(known, files.size() - known))));
        }
        default -> Optional.empty();
      };
    } catch (FileOpsException e) {
      return Optional.empty();
    }
  }

  /** Reads the record of a place: nothing if it is missing, cannot be read or says nothing. */
  private Optional<TrashedFile> about(Path place) {
    byte[] content;
    try {
      content = ops.read(place.resolve(RECORD));
    } catch (FileOpsException e) {
      return Optional.empty();
    }
    if (!(Utf8.decode(content) instanceof Utf8.Decoded.Valid valid)) {
      return Optional.empty();
    }
    List<String> lines = valid.source().text().lines().toList();
    try {
      Path file = Path.of(CommandRecords.value(lines.get(1)));
      if (!file.isAbsolute() || file.getFileName() == null) {
        return Optional.empty();
      }
      Instant time = Instant.parse(CommandRecords.value(lines.get(2)));
      return Optional.of(new TrashedFile(place.resolve(file.getFileName().toString()), file, time));
    } catch (IndexOutOfBoundsException | IllegalArgumentException | DateTimeException e) {
      // A number that is none and a path that the system cannot have are illegal arguments.
      return Optional.empty();
    }
  }

  private static String text(Path file, Instant time) {
    return "version = 1\n"
        + "file = "
        + CommandRecords.quoted(file.toString())
        + "time = "
        + CommandRecords.quoted(time.toString());
  }
}
