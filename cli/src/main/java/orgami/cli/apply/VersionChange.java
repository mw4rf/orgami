package orgami.cli.apply;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import orgami.engine.operations.Outcome;
import orgami.store.Fingerprint;
import orgami.store.Operation;
import orgami.store.VersionRequests;
import orgami.store.WriteRequest;

/**
 * The operations that give a whole file the content of a version, which the store makes itself and
 * the engine does not know. The version is in a file of the user.
 */
final class VersionChange implements Watch {
  private static final String VERSION = "--version-file";

  /** What can be asked for. */
  enum Kind {
    RESTORE_VERSION(
        "restore-version",
        "FILE " + VERSION + " FILE; the whole file takes that content, byte for byte"),
    RESTORE_FILE(
        "restore-file",
        "FILE " + VERSION + " FILE; a file that is not there is made with that content");

    private final String word;
    private final String usage;

    Kind(String word, String usage) {
      this.word = word;
      this.usage = usage;
    }

    String word() {
      return word;
    }

    String usage() {
      return usage;
    }

    static Optional<Kind> of(String word) {
      return Arrays.stream(values()).filter(kind -> kind.word.equals(word)).findFirst();
    }
  }

  private final WriteRequest request;
  private Optional<Watched.Answer> last = Optional.empty();

  private VersionChange(WriteRequest request) {
    this.request =
        new WriteRequest(
            request.name(),
            request.file(),
            request.target(),
            base -> watched(request.operation(), base),
            request.overridesPolicy());
  }

  /** Reads the arguments of an operation. */
  static VersionChange read(Kind kind, Arguments arguments, OrgDirectory files) {
    String reference = arguments.word("a file");
    byte[] version = arguments.requiredBytes(VERSION);
    return new VersionChange(
        switch (kind) {
          case RESTORE_VERSION -> {
            Path file = files.file(reference).path();
            // A reference to a file is given only for one that was read.
            Fingerprint compared =
                files
                    .workspace()
                    .current()
                    .file(file)
                    .flatMap(shown -> shown.content().fingerprint())
                    .orElseThrow();
            yield VersionRequests.wholeFile(file, version, compared);
          }
          case RESTORE_FILE -> VersionRequests.deletedFile(files.path(reference), version);
        });
  }

  WriteRequest request() {
    return request;
  }

  @Override
  public Optional<Watched.Answer> last() {
    return last;
  }

  private Operation.Outcome watched(Operation operation, Operation.Base base) {
    Operation.Outcome outcome = operation.plan(base);
    last =
        outcome instanceof Operation.Outcome.Change(var plan)
            ? Optional.of(new Watched.Answer(base.text().source(), new Outcome.Planned(plan)))
            : Optional.empty();
    return outcome;
  }
}
