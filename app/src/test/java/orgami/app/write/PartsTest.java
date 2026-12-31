package orgami.app.write;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import orgami.app.session.Session;
import orgami.app.testing.HeadlessFx;
import orgami.app.testing.TestWorkspace;
import orgami.app.write.StructureChanges.Order;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.RefileRules;
import orgami.engine.operations.ToggleArchiveTag;
import orgami.engine.preferences.Preferences;
import orgami.store.Refusal;
import orgami.store.WritePolicy;
import orgami.store.WriteResult;

/** Several writes that are one command, one step to undo, and the same bytes as one by one. */
@ExtendWith(HeadlessFx.class)
class PartsTest {
  @TempDir private Path directory;
  private TestWorkspace files;
  private Session session;
  private Writer writer;
  private final List<Outcome> told = new ArrayList<>();
  private final List<PartsOutcome.PartlyMade> partlyUndone = new ArrayList<>();

  @BeforeEach
  void prepare() {
    files = new TestWorkspace(directory);
    files.clock = Clock.fixed(Instant.parse("2024-02-29T14:05:00Z"), ZoneOffset.UTC);
  }

  @AfterEach
  void close() {
    files.close();
  }

  // --- Support ---------------------------------------------------------------

  private void open(String settings, Map<String, String> texts) {
    texts.forEach(files::write);
    files.preferences(
        "[workspace]\nroots = [" + TestWorkspace.quoted(files.root()) + "]\n" + settings);
    session = files.open();
    writer = session.writer();
    HeadlessFx.run(() -> {
      writer.setOnOutcome((outcome, _) -> told.add(outcome));
      writer.setOnPartlyUndone(partlyUndone::add);
    });
  }

  private static Map<String, String> three() {
    return new LinkedHashMap<>(
        Map.of("a.org", "* A1\n* A2\n", "b.org", "* B1\n* B2\n", "c.org", "* C1\n* C2\n"));
  }

