package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.Desk.APPLICATION;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.OLD;
import static orgami.store.Desk.ORG;
import static orgami.store.Desk.OTHER;
import static orgami.store.Desk.OTHER_OLD;
import static orgami.store.Desk.addLine;
import static orgami.store.WriteSequence.bytes;
import static orgami.store.WriteSequence.text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import orgami.orgcore.edit.EditDefect;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.LineDiff;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.store.EntryRef.Resolution;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Call;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.GateTarget.Extent;
import orgami.store.Operation.Outcome;
import orgami.store.WritePolicy.Answer;
import orgami.store.WritePolicy.Reason;
import orgami.store.WriteResult.ChangedOnDisk;
import orgami.store.WriteResult.Holds;
import orgami.store.WriteResult.NoChange;
import orgami.store.WriteResult.RecoveryPending;
import orgami.store.WriteResult.Refused;
import orgami.store.WriteResult.ReplacedNotConfirmed;
import orgami.store.WriteResult.Written;

@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class WriteCoordinatorTest {
  private static final String NEW = "* One\nbody\nadded\n* Two\nmore\n";
  private static final Reason LOCKED =
      new Reason("emacs.lock", ORG.resolve(".#notes.org").toString());

  private final MemoryFileOps memory = Desk.drive();

  /** Fails the calls that match, once the coordinator has started. */
  private static final class Faults implements FaultyFileOps.Script {
    private Predicate<Call> chosen = call -> false;
    private Action action = Action.PASS;
    private Runnable before = () -> {};

    @Override
    public Action at(Call call) {
      if (!chosen.test(call)) {
        return Action.PASS;
      }
      before.run();
      return action;
    }

    void set(Action newAction, Predicate<Call> newChosen) {
      action = newAction;
      chosen = newChosen;
    }

    /** Plays another program just before the first call that matches. */
    void interleave(Runnable program, Predicate<Call> when) {
      chosen = when;
      action = Action.PASS;
      before =
          () -> {
            chosen = call -> false;
            program.run();
          };
    }

    void clear() {
      chosen = call -> false;
    }
  }

  private final Faults faults = new Faults();
  private final FaultyFileOps ops = new FaultyFileOps(memory, faults);

  private Desk desk() {
    Desk desk = new Desk(ops, 1);
    assertEquals(Optional.empty(), desk.coordinator.started().join().obstacle());
    desk.workspace.refresh().join();
    return desk;
  }

  private static Predicate<Call> on(Kind kind, Path directory) {
    return call -> call.kind() == kind && call.path().startsWith(directory);
  }

  private static <T extends Refusal> T onlyRefusal(Class<T> type, WriteResult result) {
    List<Refusal> reasons = assertInstanceOf(Refused.class, result).reasons();
    assertEquals(1, reasons.size(), reasons::toString);
    return assertInstanceOf(type, reasons.getFirst());
  }

  private void assertUntouched() throws FileOpsException {
    assertEquals(OLD, text(memory, FILE));
    assertEquals(List.of(FILE, OTHER), memory.list(ORG));
  }

  private Journal.History history() throws FileOpsException {
    return new WriteSequence(memory.copy(), APPLICATION).journal.read();
  }

  // A write.

  @Test
  void changeIsWrittenAndPublishedWithoutBeingTakenForAForeignOne() throws FileOpsException {
    Desk desk = desk();
    List<WorkspaceSnapshot> published = new ArrayList<>();
    desk.workspace.addListener(published::add);

    Written written = assertInstanceOf(Written.class, desk.write(addLine("added")));

    assertEquals(NEW, text(memory, FILE));
    assertEquals(List.of(FILE, OTHER), memory.list(ORG));
    assertEquals(List.of(), written.warnings());
    assertSame(written.snapshot(), desk.workspace.current().file(FILE).orElseThrow());
    assertEquals(NEW, written.snapshot().writable().orElseThrow().source().text());
    assertEquals(1, published.size());
    assertEquals(1, history().transactions().size());
    assertTrue(history().transactions().getFirst().committed());
    assertEquals("add-line", history().transactions().getFirst().begin().operation());

    int calls = ops.calls().size();
    desk.workspace.refresh().join();
    assertSame(written.snapshot(), desk.workspace.current().file(FILE).orElseThrow());
    assertEquals(1, published.size());
    assertTrue(
        ops.calls().subList(calls, ops.calls().size()).stream()
            .noneMatch(call -> call.kind() == Kind.READ));
  }

  /** The order of plan/SAFETY.md §3, call by call. */
  @Test
  void callsOfAWriteAreTheDocumentedOnes() {
    Desk desk = desk();
    desk.write(addLine("first"));
    int from = ops.calls().size();
    assertInstanceOf(Written.class, desk.write(addLine(FILE, "* One\nbody\nfirst\n", 0, "second")));

    List<String> calls =
        ops.calls().subList(from, ops.calls().size()).stream()
            .map(WriteCoordinatorTest::name)
            .toList();
    assertEquals(
        List.of(
            // 2 READ
            "REAL_PATH file",
            "STAT file",
            "READ file",
            "REAL_PATH file",
            "STAT file",
            "REAL_PATH org",
            "IS_WRITABLE file",
            "IS_WRITABLE org",
            // 9 BACKUP
            "REAL_PATH bucket",
            "STAT bucket",
            "LIST bucket",
            "CREATE temp backup",
            "APPEND temp backup",
            "FORCE temp backup",
            "MOVE temp backup",
            "FORCE_DIRECTORY bucket",
            "APPEND segment",
            "FORCE segment",
            // 10 WRITE
            "REAL_PATH file",
            "STAT file",
            "IS_WRITABLE file",
            "CREATE temp file",
            "APPEND temp file",
            "SET_PERMISSIONS temp file",
            "FORCE temp file",
            "STAT file",
            "SET_CREATED temp file",
            // 11 RECHECK
            "REAL_PATH file",
            "STAT file",
            "READ file",
            "REAL_PATH file",
            "STAT file",
            // 12 REPLACE
            "MOVE temp file",
            "FORCE_DIRECTORY org",
            // 13 READBACK
            "READ file",
            // 14 COMMIT
            "APPEND segment",
            "FORCE segment",
            "REAL_PATH file",
            "STAT file",
            "READ file",
            "REAL_PATH file",
            "STAT file",
            "REAL_PATH org",
            "IS_WRITABLE file",
            "IS_WRITABLE org",
            // By the workspace, once it has the file
            "STAT file"),
        calls);
  }

  @Test
  void aNewFileHasTheCreationTimeThatTheSystemGivesIt() {
    Desk desk = desk();
    WriteResult made =
        Desk.await(desk.coordinator.create("new", ORG.resolve("new.org"), "* New\n"));

    assertInstanceOf(Written.class, made);
    assertTrue(ops.calls().stream().noneMatch(on(Kind.SET_CREATED, ORG)));
  }

  private static String name(Call call) {
    Path path = call.path();
    String name;
    if (path.equals(FILE)) {
      name = "file";
    } else if (path.equals(ORG)) {
      name = "org";
    } else if (TempFileName.matches(path)) {
      name = path.startsWith(ORG) ? "temp file" : "temp backup";
    } else {
      name = path.getParent().endsWith("journal") ? "segment" : "bucket";
    }
    return call.kind() + " " + name;
  }

  @Test
  void eachWriteStartsFromTheDiskAndNotFromTheWorkspace() throws FileOpsException {
    Desk desk = desk();
    memory.putFile(FILE, bytes("intro\n" + OLD));

    assertInstanceOf(Written.class, desk.write(addLine("added")));

    assertEquals("intro\n" + NEW, text(memory, FILE));
  }

  @Test
  void newSettingsOfTheFileAreUsedForWhatIsPublished() {
    SyntaxResolver resolver =
        (file, source) ->
            source.text().contains("#+TODO: NEXT")
                ? new SyntaxSettings(Set.of("NEXT"))
                : SyntaxSettings.DEFAULTS;
    memory.putFile(FILE, bytes("* One\n* NEXT two\n"));
    Desk desk = new Desk(ops, 1, resolver, WritePolicy.ALWAYS, Runnable::run);

    WriteResult result =
        desk.write(
            WriteRequest.wholeFile(
                "add-keywords",
                FILE,
                base ->
                    new Outcome.Change(
                        new EditPlan(
                            List.of(TextEdit.insert(0, "#+TODO: NEXT\n")),
                            List.of(
                                new orgami.orgcore.edit.Region(
                                    new orgami.orgcore.text.Span(0, 0),
                                    orgami.orgcore.edit.Scope.Place.ZEROTH_SECTION,
                                    orgami.orgcore.edit.Region.Extent.LINES)),
                            new StructuralDelta(
                                Optional.of(Change.outline("#+TODO: NEXT\n").zerothSection()),
                                List.of(),
                                FinalNewline.KEPT)))));

    OrgText text = assertInstanceOf(Written.class, result).snapshot().writable().orElseThrow();
    assertEquals(Set.of("NEXT"), text.settings().todoKeywords());
    assertTrue(text.document().allEntries().get(1).headline().keyword().isPresent());
  }

  @Test
  void nothingToChangeWritesNothing() {
    Desk desk = desk();
    int calls = ops.calls().size();
    StructuralDelta delta = StructuralDelta.of(FinalNewline.KEPT);
    for (Outcome outcome :
        List.of(
            new Outcome.NoChange(),
            new Outcome.Change(new EditPlan(List.of(), List.of(), delta)))) {
      NoChange result =
          assertInstanceOf(
              NoChange.class, desk.write(WriteRequest.wholeFile("nothing", FILE, base -> outcome)));
      assertTrue(result.snapshot().isPresent());
    }
    assertNoMutationSince(calls);
  }

  /** The delta is wrong, or the edit is not: neither matters if the text stays the same. */
  @Test
  void planThatChangesNoTextIsNoChange() {
    Desk desk = desk();
    int calls = ops.calls().size();
    StructuralDelta wrong =
        StructuralDelta.of(FinalNewline.KEPT, new orgami.orgcore.edit.EntryChange.Removed(0));
    assertInstanceOf(
        NoChange.class,
        desk.write(
            WriteRequest.wholeFile(
                "nothing",
                FILE,
                base -> new Outcome.Change(new EditPlan(List.of(), List.of(), wrong)))));
    int body = OLD.indexOf("body");
    orgami.orgcore.text.Span span = new orgami.orgcore.text.Span(body, body + 4);
    assertInstanceOf(
        NoChange.class,
        desk.write(
            WriteRequest.wholeFile(
                "nothing",
                FILE,
                base ->
                    new Outcome.Change(
                        new EditPlan(
                            List.of(new TextEdit(span.start(), span.end(), "body")),
                            orgami.orgcore.edit.Region.covering(
                                orgami.orgcore.edit.OwnSpans.of(base.text().document()), span),
                            StructuralDelta.of(FinalNewline.KEPT))))));
    assertNoMutationSince(calls);
  }

  @Test
  void requestForAnEntryDoesNotReachItsChildren() {
    String text = "* One\n** Child\n";
    memory.putFile(FILE, bytes(text));
    Desk desk = desk();
    EntryRef parent = Desk.ref(text, 0);
    Operation inChild =
        base ->
            new Outcome.Change(
                Desk.linePlan(base.text().document(), java.util.OptionalInt.of(1), "x"));
    assertInstanceOf(
        Refused.class,
        desk.write(WriteRequest.entry("child", FILE, parent, Extent.ENTRY, inChild)));
    assertInstanceOf(
        Written.class,
        desk.write(WriteRequest.entry("child", FILE, parent, Extent.SUBTREE, inChild)));
  }

  /** Whatever the request would have given, even nothing to do. */
  @Test
  void readOnlyWorkspaceSaysSoFirst() {
    WriteRequest nothing = WriteRequest.wholeFile("nothing", FILE, base -> new Outcome.NoChange());
    Desk desk = desk();
    faults.set(Action.FAIL_WITHOUT_EFFECT, on(Kind.APPEND, APPLICATION));
    onlyRefusal(Refusal.WorkspaceReadOnly.class, desk.write(addLine("added")));
    onlyRefusal(Refusal.WorkspaceReadOnly.class, desk.write(nothing));
  }

  @Test
  void conclusionThatCannotBeRecordedMakesTheWorkspaceReadOnly() {
    WriteRequest nothing = WriteRequest.wholeFile("nothing", FILE, base -> new Outcome.NoChange());
    Desk desk = desk();
    faults.set(Action.FAIL_WITHOUT_EFFECT, on(Kind.FORCE_DIRECTORY, ORG));
    assertInstanceOf(ReplacedNotConfirmed.class, desk.write(addLine("added")));
    faults.set(Action.FAIL_WITHOUT_EFFECT, on(Kind.APPEND, APPLICATION));
    onlyRefusal(Refusal.WorkspaceReadOnly.class, desk.write(nothing));
  }

  @Test
  void oldContentAfterAReplaceIsRecognised() {
    Desk desk = desk();
    faults.interleave(() -> memory.putFile(FILE, bytes(OLD)), on(Kind.FORCE_DIRECTORY, ORG));
    ReplacedNotConfirmed result =
        assertInstanceOf(ReplacedNotConfirmed.class, desk.write(addLine("added")));
    assertEquals(WriteResult.Step.READ_BACK, result.step());
    assertEquals(Holds.OLD_CONTENT, result.holds());

    // It is concluded on as not written, and there is nothing to undo.
    assertEquals(
        new Refusal.ByOperation(WriteCoordinator.UndoRefusals.NOT_WRITTEN),
        onlyRefusal(Refusal.ByOperation.class, Desk.await(desk.coordinator.undo(result.undo()))));
  }

  private void assertNoMutationSince(int calls) {
    assertEquals(
        List.of(),
        ops.calls().subList(calls, ops.calls().size()).stream()
            .filter(call ->
                call.kind().mutates()
                    || call.kind() == Kind.FORCE
                    || call.kind() == Kind.FORCE_DIRECTORY)
            .toList());
  }

  // Refusals before anything is written.

  @Test
  void everyRefusalLeavesTheDriveAlone() throws FileOpsException {
    Path archive = ORG.resolve("old.org_archive");
    Path broken = ORG.resolve("broken.org");
    memory.putFile(archive, bytes(OLD));
    memory.putFile(broken, new byte[] {'*', ' ', (byte) 0xff, '\n'});
    memory.setPermissions(broken, PosixFilePermissions.fromString("r--------"));
    SyntaxResolver resolver =
        (file, source) -> {
          if (source.text().contains("bad settings")) {
            throw new IllegalStateException("content of the file");
          }
          return SyntaxSettings.DEFAULTS;
        };
    WritePolicy policy =
        (file, real) -> file.equals(OTHER) ? new Answer.Refuse(LOCKED) : new Answer.Allow();
    Desk desk = new Desk(ops, 1, resolver, policy, Runnable::run);
    int calls = ops.calls().size();

    assertEquals(
        List.of(
            new Refusal.ReadOnlyFile(new ReadOnlyReason.NotUtf8(2)),
            new Refusal.ReadOnlyFile(new ReadOnlyReason.WriteProtected())),
        assertInstanceOf(Refused.class, desk.write(addLine(broken, OLD, 0, "x"))).reasons());
    assertEquals(
        new ReadOnlyReason.Archive(),
        onlyRefusal(Refusal.ReadOnlyFile.class, desk.write(addLine(archive, OLD, 0, "x")))
            .reason());
    for (Path outside :
        List.of(
            Path.of("/elsewhere/a.org").toAbsolutePath(),
            Path.of("a.org"),
            ORG,
            ORG.resolve("a.txt"),
            ORG.resolve(".git/a.org"),
            ORG.resolve("../org/notes.org"))) {
      assertEquals(
          Refusal.Plain.NOT_IN_WORKSPACE,
          onlyRefusal(Refusal.Plain.class, desk.write(addLine(outside, OLD, 0, "x"))));
    }
    assertEquals(
        Refusal.Plain.FILE_NOT_FOUND,
        onlyRefusal(
            Refusal.Plain.class, desk.write(addLine(ORG.resolve("none.org"), OLD, 0, "x"))));
    assertEquals(
        Resolution.Failure.CONTENT_CHANGED,
        onlyRefusal(
                Refusal.EntryNotResolved.class, desk.write(addLine(FILE, "* One\nother\n", 0, "x")))
            .failure());
    assertEquals(
        "not.here",
        onlyRefusal(
                Refusal.ByOperation.class,
                desk.write(
                    WriteRequest.wholeFile("no", FILE, base -> new Outcome.Refused("not.here"))))
            .key());
    assertEquals(
        "java.lang.IllegalStateException",
        onlyRefusal(
                Refusal.Defect.class,
                desk.write(
                    WriteRequest.wholeFile(
                        "defect",
                        FILE,
                        base -> {
                          throw new IllegalStateException(base.text().source().text());
                        })))
            .exception());
    assertEquals(
        "java.lang.NullPointerException",
        onlyRefusal(
                Refusal.Defect.class,
                desk.write(WriteRequest.wholeFile("null", FILE, base -> null)))
            .exception());
    assertEquals(
        EditDefect.Kind.OUT_OF_BOUNDS,
        onlyRefusal(Refusal.PlanDoesNotFit.class, desk.write(whole(TextEdit.insert(1_000, "x"))))
            .defect()
            .kind());
    List<Refusal> gate =
        assertInstanceOf(Refused.class, desk.write(whole(TextEdit.insert(0, "x\n")))).reasons();
    assertTrue(
        gate.contains(
            new Refusal.ByGate(new GateFailure(GateFailure.Reason.EDIT_OUTSIDE_REGIONS, 0))),
        gate::toString);
    assertEquals(
        new ReadOnlyReason.NotLossless(ReadOnlyReason.Check.SETTINGS),
        onlyRefusal(Refusal.WouldBeReadOnly.class, desk.write(addLine("bad settings"))).reason());
    assertEquals(
        List.of(LOCKED),
        onlyRefusal(Refusal.ByPolicy.class, desk.write(addLine(OTHER, OTHER_OLD, 0, "x")))
            .reasons());

    assertNoMutationSince(calls);
    assertEquals(OLD, text(memory, FILE));
  }

  private static WriteRequest whole(TextEdit edit) {
    return WriteRequest.wholeFile(
        "wrong",
        FILE,
        base ->
            new Outcome.Change(
                new EditPlan(List.of(edit), List.of(), StructuralDelta.of(FinalNewline.KEPT))));
  }

  @Test
  void policyWarnsOrIsOverridden() throws FileOpsException {
    List<Path> asked = new ArrayList<>();
    WritePolicy warning =
        (file, real) -> {
          asked.add(real);
          return new Answer.Warn(LOCKED);
        };
    Desk desk = new Desk(ops, 1, SyntaxResolver.DEFAULTS, warning, Runnable::run);
    assertEquals(
        List.of(LOCKED), assertInstanceOf(Written.class, desk.write(addLine("added"))).warnings());
    assertEquals(List.of(FILE), asked);
    Desk.await(desk.coordinator.shutDown());

    WritePolicy refusing = (file, real) -> new Answer.Refuse(LOCKED);
    Desk strict = new Desk(ops, 2, SyntaxResolver.DEFAULTS, refusing, Runnable::run);
    WriteRequest request = addLine(OTHER, OTHER_OLD, 0, "added");
    onlyRefusal(Refusal.ByPolicy.class, strict.write(request));
    assertEquals(
        List.of(LOCKED),
        assertInstanceOf(Written.class, strict.write(request.overridingPolicy())).warnings());
    assertEquals(OTHER_OLD + "added\n", text(memory, OTHER));
  }

  @Test
  void policyThatFailsRefuses() throws FileOpsException {
    WritePolicy failing =
        (file, real) -> {
          throw new IllegalStateException();
        };
    Desk desk = new Desk(ops, 1, SyntaxResolver.DEFAULTS, failing, Runnable::run);
    onlyRefusal(Refusal.Defect.class, desk.write(addLine("added")));
    assertUntouched();
  }

  // Dry run.

  @Test
  void dryRunShowsTheChangeAndWritesNothingAnywhere() throws FileOpsException {
    Desk desk = desk();
    // Even when there is a recovery to do first.
    faults.set(Action.FAIL_WITHOUT_EFFECT, on(Kind.FORCE_DIRECTORY, ORG));
    assertInstanceOf(ReplacedNotConfirmed.class, desk.write(addLine("first")));
    String now = text(memory, FILE);
    int calls = ops.calls().size();

    Preview.Change change =
        assertInstanceOf(
            Preview.Change.class, desk.coordinator.dryRun(addLine(FILE, now, 0, "secret")).join());
    assertInstanceOf(GateVerdict.Passed.class, change.verdict());
    assertEquals(Optional.of(new Answer.Allow()), change.policy());
    assertEquals(
        List.of("secret\n"),
        change.diff().lines().stream()
            .filter(line -> line.kind() != LineDiff.Kind.KEPT)
            .map(LineDiff.Line::text)
            .toList());
    assertFalse(change.toString().contains("secret"));

    Preview.Change refused =
        assertInstanceOf(
            Preview.Change.class, desk.coordinator.dryRun(whole(TextEdit.insert(0, "x\n"))).join());
    assertInstanceOf(GateVerdict.Refused.class, refused.verdict());
    assertInstanceOf(
        Preview.Refused.class, desk.coordinator.dryRun(addLine(FILE, OLD, 0, "x")).join());
    assertInstanceOf(
        Preview.Change.class,
        desk.coordinator
            .dryRun(WriteRequest.newFile("new", ORG.resolve("new.org"), Desk.entry("* N\n")))
            .join());

    assertNoMutationSince(calls);
    assertEquals(now, text(memory, FILE));
  }

  // Another program (S7).

  /** Before every call of a write in turn, another program changes the file in some way. */
  @Test
  void noInterleavingLosesTheChangeOfAnotherProgram() throws FileOpsException {
    Desk measured = desk();
    int from = ops.calls().size();
    measured.write(addLine("added"));
    int count = ops.calls().size() - from;
    int move =
        (int)
            ops.calls().subList(from, ops.calls().size()).stream()
                .takeWhile(call -> !on(Kind.MOVE, ORG).test(call))
                .count();
    String foreign = OLD + "* Foreign\n";
    int givenUp = 0;
    for (int at = 0; at < count; at++) {
      for (boolean inPlace : new boolean[] {false, true}) {
        MemoryFileOps drive = Desk.drive();
        Faults script = new Faults();
        FaultyFileOps calls = new FaultyFileOps(drive, script);
        Desk desk = new Desk(calls, 1);
        desk.workspace.refresh().join();
        int index = calls.calls().size() + at;
        script.interleave(
            () -> {
              if (inPlace) {
                try {
                  drive.rewriteFile(FILE, bytes(foreign));
                } catch (FileOpsException e) {
                  throw new AssertionError(e);
                }
              } else {
                drive.putFile(FILE, bytes(foreign));
              }
            },
            call -> call.index() == index);

        WriteResult result = desk.write(addLine("added"));

        String story = "before call " + at + (inPlace ? " in place" : "") + ": " + result;
        String content = text(drive, FILE);
        // Between the last look and the replace, the window of plan/SAFETY.md §3 stays open.
        if (at != move) {
          assertTrue(content.contains("* Foreign\n"), story);
        }
        switch (result) {
          // Written by the other program after the last look, or before it.
          case Written written ->
              assertTrue(
                  List.of(NEW, content)
                      .contains(written.snapshot().writable().orElseThrow().source().text()),
                  story);
          case ChangedOnDisk changed -> {
            givenUp++;
            assertEquals(foreign, content, story);
            assertEquals(
                foreign, changed.snapshot().orElseThrow().writable().orElseThrow().source().text());
          }
          case ReplacedNotConfirmed open -> assertEquals(Holds.OTHER_CONTENT, open.holds(), story);
          default -> throw new AssertionError(story);
        }
        assertEquals(List.of(FILE, OTHER), drive.list(ORG), story);
        desk.workspace.refresh().join();
        assertEquals(
            content,
            desk.workspace
                .current()
                .file(FILE)
                .orElseThrow()
                .writable()
                .orElseThrow()
                .source()
                .text(),
            story);
      }
    }
    assertTrue(givenUp > 20, "given up: " + givenUp);
  }

  @Test
  void recheckComesAfterTheLastFlushAndIsNotTriedAgain() throws FileOpsException {
    Desk desk = desk();
    String foreign = OLD + "* Foreign\n";
    faults.interleave(() -> memory.putFile(FILE, bytes(foreign)), on(Kind.FORCE, ORG));

    ChangedOnDisk changed = assertInstanceOf(ChangedOnDisk.class, desk.write(addLine("added")));

    assertEquals(foreign, text(memory, FILE));
    assertEquals(List.of(FILE, OTHER), memory.list(ORG));
    assertSame(changed.snapshot().orElseThrow(), desk.workspace.current().file(FILE).orElseThrow());
    Journal.Transaction transaction = history().transactions().getFirst();
    assertInstanceOf(JournalRecord.Abort.class, transaction.completion().orElseThrow());
    // The user submits it again: the reference still designates the entry.
    assertInstanceOf(Written.class, desk.write(addLine("added")));
    assertEquals(NEW + "* Foreign\n", text(memory, FILE));
  }

  @Test
  void fileTouchedDeletedOrLeadingElsewhereIsAChange() throws FileOpsException {
    List<Runnable> programs =
        List.of(
            () -> {
              try {
                memory.setModified(FILE, Instant.parse("2030-01-01T00:00:00Z"));
              } catch (FileOpsException e) {
                throw new AssertionError(e);
              }
            },
            () -> {
              try {
                memory.delete(FILE);
              } catch (FileOpsException e) {
                throw new AssertionError(e);
              }
            },
            () -> memory.putLink(FILE, OTHER));
    Desk desk = desk();
    for (Runnable program : programs) {
      memory.putFile(FILE, bytes(OLD));
      faults.interleave(program, on(Kind.FORCE, ORG));
      assertInstanceOf(ChangedOnDisk.class, desk.write(addLine("added")));
      assertEquals(OTHER_OLD, text(memory, OTHER));
    }
  }

  @Test
  void linkIsKeptAndItsFileIsWritten() throws FileOpsException {
    Path real = ORG.resolve("real/notes.org");
    memory.putDirectory(real.getParent());
    memory.putFile(real, bytes(OLD));
    Path link = ORG.resolve("link.org");
    memory.putLink(link, real);

    Written written = assertInstanceOf(Written.class, desk().write(addLine(link, OLD, 0, "added")));

    assertEquals(NEW, text(memory, real));
    assertEquals(FileStat.Type.SYMBOLIC_LINK, memory.stat(link).type());
    assertEquals(link, written.snapshot().path());
  }

  // Failures of the drive.

  @Test
  void failureBeforeTheReplaceIsARefusalWithItsStep() throws FileOpsException {
    Desk desk = desk();
    record Case(Kind kind, Path where, Refusal.Step step) {}

    for (Case one :
        List.of(
            new Case(Kind.CREATE, ORG, Refusal.Step.WRITE_TEMP),
            new Case(Kind.APPEND, ORG, Refusal.Step.WRITE_TEMP),
            new Case(Kind.SET_PERMISSIONS, ORG, Refusal.Step.WRITE_TEMP),
            new Case(Kind.FORCE, ORG, Refusal.Step.WRITE_TEMP),
            new Case(Kind.MOVE, ORG, Refusal.Step.REPLACE))) {
      faults.set(Action.FAIL_WITHOUT_EFFECT, on(one.kind(), one.where()));
      Refusal.WriteFailed failed =
          onlyRefusal(Refusal.WriteFailed.class, desk.write(addLine("added")));
      assertEquals(one.step(), failed.step());
      assertEquals(Optional.empty(), failed.leftover());
      assertUntouched();
    }
    // Reading is needed before the replace too.
    boolean[] flushed = {false};
    faults.set(
        Action.FAIL_WITHOUT_EFFECT,
        call -> {
          flushed[0] |= on(Kind.FORCE, ORG).test(call);
          return flushed[0] && call.kind() == Kind.READ;
        });
    assertEquals(
        Refusal.Step.RECHECK,
        onlyRefusal(Refusal.WriteFailed.class, desk.write(addLine("added"))).step());
    assertUntouched();

    faults.clear();
    assertInstanceOf(Written.class, desk.write(addLine("added")));
  }

  @Test
  void noBackupOrNoJournalMeansNoWrite() throws FileOpsException {
    for (String part : List.of("backups", "journal")) {
      MemoryFileOps drive = Desk.drive();
      Faults script = new Faults();
      FaultyFileOps calls = new FaultyFileOps(drive, script);
      Desk desk = new Desk(calls, 1);
      script.set(Action.FAIL_WITHOUT_EFFECT, on(Kind.APPEND, APPLICATION.resolve(part)));

      Refusal.Part expected = part.equals("backups") ? Refusal.Part.BACKUPS : Refusal.Part.JOURNAL;
      for (int i = 0; i < 2; i++) {
        assertEquals(
            expected,
            onlyRefusal(Refusal.WorkspaceReadOnly.class, desk.write(addLine("added"))).part());
        // The workspace stays read-only although the drive is well again.
        script.clear();
      }
      assertEquals(OLD, text(drive, FILE));
      assertTrue(
          calls.calls().stream()
              .noneMatch(call -> call.kind().mutates() && call.path().startsWith(ORG)));
    }
  }

  @Test
  void whatFailsAfterTheReplaceIsNeverARefusal() throws FileOpsException {
    record Case(Predicate<Call> fails, Action action, WriteResult.Step step, Holds holds) {}

    boolean[] moved = {false};
    Predicate<Call> afterMove =
        call -> {
          moved[0] |= on(Kind.MOVE, ORG).test(call);
          return moved[0];
        };
    List<Case> cases =
        List.of(
            new Case(
                on(Kind.FORCE_DIRECTORY, ORG),
                Action.FAIL_WITHOUT_EFFECT,
                WriteResult.Step.FLUSH,
                Holds.NEW_CONTENT),
            new Case(
                afterMove.and(call -> call.kind() == Kind.READ),
                Action.FAIL_WITHOUT_EFFECT,
                WriteResult.Step.READ_BACK,
                Holds.UNKNOWN),
            new Case(
                afterMove.and(on(Kind.APPEND, APPLICATION)),
                Action.FAIL_WITHOUT_EFFECT,
                WriteResult.Step.RECORD,
                Holds.NEW_CONTENT));
    for (Case one : cases) {
      moved[0] = false;
      MemoryFileOps drive = Desk.drive();
      Faults script = new Faults();
      Desk desk = new Desk(new FaultyFileOps(drive, script), 1);
      script.set(one.action(), one.fails());

      ReplacedNotConfirmed result =
          assertInstanceOf(ReplacedNotConfirmed.class, desk.write(addLine("added")));

      assertEquals(one.step(), result.step());
      assertEquals(one.holds(), result.holds());
      assertEquals(NEW, text(drive, FILE));
      // The next session concludes.
      script.clear();
      StartUp next = new Desk(drive, 2).coordinator.started().join();
      assertEquals(
          List.of(StartUp.Conclusion.WRITTEN),
          next.interrupted().stream().map(StartUp.Interrupted::conclusion).toList());
    }
  }

  @Test
  void unconfirmedWriteIsOnRecordAsSuch() throws FileOpsException {
    Desk desk = desk();
    faults.set(Action.FAIL_WITHOUT_EFFECT, on(Kind.FORCE_DIRECTORY, ORG));
    desk.write(addLine("added"));

    Journal.Transaction transaction = history().transactions().getFirst();
    assertTrue(transaction.unconfirmed());
    assertEquals(Optional.empty(), transaction.completion());

    // It is for the recovery to conclude: the user has not been asked anything.
    faults.clear();
    assertEquals(
        Settled.NOT_OPEN, desk.coordinator.settle(transaction.begin().transaction()).join());
    assertEquals(Optional.empty(), history().transactions().getFirst().completion());
  }

  // Recovery first (plan/SAFETY.md §3).

  @Test
  void unsettledWriteIsSettledBeforeTheFileIsReadAgain() throws FileOpsException {
    Desk desk = desk();
    faults.set(Action.FAIL_WITHOUT_EFFECT, on(Kind.FORCE_DIRECTORY, ORG));
    assertInstanceOf(ReplacedNotConfirmed.class, desk.write(addLine("added")));

    // The directory still cannot be flushed: no conclusion, no write.
    WriteRequest second = addLine(FILE, NEW, 0, "second");
    assertInstanceOf(RecoveryPending.class, desk.write(second));
    assertEquals(NEW, text(memory, FILE));

    faults.clear();
    int from = ops.calls().size();
    assertInstanceOf(Written.class, desk.write(second));
    List<Kind> first =
        ops.calls().subList(from, ops.calls().size()).stream()
            .filter(call -> call.kind() == Kind.APPEND || call.kind() == Kind.CREATE)
            .map(Call::kind)
            .toList();
    assertEquals(Kind.APPEND, first.getFirst(), "the conclusion is recorded before the backup");
    assertEquals(2, history().transactions().size());
    assertTrue(history().transactions().stream().allMatch(Journal.Transaction::committed));
  }

  @Test
  void foreignChangeAfterAnUnconfirmedWriteIsToldWithTheNextOne() throws FileOpsException {
    Desk desk = desk();
    faults.set(Action.FAIL_WITHOUT_EFFECT, on(Kind.FORCE_DIRECTORY, ORG));
    assertInstanceOf(ReplacedNotConfirmed.class, desk.write(addLine("added")));
    faults.clear();
    memory.putFile(FILE, bytes(OLD + "* Foreign\n"));

    onlyRefusal(
        Refusal.ByOperation.class,
        desk.write(WriteRequest.wholeFile("no", FILE, base -> new Outcome.Refused("no"))));
    Written written = assertInstanceOf(Written.class, desk.write(addLine("again")));
    assertEquals(
        List.of(new Reason(Transactions.CHANGED_ELSEWHERE, FILE.toString())), written.warnings());
    Written next =
        assertInstanceOf(
            Written.class,
            desk.write(addLine(FILE, OLD.replace("body\n", "body\nagain\n"), 0, "x")));
    assertEquals(List.of(), next.warnings(), "told once");
  }

  // Order and threads.

  @Test
  void writesRunInOrderOnTheExecutorAndEachOnTheResultOfTheOneBefore() throws FileOpsException {
    StepExecutor executor = new StepExecutor();
    Desk desk = new Desk(ops, 1, SyntaxResolver.DEFAULTS, WritePolicy.ALWAYS, executor);
    CompletableFuture<WriteResult> first = desk.coordinator.submit(addLine("first"));
    CompletableFuture<WriteResult> second =
        desk.coordinator.submit(addLine(FILE, "* One\nbody\nfirst\n", 0, "second"));
    CompletableFuture<WriteResult> other =
        desk.coordinator.submit(addLine(OTHER, OTHER_OLD, 0, "other"));
    assertEquals(List.of(), ops.calls(), "nothing on the thread of the caller");

    assertTrue(executor.step());
    assertTrue(desk.coordinator.started().isDone());
    assertFalse(first.isDone());
    assertTrue(executor.step());
    assertInstanceOf(Written.class, first.join());
    assertFalse(second.isDone());
    assertTrue(executor.step());
    assertInstanceOf(Written.class, second.join());
    assertTrue(executor.step());
    assertInstanceOf(Written.class, other.join());
    assertFalse(executor.step());
    assertEquals("* One\nbody\nfirst\nsecond\n* Two\nmore\n", text(memory, FILE));
  }

  @Test
  void concurrentSubmissionsLoseNothing(@TempDir Path temporary) throws Exception {
    Path org = Files.createDirectory(temporary.toRealPath().resolve("org"));
    Path application = temporary.toRealPath().resolve("app");
    int files = 4;
    int writes = 15;
    for (int i = 0; i < files; i++) {
      Files.writeString(org.resolve(i + ".org"), "* A\n:PROPERTIES:\n:ID: a\n:END:\n");
    }
    WorkspaceSettings settings =
        new WorkspaceSettings(
            List.of(org), List.of("**/*.org"), List.of("**/.*"), List.of(), 1 << 20);
    Set<Thread> writers = ConcurrentHashMap.newKeySet();
    try (ExecutorService loading = Executors.newFixedThreadPool(3);
        ExecutorService writing = Executors.newFixedThreadPool(3);
        ExecutorService callers = Executors.newVirtualThreadPerTaskExecutor()) {
      Workspace workspace = Workspace.open(settings, SyntaxResolver.DEFAULTS, loading);
      workspace.refresh().join();
      WriteCoordinator coordinator =
          WriteCoordinator.open(
              workspace, application, Desk.RETENTION, WritePolicy.ALWAYS, writing);
      EntryRef ref = new EntryRef(new GateTarget.Reference.ById("a"));
      List<CompletableFuture<Void>> all = new ArrayList<>();
      for (int i = 0; i < files; i++) {
        Path file = org.resolve(i + ".org");
        all.add(
            CompletableFuture.runAsync(
                () -> {
                  List<CompletableFuture<WriteResult>> results = new ArrayList<>();
                  for (int n = 0; n < writes; n++) {
                    int number = n;
                    Operation line = Desk.line("line " + n);
                    results.add(
                        coordinator.submit(
                            WriteRequest.entry(
                                "add-line",
                                file,
                                ref,
                                Extent.ENTRY,
                                base -> {
                                  writers.add(Thread.currentThread());
                                  return line.plan(base);
                                })));
                    if (number % 4 == 0) {
                      workspace.refresh();
                    }
                  }
                  results.forEach(result -> assertInstanceOf(Written.class, result.join()));
                },
                callers));
      }
      CompletableFuture.allOf(all.toArray(CompletableFuture<?>[]::new)).join();
      coordinator.shutDown().join();

      StringBuilder expected = new StringBuilder("* A\n:PROPERTIES:\n:ID: a\n:END:\n");
      for (int n = 0; n < writes; n++) {
        expected.append("line ").append(n).append('\n');
      }
      for (int i = 0; i < files; i++) {
        Path file = org.resolve(i + ".org");
        assertEquals(expected.toString(), Files.readString(file));
        assertEquals(
            expected.toString(),
            workspace.current().file(file).orElseThrow().writable().orElseThrow().source().text());
      }
      assertTrue(writers.stream().noneMatch(Thread::isVirtual), "never on a caller");
    }
    try (var left = Files.list(application)) {
      assertEquals(
          Set.of("backups", "journal"),
          Set.copyOf(left.map(path -> path.getFileName().toString()).toList()));
    }
  }

  @Test
  void executorThatRefusesGivesARefusal() throws FileOpsException {
    Desk desk =
        new Desk(
            ops,
            1,
            SyntaxResolver.DEFAULTS,
            WritePolicy.ALWAYS,
            task -> {
              throw new RejectedExecutionException();
            });
    assertEquals(Refusal.Plain.CLOSED, onlyRefusal(Refusal.Plain.class, desk.write(addLine("x"))));
    assertInstanceOf(Preview.Refused.class, desk.coordinator.dryRun(addLine("x")).join());
    assertUntouched();
  }

  @Test
  void nothingIsWrittenAfterTheEnd() throws FileOpsException {
    StepExecutor executor = new StepExecutor();
    Desk desk = new Desk(ops, 1, SyntaxResolver.DEFAULTS, WritePolicy.ALWAYS, executor);
    CompletableFuture<WriteResult> before = desk.coordinator.submit(addLine("added"));
    CompletableFuture<Void> end = desk.coordinator.shutDown();
    assertEquals(Refusal.Plain.CLOSED, onlyRefusal(Refusal.Plain.class, desk.write(addLine("x"))));

    executor.runAll();

    assertInstanceOf(Written.class, before.join());
    assertTrue(end.isDone());
    assertEquals(NEW, text(memory, FILE));
  }

  // Names cannot hold content, and nothing shows any.

  @Test
  void namesAndKeysCannotHoldContent() {
    Operation none = base -> new Outcome.NoChange();
    for (String wrong : List.of("", "Set title", "é", "a".repeat(65), "a\n")) {
      assertThrows(IllegalArgumentException.class, () -> WriteRequest.wholeFile(wrong, FILE, none));
    }
    assertThrows(IllegalArgumentException.class, () -> new Outcome.Refused("My title"));
    assertThrows(IllegalArgumentException.class, () -> new Reason("My title", ""));
  }

  @Test
  void policyThatObjectsSaysWhy() {
    assertThrows(IllegalArgumentException.class, () -> new WritePolicy.Answer.Warn(List.of()));
    assertThrows(IllegalArgumentException.class, () -> new WritePolicy.Answer.Refuse(List.of()));
  }

  @Test
  void nothingShowsContent() {
    memory.putFile(FILE, bytes("* secret\nsecret\n"));
    Desk desk = desk();
    WriteRequest request = addLine(FILE, "* secret\nsecret\n", 0, "secret");
    faults.set(Action.FAIL_WITHOUT_EFFECT, on(Kind.FORCE_DIRECTORY, ORG));
    List<Object> all = new ArrayList<>(List.of(request, desk.write(request)));
    all.add(desk.write(request));
    faults.clear();
    all.add(desk.write(request));
    all.add(desk.write(addLine(FILE, "* secret\nsecret\nsecret\n", 0, "secret")));
    all.add(desk.write(whole(TextEdit.insert(0, "* secret\n"))));
    all.add(desk.coordinator.dryRun(whole(TextEdit.insert(0, "* secret\n"))).join());
    WriteResult wrongPlan = desk.write(whole(TextEdit.insert(1_000, "secret")));
    onlyRefusal(Refusal.PlanDoesNotFit.class, wrongPlan);
    all.add(wrongPlan);
    all.add(desk.coordinator.started().join());
    faults.interleave(() -> memory.putFile(FILE, bytes("* secret\nother\n")), on(Kind.FORCE, ORG));
    all.add(desk.write(addLine(FILE, "* secret\nsecret\nsecret\nsecret\n", 0, "secret")));
    assertInstanceOf(ChangedOnDisk.class, all.getLast());
    for (Object one : all) {
      assertFalse(one.toString().contains("secret"), one::toString);
    }
  }
}
