package orgami.engine.operations;

import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.settings.OrgFile;

/**
 * What archiving an entry is (plan/FIDELITY.md, F14): two changes of two files, or one change. It
 * depends on the location, which the entry, its file or the preferences give, so it is asked for
 * the entry as displayed.
 *
 * <p>Two files, in this order:
 *
 * <pre>{@code
 * Operation add = files.add(exists);
 * coordinator.submitPair(
 *     exists ? requests.onFile(add, files.archive()) : requests.creating(add, files.archive()),
 *     requests.onEntry(files.remove(), source, ref));
 * }</pre>
 *
 * <p>If the entry changes between the display and the write, the second change refuses and neither
 * is made. Reads no file: whether the archive exists is for the caller to know.
 */
public sealed interface Archiving {
  /** Returns what archiving an entry of a file is, as Org does it by default. */
  static Archiving of(OrgFile file, int entry, Path home) {
    return of(file, entry, home, ArchiveRules.DEFAULTS);
  }

  /**
   * @param file as displayed, with its absolute path
   * @param entry its place in {@code Document.allEntries}
   * @param home the home directory of the user, which locations and properties call {@code ~}
   */
  static Archiving of(OrgFile file, int entry, Path home, ArchiveRules rules) {
    Optional<ArchiveLocation> location = ArchiveLocation.of(file, entry, home);
    if (location.isEmpty()) {
      return new Impossible(
          new Outcome.Refused(
              Refusal.ARCHIVE_LOCATION_INVALID,
              file.document().allEntries().get(entry).span().start()));
    }
    return location.get().isIn(file.path())
        ? new InOneFile(new ArchiveInFile(home, rules))
        : new InTwoFiles(
            location.get().file(), ArchivedEntry.of(file, entry, home), location.get(), rules);
  }

  /** The location is the file itself: one operation, on the entry. */
  record InOneFile(Operation operation) implements Archiving {
    public InOneFile {
      Objects.requireNonNull(operation);
    }
  }

  /** The location cannot be used. */
  record Impossible(Outcome.Refused reason) implements Archiving {
    public Impossible {
      Objects.requireNonNull(reason);
    }
  }

  /** The location is another file. */
  final class InTwoFiles implements Archiving {
    private final Path archive;
    private final ArchivedEntry entry;
    private final ArchiveLocation location;
    private final ArchiveRules rules;

    private InTwoFiles(
        Path archive, ArchivedEntry entry, ArchiveLocation location, ArchiveRules rules) {
      this.archive = archive;
      this.entry = entry;
      this.location = location;
      this.rules = rules;
    }

    /** Returns the absolute path of the file that receives the entry. */
    public Path archive() {
      return archive;
    }

    /** Returns the change of the archive, which comes first. */
    public Operation add(boolean exists) {
      return new AddToArchive(entry, location, rules, !exists);
    }

    /** Returns the change of the file of the entry, on the entry. */
    public Operation remove() {
      return new RemoveArchived(entry.original());
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "InTwoFiles[" + entry + "]";
    }
  }
}