  private Map<String, String> texts() {
    Map<String, String> all = new TreeMap<>();
    try (Stream<Path> paths = Files.list(files.root())) {
      paths.forEach(path -> all.put(path.getFileName().toString(), files.read(path)));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return all;
  }

  private List<EntryInfo> infos(String... titles) {
    return HeadlessFx.call(() ->
        Arrays.stream(titles)
            .map(title ->
                session.stateProperty().get().content().files().keySet().stream()
                    .flatMap(path -> session.stateProperty().get().content().outline(path).stream())
                    .flatMap(outline -> outline.entries().stream())
                    .filter(entry -> entry.title().replaceAll(" \\[.*", "").equals(title))
                    .findFirst()
                    .orElseThrow())
            .toList());
  }

  private List<SelectedEntry> entries(String... titles) {
    return StructureChanges.outermost(infos(titles));
  }

  private PartsOutcome submit(List<Part> parts, boolean overriding) {
    return ask(done -> writer.submitParts(parts, overriding, done));
  }

  private static <T> T ask(Consumer<Consumer<T>> question) {
    AtomicReference<T> answer = new AtomicReference<>();
    HeadlessFx.run(() -> question.accept(answer::set));
    HeadlessFx.waitUntil("answer", () -> answer.get() != null);
    return answer.get();
  }

  private boolean canUndo() {
    return HeadlessFx.call(() -> writer.undoableProperty().get().isPresent());
  }

  private boolean canRedo() {
    return HeadlessFx.call(() -> writer.redoableProperty().get().isPresent());
  }

  /** Once it is over, whatever became of it. */
  private void undo() {
    HeadlessFx.run(writer::undo);
    ask(done ->
        writer.alone(release -> {
          release.run();
          done.accept(true);
        }));
  }

  private void redo() {
    HeadlessFx.run(writer::redo);
    ask(done ->
        writer.alone(release -> {
          release.run();
          done.accept(true);
        }));
  }

  private void lock(String file, BooleanSupplier condition) {
    files.policy =
        _ ->
            (path, _) ->
                path.endsWith(file) && condition.getAsBoolean()
                    ? new WritePolicy.Answer.Refuse(new WritePolicy.Reason("test.locked", ""))
                    : new WritePolicy.Answer.Allow();
  }

  private String read(String name) {
    return files.read(files.root().resolve(name));
  }

  // --- One step --------------------------------------------------------------

  @Test
  void severalFilesAreOneStep() {
    Map<String, String> before = three();
    open("", before);
    PartsOutcome outcome = submit(StructureChanges.delete(entries("A1", "B1", "C2")), false);
    assertEquals(3, assertInstanceOf(PartsOutcome.Made.class, outcome).writes().size());
    Map<String, String> after = Map.of("a.org", "* A2\n", "b.org", "* B2\n", "c.org", "* C1\n");
    assertEquals(after, texts());
    assertEquals(3, told.size());
    // The state of the session has them already.
    assertEquals(3, infos("A2", "B2", "C1").size());
    undo();
    assertEquals(before, texts());
    assertFalse(canUndo());
    redo();
    assertEquals(after, texts());
    assertFalse(canRedo());
    undo();
    assertEquals(before, texts());
    assertEquals(List.of(), partlyUndone);
  }

  /** Two files go to a third one, which also moves an entry of its own. */
  @Test
  void movesFromSeveralFilesAreOneStep() {
    Map<String, String> before = three();
    open("", before);
    List<Part> parts =
        StructureChanges.refile(
            entries("A1", "A2", "B2", "C2"),
            StructureChanges.Destination.under(entries("C1").getFirst()),
            RefileRules.of(Preferences.DEFAULTS),
            new NoteInput.Unasked());
    assertInstanceOf(PartsOutcome.Made.class, submit(parts, false));
    Map<String, String> after =
        Map.of("a.org", "", "b.org", "* B1\n", "c.org", "* C1\n** A1\n** A2\n** B2\n** C2\n");
    assertEquals(after, texts());
    undo();
    assertEquals(before, texts());
    redo();
    assertEquals(after, texts());
    undo();
    assertEquals(before, texts());
    assertFalse(canUndo());
  }

  // --- What is refused -------------------------------------------------------

  @Test
  void nothingIsWrittenIfOneIsRefusedBeforehand() {
    lock("c.org", () -> true);
    open("", three());
    List<Part> parts = StructureChanges.delete(entries("A1", "B1", "C2"));
    PartsOutcome.NotMade refused =
        assertInstanceOf(PartsOutcome.NotMade.class, submit(parts, false));
    assertEquals(three(), texts());
    assertTrue(refused.overridable());
    assertEquals(1, refused.causes().size());
    assertEquals(1, session.writer().incidents().size());
    assertFalse(canUndo());

    assertInstanceOf(PartsOutcome.Made.class, submit(parts, true));
    assertEquals(Map.of("a.org", "* A2\n", "b.org", "* B2\n", "c.org", "* C1\n"), texts());
  }

  @Test
  void aFileThatCannotBeWrittenStopsAllAndNobodyCanDecideOtherwise() {
    lock("a.org", () -> true);
    three().forEach(files::write);
    Path fixed = files.root().resolve("b.org");
    assertTrue(fixed.toFile().setWritable(false));
    try {
      open("", Map.of());
      PartsOutcome.NotMade refused =
          assertInstanceOf(
              PartsOutcome.NotMade.class,
              submit(StructureChanges.delete(entries("A1", "B1", "C2")), false));
      assertFalse(refused.overridable());
      assertEquals(2, refused.causes().size());
      assertEquals(three(), texts());
    } finally {
      assertTrue(fixed.toFile().setWritable(true));
    }
  }

  /** The session has not seen it yet. */
  @Test
  void aChangeOnDiskStopsAll() {
    open("", three());
    List<Part> parts = StructureChanges.delete(entries("A1", "C2"));
    files.edit(files.root().resolve("c.org"), "* C2\n", "* C2\n** New\n");
    Map<String, String> now = texts();
    PartsOutcome.NotMade refused =
        assertInstanceOf(PartsOutcome.NotMade.class, submit(parts, false));
    assertEquals(
        List.of(new Refusal.ByOperation("operation.entry-content-changed")),
        assertInstanceOf(
                WriteResult.Refused.class,
                ((Outcome.Finished) refused.causes().getFirst()).result())
            .reasons());
    assertEquals(now, texts());
  }

  @Test
  void whatIsRefusedInTheMiddleLeavesAStepOfTheRest() {
    lock("c.org", () -> read("b.org").equals("* B2\n"));
    Map<String, String> before = three();
    open("", before);
    PartsOutcome.PartlyMade partly =
        assertInstanceOf(
            PartsOutcome.PartlyMade.class,
            submit(StructureChanges.delete(entries("A1", "A2", "B1", "C2")), false));
    assertEquals(3, partly.made());
    assertEquals(4, partly.entries());
    assertTrue(partly.undoable());
    assertEquals(
        List.of(files.root().resolve("a.org"), files.root().resolve("b.org")), partly.done());
    assertEquals(List.of(files.root().resolve("c.org")), partly.left());
    assertEquals(Map.of("a.org", "", "b.org", "* B2\n", "c.org", "* C1\n* C2\n"), texts());
    undo();
    assertEquals(before, texts());
    assertFalse(canUndo());
  }

  /** The text of the second file is in both: Undo takes the copy back, and the first file too. */
  @Test
  void aMoveThatIsHalfMadeIsUndoneWithTheRest() {
    lock("b.org", () -> read("c.org").contains("** B1"));
    Map<String, String> before = three();
    open("", before);
    List<Part> parts =
        StructureChanges.refile(
            entries("A1", "B1", "C2"),
            StructureChanges.Destination.under(entries("C1").getFirst()),
            RefileRules.of(Preferences.DEFAULTS),
            new NoteInput.Unasked());
    PartsOutcome.PartlyMade partly =
        assertInstanceOf(PartsOutcome.PartlyMade.class, submit(parts, false));
    assertInstanceOf(PairOutcome.HalfMade.class, partly.stopped());
    assertEquals(1, partly.made());
    assertEquals(
        Map.of("a.org", "* A2\n", "b.org", "* B1\n* B2\n", "c.org", "* C1\n** A1\n** B1\n* C2\n"),
        texts());
    undo();
    assertEquals(before, texts());
    assertFalse(canUndo());
  }

  @Test
  void anUndoThatIsRefusedInTheMiddleSaysSoAndCanGoOn() {
    open("", three());
    submit(StructureChanges.delete(entries("A1", "B1", "C2")), false);
    files.edit(files.root().resolve("b.org"), "* B2\n", "* B2\nSince.\n");
    undo();
    // From the last one to the first.
    assertEquals(
        Map.of("a.org", "* A2\n", "b.org", "* B2\nSince.\n", "c.org", "* C1\n* C2\n"), texts());
    assertEquals(1, partlyUndone.size());
    PartsOutcome.PartlyMade partly = partlyUndone.getFirst();
    assertEquals(List.of(files.root().resolve("c.org")), partly.done());
    assertEquals(
        List.of(files.root().resolve("b.org"), files.root().resolve("a.org")), partly.left());
    assertInstanceOf(PairOutcome.NotMade.class, partly.stopped());
    // What has changed since stays as it is; the rest does not wait for it.
    undo();
    assertEquals("* A1\n* A2\n", read("a.org"));
    assertFalse(canUndo());
    redo();
    redo();
    assertEquals(Map.of("a.org", "* A2\n", "b.org", "* B2\nSince.\n", "c.org", "* C1\n"), texts());
    assertFalse(canRedo());
  }

  /** It is known before anything is undone. */
  @Test
  void aStepThatCreatedAFileIsNotUndoneByHalves() {
    open("", Map.of("a.org", "* A1\n* A2\n", "b.org", "* B1\n* B2\n", "b.org_archive", "* Old\n"));
    StructureChanges.Filing filing =
        StructureChanges.archive(entries("A1", "B1"), session.home(), Files::exists);
    assertEquals(List.of(files.root().resolve("a.org_archive")), filing.creates());
    assertInstanceOf(PartsOutcome.Made.class, submit(filing.parts(), false));
    Map<String, String> after = texts();
    assertEquals("* A2\n", after.get("a.org"));
    assertEquals("* B2\n", after.get("b.org"));
    told.clear();
    undo();
    assertEquals(after, texts());
    assertEquals(1, told.size());
    assertEquals(
        List.of(new Refusal.ByOperation("undo.created-file")),
        ((WriteResult.Refused) ((Outcome.Finished) told.getFirst()).result()).reasons());
    assertFalse(canUndo());
    assertEquals(List.of(), partlyUndone);
  }

  @Test
  void aDryRunShowsEveryFile() {
    open("[safety]\ndry_run = true\n", three());
    List<Part> parts =
        StructureChanges.refile(
            entries("A1", "B1", "C2"),
            StructureChanges.Destination.under(entries("C1").getFirst()),
            RefileRules.of(Preferences.DEFAULTS),
            new NoteInput.Unasked());
    PartsOutcome.Rehearsed rehearsed =
        assertInstanceOf(PartsOutcome.Rehearsed.class, submit(parts, false));
    assertEquals(
        List.of("c.org", "a.org", "c.org", "b.org", "c.org"),
        rehearsed.previews().stream()
            .map(preview -> preview.file().getFileName().toString())
            .toList());
    assertEquals(three(), texts());
    assertFalse(canUndo());
    assertFalse(Files.exists(files.data().resolve("commands")), "nothing is on record");
  }

  // --- The same bytes as one by one ------------------------------------------

  private enum Command {
    DELETE,
    TAG,
    REFILE,
    ARCHIVE
  }

  private List<Part> parts(Command command, List<SelectedEntry> entries) {
    return switch (command) {
      case DELETE -> StructureChanges.delete(entries);
      case TAG -> StructureChanges.each(entries, _ -> new ToggleArchiveTag(), Order.FROM_THE_START);
      case REFILE ->
          StructureChanges.refile(
              entries,
              StructureChanges.Destination.under(entries("Plan").getFirst()),
              RefileRules.of(Preferences.DEFAULTS),
              new NoteInput.Unasked());
      case ARCHIVE -> StructureChanges.archive(entries, session.home(), Files::exists).parts();
    };
  }

  /**
   * The commands on one entry write what Emacs writes (the cases of the oracle, in
   * StructureActionsTest). Two entries have an archive of their own, one of which is a file with
   * another entry to archive; titles have statistics that change on the way.
   */
  private static Map<String, String> workspace() {
    return Map.of(
        "a.org",
            "Before.\n* Top [2/3]\n** DONE A1\nText.\n*** A2\n** TODO A3\n:PROPERTIES:\n"
                + ":ARCHIVE: b.org::\n:END:\n** DONE A4\n* A5\n* A6\n** A7",
        "b.org", "#+ARCHIVE: ::* Finished\n* B1\n* Finished\n* B2\nText.\n\n* B3\n",
        "c.org", "* C1\n* Plan [1/1]\n** DONE C2\n* C3\n** C4\n* C5 [%]\n** TODO C6\n");
  }

  @ParameterizedTest
  @EnumSource
  void theBytesAreThoseOfOneAfterTheOther(Command command) {
    String[] titles = {"C3", "C6", "B1", "B2", "A1", "A2", "A3", "A4", "A6"};
    open("", workspace());
    List<SelectedEntry> together = entries(titles);
    // A2 goes with A1.
    assertEquals(8, together.size());
    List<String> order = new ArrayList<>(together.stream().map(e -> e.info().title()).toList());
    if (command == Command.REFILE) {
      // Those of the file of the heading come last.
      Collections.rotate(order, -2);
    }
    for (String title : order) {
      assertInstanceOf(
          PartsOutcome.Made.class, submit(parts(command, entries(title)), false), title);
    }
    Map<String, String> expected = texts();

    files.close();
    for (String name : expected.keySet()) {
      assertTrue(files.root().resolve(name).toFile().delete());
    }
    open("", workspace());
    assertInstanceOf(PartsOutcome.Made.class, submit(parts(command, entries(titles)), false));
    assertEquals(expected, texts());
    if (command != Command.ARCHIVE) {
      undo();
      assertEquals(workspace(), texts());
    }
  }

  /** The entries are found by their place, not by what they look like. */
  @Test
  void namesakesAreNotTakenForEachOther() {
    open("", Map.of("a.org", "* Same\n* Same\n* Same\nOther.\n* End\n", "b.org", "* Same\n"));
    List<EntryInfo> all = own("a.org");
    submit(
        StructureChanges.delete(StructureChanges.outermost(List.of(all.get(0), all.get(2)))),
        false);
    assertEquals(Map.of("a.org", "* Same\n* End\n", "b.org", "* Same\n"), texts());
  }

  private List<EntryInfo> own(String name) {
    return HeadlessFx.call(() ->
        session
            .stateProperty()
            .get()
            .content()
            .outline(files.root().resolve(name))
            .orElseThrow()
            .entries());
  }
}
