package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.ORG;
import static orgami.store.Desk.OTHER;
import static orgami.store.Desk.addLine;
import static orgami.store.WriteSequence.bytes;
import static orgami.store.WriteSequence.text;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import orgami.orgcore.edit.EditPlan;
import orgami.orgcore.edit.FinalNewline;
import orgami.orgcore.edit.StructuralDelta;
import orgami.orgcore.edit.TextEdit;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.Operation.Outcome;
import orgami.store.StartUp.Conclusion;

/** SAFETY S12: whatever happens in a session, no line of the log holds text of a file. */
class LogTest {
  /** In every text, title, line, lock and exception below. */
  private static final String MARKER = "zqxmarker";

  private static final String CONTENT =
      "* " + MARKER + "one\n" + MARKER + "body\n* " + MARKER + "two\n";

  private final Logger logger = Logger.getLogger("orgami.store");
  private final List<String> lines = new ArrayList<>();
  private Level level;

  private final Handler handler =
      new Handler() {
        @Override
        public void publish(LogRecord entry) {
          StringWriter line = new StringWriter();
          line.append(entry.getLevel() + " " + entry.getMessage());
          line.append(Arrays.toString(entry.getParameters()));
          if (entry.getThrown() != null) {
            entry.getThrown().printStackTrace(new PrintWriter(line, true));
          }
          lines.add(line.toString());
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
      };

  @BeforeEach
  void listen() {
    level = logger.getLevel();
    logger.setLevel(Level.ALL);
    logger.addHandler(handler);
  }

  @AfterEach
  void stopListening() {
    logger.removeHandler(handler);
    logger.setLevel(level);
  }

  private static Operation throwing() {
    return base -> {
      throw new IllegalStateException(base.text().source().text());
    };
  }

  private static Operation inserting(int at) {
    return base ->
        new Outcome.Change(
            new EditPlan(
                List.of(TextEdit.insert(at, MARKER + "\n")),
                List.of(),
                StructuralDelta.of(FinalNewline.KEPT)));
  }

  @Test
  void noLineHoldsContentOrTheNameOfAHolder() throws FileOpsException {
    MemoryFileOps memory = Desk.drive();
    memory.putFile(FILE, bytes(CONTENT));
    memory.putFile(OTHER, bytes(CONTENT));
    memory.putLink(
        ORG.resolve(".#notes.org"), Systems.lockTarget(MARKER + "ann@" + MARKER + "host.7:1"));
    boolean[] unwell = {false};
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call ->
                unwell[0] && call.kind() == Kind.FORCE_DIRECTORY && call.path().equals(ORG)
                    ? Action.FAIL_WITHOUT_EFFECT
                    : Action.PASS);
    LockFiles.Machine machine =
        new LockFiles.Machine() {
          @Override
          public Optional<String> hostName() {
            return Optional.empty();
          }

          @Override
          public boolean runs(long process) {
            return false;
          }
        };
    WritePolicy warn = new EmacsPolicy(new ExternalWriters(ops, machine), WhenLocked.WARN);
    Desk desk = new Desk(ops, 1, SyntaxResolver.DEFAULTS, warn, Runnable::run);
    desk.workspace.addListener(snapshot -> {
      throw new IllegalStateException(
          snapshot.file(FILE).orElseThrow().writable().orElseThrow().source().text());
    });
    desk.workspace.refresh().join();

    WriteRequest add = addLine(OTHER, CONTENT, 0, MARKER + "added");
    desk.write(add);
    WriteResult.Written locked =
        assertInstanceOf(WriteResult.Written.class, desk.write(addLine(FILE, CONTENT, 0, MARKER)));
    assertEquals(1, locked.warnings().size());
    desk.write(add);
    desk.write(WriteRequest.wholeFile("gate", FILE, inserting(0)));
    desk.write(WriteRequest.wholeFile("misfit", FILE, inserting(1_000)));
    desk.write(WriteRequest.wholeFile("defect", FILE, throwing()));
    desk.write(WriteRequest.wholeFile("no", FILE, base -> new Outcome.Refused("not.here")));
    desk.write(WriteRequest.wholeFile("nothing", FILE, base -> new Outcome.NoChange()));
    StoredBackup first =
        assertInstanceOf(BackupList.Found.class, desk.coordinator.backups(FILE).join())
            .backups()
            .getLast();
    WriteRequest restore = desk.coordinator.compare(FILE, first).join().restore().orElseThrow();
    desk.write(restore);
    desk.write(restore);
    desk.coordinator.details(locked.undo()).join();
    Desk strict =
        new Desk(
            ops,
            2,
            SyntaxResolver.DEFAULTS,
            new EmacsPolicy(new ExternalWriters(ops, machine), WhenLocked.REFUSE),
            Runnable::run);
    strict.write(addLine(FILE, text(memory, FILE), 1, MARKER));
    unwell[0] = true;
    WriteRequest last = addLine(OTHER, text(memory, OTHER), 1, MARKER);
    assertInstanceOf(WriteResult.ReplacedNotConfirmed.class, strict.write(last));
    assertInstanceOf(WriteResult.RecoveryPending.class, strict.write(last));
    unwell[0] = false;
    StartUp next = new Desk(ops, 3).coordinator.started().join();
    assertEquals(Conclusion.WRITTEN, next.interrupted().getFirst().conclusion());

    // The log was heard: each of these is there.
    for (String expected :
        List.of(
            "add-line: written",
            "add-line: written, emacs.locked",
            "EDIT_OUTSIDE_REGIONS",
            "OUT_OF_BOUNDS",
            "defect: refused, file untouched: java.lang.IllegalStateException",
            "not.here",
            "nothing: no change",
            "restore-backup: written",
            "restore.changed-since",
            "ByPolicy emacs.locked",
            "replaced, not confirmed at FLUSH",
            "an earlier write has no conclusion",
            "a listener failed")) {
      assertTrue(lines.stream().anyMatch(line -> line.contains(expected)), expected);
    }
    for (String line : lines) {
      assertFalse(line.contains(MARKER), line);
    }
  }

  /** Without an application directory there is no journal to ask, and none is asked. */
  @Test
  void nothingIsADefectWhenTheWorkspaceCannotBeOpened() throws FileOpsException {
    MemoryFileOps memory = Desk.drive();
    memory.setPermissions(
        Desk.APPLICATION, java.nio.file.attribute.PosixFilePermissions.fromString("r-x------"));
    WriteCoordinator coordinator = new Desk(memory, 1).coordinator;
    assertEquals(Settled.NOT_RECORDED, coordinator.settle(java.util.UUID.randomUUID()).join());
    assertInstanceOf(WriteResult.Refused.class, coordinator.submit(addLine("x")).join());
    assertEquals(List.of(), lines.stream().filter(line -> line.contains("defect")).toList());
  }
}
