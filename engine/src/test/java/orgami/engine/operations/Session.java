package orgami.engine.operations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Stream;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.tree.Document;
import orgami.store.EntryRef;
import orgami.store.Retention;
import orgami.store.UndoToken;
import orgami.store.Workspace;
import orgami.store.WorkspaceSettings;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/** A session of the application on real files, in a home directory of its own. */
final class Session implements AutoCloseable {
  private static final LocalDateTime NOW = LocalDateTime.of(2024, 2, 29, 14, 5);

  final Path home;
  final Path application;

  /** Where the Org files are. */
  final Path org;

  /** The file of a session that has one. */
  final Path file;

  final Preferences preferences;
  final WriteCoordinator coordinator;

  /**
   * @param place a directory that is created if it is missing
   * @param files texts by name, which may have a directory
   */
  Session(Path place, Preferences preferences, Map<String, String> files, WritePolicy policy) {
    this.home = place.resolve("home");
    this.application = place.resolve("application");
    this.org = CaseFiles.directory(home);
    this.file = org.resolve(OperationCase.INPUT);
    this.preferences = preferences;
    files.forEach((name, text) -> write(org.resolve(name), text));
    Workspace workspace =
        Workspace.open(
            new WorkspaceSettings(
                List.of(org),
                List.of("**/*.org"),
                List.of(),
                List.of("**/*.org_archive", "**/*.org_done"),
                1 << 20),
            new SettingsReader(preferences)::syntax,
            Runnable::run);
    this.coordinator =
        WriteCoordinator.open(
            workspace, application, new Retention(30, 200), policy, Runnable::run);
    assertEquals(Optional.empty(), coordinator.started().join().obstacle());
  }

  static Session of(Path place, Preferences preferences, String text) {
    return new Session(place, preferences, Map.of(OperationCase.INPUT, text), WritePolicy.ALWAYS);
  }

  OperationRequests requests(LocalDateTime now) {
    return new OperationRequests(
        preferences, Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
  }

  OrgFile displayed() {
    return displayed(file);
  }

  OrgFile displayed(Path one) {
    return Harness.file(preferences, one, read(one));
  }

  WriteRequest request(Operation operation, int entry, LocalDateTime now) {
    return request(FileChange.onEntry(OperationCase.INPUT, entry, operation), now);
  }

  /** Makes the request that the application would, from what the files hold now. */
  WriteRequest request(FileChange change, LocalDateTime now) {
    Path path = org.resolve(change.file());
    if (!Files.exists(path)) {
      return requests(now).creating(change.operation(), path);
    }
    return change.entry() < 0
        ? requests(now).onFile(change.operation(), path)
        : requests(now)
            .onEntry(change.operation(), path, reference(change, displayed(path).document()));
  }

  /** An entry cannot be designated by the identifier that the change gives or takes away. */
  private static EntryRef reference(FileChange change, Document document) {
    boolean identifier =
        switch (change.operation()) {
          case EnsureId _ -> true;
          case SetProperty set -> set.key().equalsIgnoreCase(Identifiers.KEY);
          case DeleteProperty delete -> delete.key().equalsIgnoreCase(Identifiers.KEY);
          case InsertHeading heading -> heading.place() instanceof InsertHeading.Place.Below;
          default -> false;
        };
    return identifier
        ? EntryRef.captureByContent(document, change.entry())
        : EntryRef.capture(document, change.entry());
  }

  WriteResult write(Operation operation, int entry) {
    return coordinator.submit(request(operation, entry, NOW)).join();
  }

  UndoToken written(Operation operation, int entry) {
    WriteResult result = write(operation, entry);
    return assertInstanceOf(WriteResult.Written.class, result, result::toString).undo();
  }

  @Override
  public void close() {
    coordinator.shutDown().join();
  }

  private static void write(Path file, String text) {
    try {
      Files.createDirectories(file.getParent());
      Files.writeString(file, text);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Every file under a directory, with its bytes. */
  static Map<String, String> tree(Path directory) {
    Map<String, String> files = new TreeMap<>();
    try (Stream<Path> found = Files.walk(directory)) {
      for (Path one : found.toList()) {
        files.put(
            one.toString(),
            Files.isDirectory(one)
                ? ""
                : new String(Files.readAllBytes(one), StandardCharsets.ISO_8859_1));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return files;
  }
}
