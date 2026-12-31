package orgami.cli.apply;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import orgami.engine.index.FileIndex;
import orgami.engine.journal.CarryOver;
import orgami.engine.journal.EarlierNotes;
import orgami.engine.notes.NoteWriter;
import orgami.engine.operations.NoteInput;
import orgami.engine.preferences.DateNames;
import orgami.engine.preferences.NotePreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.write.OperationRequests;
import orgami.store.DryRun;
import orgami.store.Preview;
import orgami.store.WriteCoordinator;
import orgami.store.WriteRequest;
import orgami.store.WriteResult;

/**
 * The operation {@code carry-over}: moves the open tasks without a date of the earlier notes to the
 * note of today, as {@link CarryOver} says. It has no reference, and writes several files.
 */
final class EarlierTasks {
  static final String WORD = "carry-over";
  static final String USAGE =
      "(no reference) [--days N] [--note TEXT | --note-file FILE | --no-note]; moves the open"
          + " tasks without a date of the notes of the N days before today (default: notes.daily.carry_over_days)"
          + " to the note of today";

  private static final int MOST_DAYS = 3660;

  /** One write of the command, and what it is asked with. */
  private record Part(Change change, Watched watched, WriteRequest request) {}

  private final OperationRequests requests;
  private final boolean despiteLock;
  private final ApplyReport report;
  private final CarryOver command;

  private EarlierTasks(
      OperationRequests requests, boolean despiteLock, ApplyReport report, CarryOver command) {
    this.requests = requests;
    this.despiteLock = despiteLock;
    this.report = report;
    this.command = command;
  }

  /** Reads the arguments that are left. Empty if there is nothing to move, which is said. */
  static Optional<EarlierTasks> read(
      Arguments arguments,
      OrgDirectory files,
      Preferences preferences,
      LocalDateTime now,
      boolean despiteLock,
      ApplyReport report) {
    int days =
        arguments
            .option("--days", EarlierTasks::days)
            .orElse(preferences.notes().daily().carryOverDays());
    NoteInput note = arguments.note();
    arguments.requireNone();
    if (preferences.notes().daily().mode() == NotePreferences.DailyMode.OFF) {
      throw Stopped.refused("the preferences want no notes of the days");
    }
    List<Path> roots = List.of(files.root());
    List<EarlierNotes.OpenTask> tasks =
        EarlierNotes.of(
            preferences.notes(),
            roots,
            files.index().files().stream().map(FileIndex::outline).toList(),
            now.toLocalDate(),
            days);
    report.line("tasks to carry over: " + tasks.size());
    if (tasks.isEmpty()) {
      return Optional.empty();
    }
    NoteWriter writer =
        new NoteWriter(
            preferences, () -> OperationTable.newIdentifier(preferences), now, DateNames.ENGLISH);
    CarryOver.Planned planned =
        CarryOver.of(preferences, writer, files.index(), roots, now.toLocalDate(), tasks, note);
    CarryOver command =
        switch (planned) {
          case CarryOver.Planned.Ready(CarryOver ready) -> ready;
          case CarryOver.Planned.Refused(var reason) -> throw Stopped.refused(reason.toString());
        };
    // One time for the whole command, whatever the time zone does.
    Clock clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    return Optional.of(
        new EarlierTasks(new OperationRequests(preferences, clock), despiteLock, report, command));
  }

  private static int days(String value) {
    int days = Integer.parseInt(value);
    if (days < 1 || days > MOST_DAYS) {
      throw new IllegalArgumentException("not a number of days");
    }
    return days;
  }

  private List<Part> parts(CarryOver.Step step, Set<Path> written) {
    List<Part> parts = new ArrayList<>();
    for (CarryOver.Write write : step.writes(written)) {
      Watched watched = new Watched(write.operation());
      WriteRequest request = write.with(watched, requests);
      parts.add(
          new Part(
              Change.of(new Place(write.file(), Optional.empty(), -1), write.operation()),
              watched,
              despiteLock ? request.overridingPolicy() : request));
    }
    return parts;
  }

  /**
   * Prints what each write would do to the files as they are now. Returns whether all would be
   * done.
   */
  boolean preview(DryRun dryRun) {
    report.line("dry run: nothing is written");
    boolean all = true;
    for (CarryOver.Step step : command.steps()) {
      for (Part part : parts(step, Set.of())) {
        report.file(part.change());
        all &= report.preview(dryRun.of(part.request()), part.watched(), despiteLock);
      }
    }
    report.line(
        all ? "all would be written, in this order" : "nothing would be written: they go together");
    return all;
  }

  /** Tries all, then writes. Returns whether all was done. */
  boolean write(WriteCoordinator coordinator) {
    List<CarryOver.Step> steps = command.steps();
    List<Part> all = steps.stream().flatMap(step -> parts(step, Set.of()).stream()).toList();
    boolean possible = true;
    for (Part part : all) {
      Preview preview = coordinator.dryRun(part.request()).join();
      if (!ApplyReport.isPossible(preview, despiteLock)) {
        report.file(part.change());
        report.preview(preview, part.watched(), despiteLock);
        possible = false;
      }
    }
    if (!possible) {
      report.line("nothing was written: they go together");
      return false;
    }
    WriteCoordinator.Command writes =
        coordinator.command(
            all.getLast().request().name(),
            WriteCoordinator.Course.CHANGE,
            all.stream().map(part -> part.request().file()).toList());
    Set<Path> written = new HashSet<>();
    for (CarryOver.Step step : steps) {
      List<Part> parts = parts(step, written);
      boolean done =
          parts.size() == 1
              ? one(writes, parts.getFirst())
              : ApplyCommand.pair(
                  writes.submitPair(parts.getFirst().request(), parts.getLast().request()).join(),
                  parts.stream().map(Part::change).toList(),
                  parts.stream().map(Part::watched).toList(),
                  report);
      if (!done) {
        report.line("STOPPED HERE: what is written above stays");
        return false;
      }
      parts.forEach(part -> written.add(part.request().file()));
    }
    return true;
  }

  private boolean one(WriteCoordinator.Command writes, Part part) {
    WriteResult result = writes.submit(part.request()).join();
    report.file(part.change());
    report.result(result, part.watched());
    return result instanceof WriteResult.Written || result instanceof WriteResult.NoChange;
  }
}
