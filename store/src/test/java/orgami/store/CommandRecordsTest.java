package orgami.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static orgami.store.Desk.APPLICATION;
import static orgami.store.Desk.FILE;
import static orgami.store.Desk.OTHER;
import static orgami.store.WriteSequence.bytes;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import orgami.store.CommandRecords.Entry;
import orgami.store.FaultyFileOps.Action;
import orgami.store.FaultyFileOps.Kind;
import orgami.store.StartUp.State;
import orgami.store.WriteCoordinator.Command;
import orgami.store.WriteCoordinator.Course;

class CommandRecordsTest {
  private static final Path RECORD = APPLICATION.resolve("commands/commands.toml");
  private static final Path JOURNAL = APPLICATION.resolve("journal");
  private static final Instant TIME = Instant.parse("2026-01-02T03:04:05.678Z");

  private final MemoryFileOps memory = Desk.drive();

  private static WriteRequest line(Path file) {
    String text = file.equals(FILE) ? Desk.OLD : Desk.OTHER_OLD;
    return Desk.addLine(file, text, 0, "added");
  }

  private static Command begin(Desk desk) {
    return desk.coordinator.command("add-line", Course.CHANGE, List.of(FILE, OTHER));
  }

  private StartUp start(long pid) {
    return new Desk(memory, pid).coordinator.started().join();
  }

  private static List<State> states(StartUp found) {
    assertEquals(1, found.stopped().size());
    return found.stopped().getFirst().files().stream().map(StartUp.FileState::state).toList();
  }

  // --- The format -------------------------------------------------------------

  @Test
  void whatIsWrittenIsReadAgain() {
    List<Entry> entries =
        List.of(
            new Entry(
                UUID.randomUUID(),
                TIME,
                "set-tags",
                Course.UNDO,
                List.of(
                    // Windows has no quotation mark and no line break in a name.
                    Path.of(Systems.POSIX ? "/org/a \"b\" \\ c.org" : "C:\\org\\a.org"),
                    Path.of(
                            Systems.POSIX
                                ? "/org/\u00e9 ] = \u007f\n[[command]].org"
                                : "/org/\u00e9 ] = \u007f[[command]].org")
                        .toAbsolutePath())),
            new Entry(UUID.randomUUID(), TIME, "clock-in", Course.REDO, List.of(FILE, FILE)));

    assertEquals(Optional.of(entries), CommandRecords.parse(bytes(CommandRecords.text(entries))));
  }

  @Test
  void whatIsNotWrittenByItIsNotGuessed() {
    Entry entry = new Entry(UUID.randomUUID(), TIME, "set-tags", Course.CHANGE, List.of(FILE));
    String text = CommandRecords.text(List.of(entry));

    for (int end = 0; end < text.length(); end++) {
      String cut = text.substring(0, end);
      assertTrue(
          CommandRecords.parse(bytes(cut)).filter(read -> !read.isEmpty()).isEmpty(),
          "cut at " + end);
    }
    for (String other :
        List.of(
            text.replace("version = 1", "version = 2"),
            text.replace("change", "other"),
            text.replace("operation", "name"),
            text + "more = 1\n")) {
      assertEquals(Optional.empty(), CommandRecords.parse(bytes(other)));
    }
    assertEquals(Optional.empty(), CommandRecords.parse(new byte[] {(byte) 0xff}));
  }

  // --- The record -------------------------------------------------------------

  @Test
  void aCommandIsOnRecordUntilItsEndWithoutAnyContent() throws FileOpsException {
    Desk desk = new Desk(memory, 1);
    Command one = begin(desk);
    Command two = begin(desk);
    String text = new String(memory.read(RECORD), StandardCharsets.UTF_8);
    assertTrue(text.contains(one.id().toString()) && text.contains(two.id().toString()));
    assertTrue(text.contains(FILE.toString().replace("\\", "\\\\")) && !text.contains("body"));

    one.end();
    text = new String(memory.read(RECORD), StandardCharsets.UTF_8);
    assertTrue(!text.contains(one.id().toString()) && text.contains(two.id().toString()));
    two.end();
    assertEquals(List.of(), memory.list(RECORD.getParent()));
  }

  @Test
  void oneWriteAloneIsNotOnRecord() throws FileOpsException {
    Desk desk = new Desk(memory, 1);
    Command command = desk.coordinator.command("add-line", Course.CHANGE, List.of(FILE));
    assertInstanceOf(WriteResult.Written.class, command.submit(line(FILE)).join());
    command.end();
    assertFalse(memory.list(APPLICATION).contains(RECORD.getParent()));
  }

