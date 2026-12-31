package orgami.app.write;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.InstantSource;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.TreeMap;
import java.util.function.Consumer;
import orgami.app.testing.HeadlessFx;
import orgami.engine.index.FileOutline;
import orgami.engine.operations.RestoreEntry;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Document;
import orgami.store.FaultyDrive;
import orgami.store.FileSnapshot;
import orgami.store.OpenCases;
import orgami.store.OrgText;
import orgami.store.StartUp;
import orgami.store.Workspace;
import orgami.store.WorkspaceSnapshot;
import orgami.store.WriteCoordinator;
import orgami.store.WritePolicy;
import orgami.store.WriteRequest;

/**
 * A {@link Writer} on a {@link FaultyDrive}. The test thread is that of the session, which follows
 * the files as that of the application does: a write at once, the rest when it is told to look.
 */
final class WriterDesk {
  static final Clock CLOCK = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
  static final Path HOME = Path.of("/home").toAbsolutePath();

  /** What the listeners of a writer were told; each is told on the JavaFX Application Thread. */
  final List<Outcome> told = new ArrayList<>();

  final List<PairOutcome.HalfMade> halfUndone = new ArrayList<>();
  final List<PartsOutcome.PartlyMade> partlyUndone = new ArrayList<>();

  final FaultyDrive drive;
  final Writer writer;
  final StartUp found;
  private final Preferences preferences = Preferences.DEFAULTS;
  private final Queue<Runnable> work = new ArrayDeque<>();
  private final Workspace workspace;
  private WorkspaceSnapshot shown;
  private WriteCoordinator coordinator;
  private OpenCases open = new OpenCases(List.of(), List.of());

  WriterDesk(FaultyDrive drive) {
    this.drive = drive;
    workspace = drive.workspace(new SettingsReader(preferences)::syntax);
    workspace.addListener(news -> shown = news);
    workspace.refresh().join();
    writer =
        new Writer(
            new Writer.Host() {
              @Override
              public void post(Runnable task) {
                work.add(task);
              }

              @Override
              public void catchUp() {
                shown = workspace.current();
              }

              @Override
              public Optional<FileSnapshot> current(Path file) {
                return workspace.current().file(file);
              }

              @Override
              public void rescan() {
                work.add(workspace::refresh);
              }
            },
            InstantSource.system());
    HeadlessFx.run(() -> {
      writer.setOnOutcome((outcome, _) -> told.add(outcome));
      writer.setOnHalfUndone((_, half) -> halfUndone.add(half));
      writer.setOnPartlyUndone(partlyUndone::add);
    });
    found = open();
  }

  /**
   * Says that the user has looked at the pair that is half done, if the page could be told of it.
   */
  void settleHalfPair() {
    open.halfPairs().forEach(half -> coordinator.settle(half.pair()).join());
  }

  private StartUp open() {
    coordinator = drive.coordinator(workspace, WritePolicy.ALWAYS);
    writer.prepare(preferences, new OperationRequests(preferences, CLOCK), Optional.empty());
    coordinator.setOnOpenCases(cases -> open = cases);
    writer.open(coordinator);
    return coordinator.started().join();
  }

  /** Opens the same folder again, as other preferences do: what can be undone stays. */
  StartUp openAgain() {
    writer.close();
    coordinator.shutDown().join();
    return open();
  }

  /** Does something before all that is already waiting on the thread of the session. */
  void next(Runnable task) {
    List<Runnable> waiting = new ArrayList<>(work);
    work.clear();
    work.add(task);
    work.addAll(waiting);
  }

  /** Asks for something and returns the answer, once nothing is left to do. */
  <T> T ask(Consumer<Consumer<T>> question) {
    List<T> answers = new ArrayList<>();
    question.accept(answers::add);
    settle();
    if (answers.size() != 1) {
      throw new AssertionError(answers.size() + " answers");
    }
    return answers.getFirst();
  }

  /** Goes on until there is nothing left to do, and every listener was told. */
  void settle() {
    do {
      while (!work.isEmpty()) {
        work.remove().run();
      }
      HeadlessFx.run(() -> {});
    } while (!work.isEmpty());
  }

  void undo() {
    writer.undo();
    settle();
  }

  void redo() {
    writer.redo();
    settle();
  }

  boolean canUndo() {
    return HeadlessFx.call(() -> writer.undoableProperty().get().isPresent());
  }

  boolean canRedo() {
    return HeadlessFx.call(() -> writer.redoableProperty().get().isPresent());
  }

  /** Looks at the files again, as the application does by itself from time to time. */
  void look() {
    workspace.refresh().join();
  }

  /** Returns a file as the window shows it. */
  FileSnapshot current(Path file) {
    return shown.file(file).orElseThrow();
  }

  /** What the window shows of the files. */
  Map<String, String> shown() {
    Map<String, String> texts = new TreeMap<>();
    shown
        .files()
        .forEach((path, file) ->
            texts.put(
                path.getFileName().toString(),
                file.content() instanceof OrgText text ? text.document().text() : "unreadable"));
    return texts;
  }

  /** Returns entries as the window shows them, by their titles. */
  List<SelectedEntry> entries(String... titles) {
    List<SelectedEntry> entries = new ArrayList<>();
    for (String title : titles) {
      entries.add(
          shown.files().values().stream()
              .filter(file -> file.content() instanceof OrgText)
              .flatMap(file -> outline(file).entries().stream())
              .filter(entry -> entry.title().equals(title))
              .findFirst()
              .map(SelectedEntry::new)
              .orElseThrow());
    }
    return entries;
  }

  /** Makes the request that brings an entry of a version of a file back. */
  WriteRequest restoring(String name, String version, int entry) {
    Path file = FaultyDrive.ORG.resolve(name);
    Document now = ((OrgText) current(file).content()).document();
    Document then = new SettingsReader(preferences).read(file, SourceText.of(version)).document();
    return new OperationRequests(preferences, CLOCK)
        .onFile(new RestoreEntry(then, entry, now), file);
  }

  private FileOutline outline(FileSnapshot file) {
    Document document = ((OrgText) file.content()).document();
    return FileOutline.of(
        new OrgFile(file.path(), document, new SettingsReader(preferences).settings(document)));
  }
}