  /** Nor is it one of the command that is on record, though it is the same change. */
  @Test
  void theWriteOfAnotherCommandIsNotTakenForOne() {
    Desk desk = new Desk(memory, 1);
    Command command = begin(desk);
    command.submit(line(FILE));
    desk.write(line(OTHER));

    assertEquals(List.of(State.WRITTEN, State.NOT_WRITTEN), states(start(2)));
    assertEquals(List.of(), start(3).stopped(), "told once");
  }

  @Test
  void aCommandThatWasOnlyNotEndedIsNotTold() {
    Desk desk = new Desk(memory, 1);
    Command command = begin(desk);
    command.submit(line(FILE));
    command.submit(line(OTHER));

    assertEquals(List.of(), start(2).stopped());
  }

  @Test
  void aSecondWriteOfTheSameFileMakesItWhole() {
    Desk desk = new Desk(memory, 1);
    Command command =
        desk.coordinator.command("add-line", Course.CHANGE, List.of(FILE, OTHER, FILE));
    command.submit(line(FILE));

    assertEquals(List.of(State.PARTLY_WRITTEN, State.NOT_WRITTEN), states(start(2)));
  }

  // --- What cannot be known ----------------------------------------------------

  /** Another program has written the file while the application was stopped. */
  @Test
  void aFileThatWasChangedElsewhereIsNotKnown() throws FileOpsException {
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call ->
                call.kind() == Kind.MOVE && call.paths().getLast().equals(OTHER)
                    ? Action.STOP_BEFORE
                    : Action.PASS);
    Desk desk = new Desk(ops, 1);
    Command command = begin(desk);
    command.submit(line(FILE));
    assertThrows(FaultyFileOps.Stopped.class, () -> Desk.await(command.submit(line(OTHER))));
    memory.putFile(OTHER, bytes("* Foreign\n"));

    assertEquals(List.of(State.WRITTEN, State.UNKNOWN), states(start(2)));
  }

  /** A write may have been in the part of the journal that cannot be read. */
  @Test
  void whatADamagedJournalDoesNotHaveIsNotKnown() throws FileOpsException {
    Desk desk = new Desk(memory, 1);
    Command command = begin(desk);
    command.submit(line(FILE));
    memory.append(memory.list(JOURNAL).getLast(), new byte[] {0, 1, 2});

    assertEquals(List.of(State.WRITTEN, State.UNKNOWN), states(start(2)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "version = 1\n[[command]]\n", "\u0000"})
  void aRecordThatCannotBeReadIsToldAndRemoved(String content) throws FileOpsException {
    memory.putDirectory(RECORD.getParent());
    memory.putFile(RECORD, bytes(content));
    memory.putFile(TempFileName.nextTo(RECORD), bytes("version"));

    StartUp found = start(1);
    assertEquals(Optional.of(RECORD), found.lostRecord());
    assertEquals(List.of(), found.stopped());
    assertEquals(List.of(), memory.list(RECORD.getParent()));
    assertEquals(Optional.empty(), start(2).lostRecord());
  }

  /** What could not be removed is told again, and the end of the session tries once more. */
  @Test
  void aRecordThatStaysIsToldAgain() throws FileOpsException {
    begin(new Desk(memory, 1));
    boolean[] refuses = {true};
    FaultyFileOps ops =
        new FaultyFileOps(
            memory,
            call ->
                refuses[0] && call.kind() == Kind.DELETE && call.path().equals(RECORD)
                    ? Action.FAIL_WITHOUT_EFFECT
                    : Action.PASS);
    assertEquals(1, new Desk(ops, 2).coordinator.started().join().stopped().size());
    Desk third = new Desk(ops, 3);
    assertEquals(1, third.coordinator.started().join().stopped().size());
    refuses[0] = false;
    third.coordinator.shutDown().join();
    assertEquals(List.of(), memory.list(RECORD.getParent()));
  }

  @Test
  void anInstanceThatDoesNotWriteLeavesTheRecordOfTheOther() throws FileOpsException {
    begin(new Desk(memory, 1));
    byte[] record = memory.read(RECORD);
    Desk second = new Desk(memory, 1);
    assertTrue(second.coordinator.started().join().obstacle().isPresent());
    begin(second).end();
    assertEquals(
        new String(record, StandardCharsets.UTF_8),
        new String(memory.read(RECORD), StandardCharsets.UTF_8));
  }
}
