package orgami.engine.write;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.engine.operations.AddNote;
import orgami.engine.operations.ClockCancel;
import orgami.engine.operations.ClockIn;
import orgami.engine.operations.ClockOut;
import orgami.engine.operations.DeleteProperty;
import orgami.engine.operations.EnsureIds;
import orgami.engine.operations.InTurn;
import orgami.engine.operations.MoveTimestamp;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.PropertyHolder;
import orgami.engine.operations.Refusal;
import orgami.engine.operations.RemoveDate;
import orgami.engine.operations.ReplaceBody;
import orgami.engine.operations.SetDate;
import orgami.engine.operations.SetPriority;
import orgami.engine.operations.SetProperty;
import orgami.engine.operations.SetState;
import orgami.engine.operations.SetStateWithProperties;
import orgami.engine.operations.SetTags;
import orgami.engine.operations.SetTitle;
import orgami.engine.operations.SetWarning;
import orgami.engine.operations.Situation;
import orgami.engine.operations.ToggleArchiveTag;
import orgami.engine.operations.ToggleCheckbox;
import orgami.engine.operations.ToggleOrdered;
import orgami.engine.operations.WithIdentifiers;
import orgami.engine.preferences.IdPreferences;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.Settings;
import orgami.engine.settings.SettingsReader;
import orgami.orgcore.tree.Document;
import orgami.store.EntryRef;
import orgami.store.GateTarget;
import orgami.store.GateTarget.Extent;
import orgami.store.Operation.Base;
import orgami.store.PortableName;
import orgami.store.WriteCoordinator;
import orgami.store.WriteRequest;
import orgami.store.WriteTarget;

/**
 * Makes the requests that carry an {@link Operation} to the {@link WriteCoordinator}.
 *
 * <p>The operation is planned on the file as the coordinator reads it, never on what is displayed.
 * The entry is found there again by its {@link EntryRef}.
 *
 * <p>The workspace of the coordinator must parse its files with {@link SettingsReader#syntax} and
 * the same preferences. When they change, make another object of this class. A request that was
 * made with others is refused if the file would be read differently.
 *
 * <p>Immutable; it may be used by several threads if the clock may.
 */
public final class OperationRequests {
  /**
   * The operation wants an answer. Ask {@link #question} first; the file may have changed since.
   */
  public static final String NEEDS_INPUT = "operation.needs-input";

  /** The coordinator has read the file with other task keywords than the preferences give. */
  public static final String SETTINGS_CHANGED = "operation.settings-changed";

  private static final String ENTRY = "operation.entry-";

  private final Preferences preferences;
  private final SettingsReader reader;
  private final Clock clock;
  private final Optional<EntryIdentifiers> identifiers;

  /**
   * Makes requests that give no identifier but those of the operations.
   *
   * @param clock gives the time that operations record, in the time zone of the user
   */
  public OperationRequests(Preferences preferences, Clock clock) {
    this(preferences, clock, Optional.empty());
  }

  /**
   * Makes requests that also give the identifiers that {@code ids.ensure} wants (DEC-028).
   *
   * @param identifiers makes them
   */
  public OperationRequests(Preferences preferences, Clock clock, EntryIdentifiers identifiers) {
    this(preferences, clock, Optional.of(identifiers));
  }

  private OperationRequests(
      Preferences preferences, Clock clock, Optional<EntryIdentifiers> identifiers) {
    this.identifiers = identifiers;
    this.preferences = Objects.requireNonNull(preferences);
    this.reader = new SettingsReader(preferences);
    this.clock = Objects.requireNonNull(clock);
  }

  /**
   * Returns what the user must answer before the operation can be submitted; empty if nothing.
   * Writes nothing and may be called on any thread. The answer goes into another operation, such as
   * one with a note.
   *
   * @param file as displayed
   * @param entry its place in {@code Document.allEntries}; empty for the file itself
   */
  public Optional<Outcome.Question> question(Operation operation, OrgFile file, OptionalInt entry) {
    return operation.plan(new Situation(file, entry, preferences, now()))
            instanceof Outcome.NeedsInput(Outcome.Question question)
        ? Optional.of(question)
        : Optional.empty();
  }

  /**
   * Makes the request of an operation on an entry. The clock is read here, once: the same request
   * always gives the same plan for the same text, and records the same time if it is submitted
   * again.
   *
   * @param file absolute path, as in the workspace
   * @param entry captured when the user acted
   * @throws IllegalArgumentException if the operation writes archives and does not reach the whole
   *     file
   */
  public WriteRequest onEntry(Operation operation, Path file, EntryRef entry) {
    return onEntry(operation, file, entry, now());
  }

  private WriteRequest onEntry(Operation asked, Path file, EntryRef entry, LocalDateTime now) {
    Objects.requireNonNull(entry);
    Operation operation = identified(asked, file, Optional.of(entry));
    WriteTarget target =
        switch (operation.reach()) {
          case ENTRY -> new WriteTarget.Entry(entry, Extent.ENTRY);
          case SUBTREE -> new WriteTarget.Entry(entry, Extent.SUBTREE);
          case WHOLE_FILE -> new WriteTarget.WholeFile(operation.writesArchives());
        };
    requireWholeFileForArchives(operation);
    return request(operation, file, target, Optional.of(entry), now);
  }

  /**
   * Two changes of different files that go together.
   *
   * @param first for {@link WriteCoordinator#submitPair}, as the second
   */
  public record Pair(WriteRequest first, WriteRequest second) {
    public Pair {
      Objects.requireNonNull(first);
      Objects.requireNonNull(second);
    }
  }

  /**
   * Makes the requests that start a clock on an entry when one runs in another file. That one stops
   * first, so that never two run: nothing is written if one of the changes is refused beforehand,
   * and if only the second then fails, no clock runs. Both record the same time.
   *
   * <p>In one file it is one change: {@link #onEntry} with {@link ClockIn}. To stop the clock may
   * need a note: ask {@link #question} with {@link ClockIn.Answer#operation} before. So may the
   * state that the preferences give with the start: ask it with {@link ClockIn}.
   *
   * @param answer what becomes of the clock that runs
   * @param runningFile the file of that clock
   * @param running the entry that has it
   * @param note that of the entry whose clock starts
   * @throws IllegalArgumentException if the answer is missing, or if both entries are in one file
   */
  public Pair switchingClock(
      ClockIn.Answer answer,
      Path runningFile,
      EntryRef running,
      Path file,
      EntryRef entry,
      NoteInput note) {
    Operation stop =
        answer.operation().orElseThrow(() -> new IllegalArgumentException("the clock that runs"));
    if (runningFile.equals(file)) {
      throw new IllegalArgumentException("one file");
    }
    LocalDateTime now = now();
    return new Pair(
        onEntry(stop, runningFile, running, now),
        onEntry(new ClockIn(new ClockIn.Answer.Unasked(), note), file, entry, now));
  }

  /** As the other one, without a note for the entry whose clock starts. */
  public Pair switchingClock(
      ClockIn.Answer answer, Path runningFile, EntryRef running, Path file, EntryRef entry) {
    return switchingClock(answer, runningFile, running, file, entry, new NoteInput.Unasked());
  }

  /**
   * Makes the request of an operation on a file, without any entry.
   *
   * @throws IllegalArgumentException if the operation reaches an entry only
   */
  public WriteRequest onFile(Operation asked, Path file) {
    requireWholeFile(asked);
    Operation operation = identified(asked, file, Optional.empty());
    return request(
        operation,
        file,
        new WriteTarget.WholeFile(operation.writesArchives()),
        Optional.empty(),
        now());
  }

  /**
   * Makes the request of an operation on a file that changes several of its entries. With {@code
   * ids.ensure = "touched"} each of those gets an identifier too, unless the file has more entries
   * without one by then.
   *
   * @param shown the file as displayed
   * @throws IllegalArgumentException if the operation reaches an entry only
   */
  public WriteRequest onEntriesOf(Operation operation, Path file, Document shown) {
    int missing = EnsureIds.missing(shown);
    return onFile(
        identifiers
            .filter(_ -> preferences.ids().ensure() == IdPreferences.Ensure.TOUCHED && missing > 0)
            .<Operation>map(ids ->
                new WithIdentifiers(
                    operation, WithIdentifiers.Scope.CHANGED_ENTRIES, ids.next(missing)))
            .orElse(operation),
        file);
  }

  /**
   * Makes the request of an operation that writes the first text of a file. The operation gets a
   * file without any text. The coordinator refuses if the file exists by then, or if its directory
   * does not. It never undoes the creation of a file.
   *
   * <p>It is refused if Windows, macOS and Linux do not all take the name. An archive may have any
   * name that this system takes, as Emacs gives it.
   *
   * <p>Whether a file exists is for the caller to know: {@link #onFile} refuses one that does not.
   *
   * @throws IllegalArgumentException if the operation reaches an entry only
   */
  public WriteRequest creating(Operation operation, Path file) {
    requireWholeFile(operation);
    if (!operation.writesArchives()
        && PortableName.problem(file.getFileName().toString()).isPresent()) {
      return new WriteRequest(
          operation.name(),
          file,
          new WriteTarget.NewFile(false),
          _ -> refused(Refusal.NAME_NOT_PORTABLE.key()),
          false);
    }
    return request(
        operation,
        file,
        new WriteTarget.NewFile(operation.writesArchives()),
        Optional.empty(),
        now());
  }

  /**
   * Makes the request that gives an identifier to every entry of a file that has none, after a
   * write of that file; nothing unless {@code ids.ensure} is {@code file} and there is one. It is a
   * change of its own (plan/SAFETY.md §10).
   *
   * @param document the file as it was read after the write
   */
  public Optional<WriteRequest> completing(Path file, Document document) {
    if (preferences.ids().ensure() != IdPreferences.Ensure.FILE) {
      return Optional.empty();
    }
    int missing = EnsureIds.missing(document);
    return identifiers
        .filter(_ -> missing > 0)
        .map(ids -> onFile(new EnsureIds(ids.next(missing)), file));
  }

  /**
   * Adds what {@code ids.ensure} wants to a change. With {@code file} it comes after the write, see
   * {@link #completing}.
   */
  private Operation identified(Operation operation, Path file, Optional<EntryRef> entry) {
    IdPreferences.Ensure ensure = preferences.ids().ensure();
    if (identifiers.isEmpty()
        || ensure != IdPreferences.Ensure.CREATED && ensure != IdPreferences.Ensure.TOUCHED) {
      return operation;
    }
    EntryIdentifiers ids = identifiers.get();
    boolean touched = ensure == IdPreferences.Ensure.TOUCHED;
    return switch (operation) {
      case ReplaceBody body ->
          new WithIdentifiers(
              body,
              touched ? WithIdentifiers.Scope.CHANGED_ENTRIES : WithIdentifiers.Scope.NEW_HEADINGS,
              ids.next(headings(body.after()) + 1));
      case InTurn(String kind, List<InTurn.Step> steps) when touched ->
          new InTurn(
              kind,
              steps.stream()
                  .map(step ->
                      new InTurn.Step(
                          step.entry(), identified(step.operation(), file, step.entry())))
                  .toList());
      // The clock that this one stops is of another entry.
      case ClockIn clock when touched && clock.reach() == Operation.Reach.WHOLE_FILE ->
          new WithIdentifiers(clock, WithIdentifiers.Scope.CHANGED_ENTRIES, ids.next(2));
      // An entry that is found by its identifier has one.
      case Operation change
          when touched
              && isChangeOfEntry(change)
              && entry.isPresent()
              && entry.get().reference() instanceof GateTarget.Reference.ByContent ->
          new WithIdentifiers(
              change, WithIdentifiers.Scope.ENTRY, List.of(ids.of(file, entry.get())));
      default -> operation;
    };
  }

  /**
   * Whether an operation changes what the entry says. One that moves, copies or removes entries, or
   * changes their level, leaves them as they are.
   */
  private static boolean isChangeOfEntry(Operation operation) {
    return switch (operation) {
      case SetState _,
          SetStateWithProperties _,
          SetPriority _,
          SetTags _,
          SetTitle _,
          SetDate _,
          RemoveDate _,
          SetWarning _,
          MoveTimestamp _,
          AddNote _,
          ToggleArchiveTag _,
          ToggleOrdered _,
          ClockIn _,
          ClockOut _,
          ClockCancel _ ->
          true;
      case ToggleCheckbox toggle -> toggle.reach() == Operation.Reach.ENTRY;
      case SetProperty set -> set.holder() == PropertyHolder.ENTRY;
      // Whoever removes the identifier does not want another one.
      case DeleteProperty delete ->
          delete.holder() == PropertyHolder.ENTRY && !delete.key().equalsIgnoreCase("ID");
      default -> false;
    };
  }

  /** Returns how many headings a text may have at most. */
  private static int headings(String text) {
    return (int) text.lines().filter(line -> line.startsWith("*")).count();
  }

  private static void requireWholeFile(Operation operation) {
    if (operation.reach() != Operation.Reach.WHOLE_FILE) {
      throw new IllegalArgumentException(operation.name() + " needs an entry");
    }
  }

  private static void requireWholeFileForArchives(Operation operation) {
    if (operation.writesArchives()) {
      requireWholeFile(operation);
    }
  }

  private WriteRequest request(
      Operation operation,
      Path file,
      WriteTarget target,
      Optional<EntryRef> entry,
      LocalDateTime now) {
    return new WriteRequest(
        operation.name(), file, target, base -> plan(operation, base, entry, now), false);
  }

  private LocalDateTime now() {
    return LocalDateTime.now(clock);
  }

  private orgami.store.Operation.Outcome plan(
      Operation operation, Base base, Optional<EntryRef> ref, LocalDateTime now) {
    Document document = base.text().document();
    Settings settings = reader.settings(document);
    if (!settings.syntax().equals(base.text().settings())) {
      return refused(SETTINGS_CHANGED);
    }
    OptionalInt entry = base.entry();
    if (entry.isEmpty() && ref.isPresent()) {
      // The store looks for no entry when the whole file may change; the operation has one.
      switch (ref.get().resolve(document)) {
        case EntryRef.Resolution.Found(int found) -> entry = OptionalInt.of(found);
        case EntryRef.Resolution.Failure failure -> {
          return refused(ENTRY + failure.name().toLowerCase(Locale.ROOT).replace('_', '-'));
        }
      }
    }
    OrgFile file = new OrgFile(base.file(), document, settings);
    return switch (operation.plan(new Situation(file, entry, preferences, now))) {
      case Outcome.Planned planned -> new orgami.store.Operation.Outcome.Change(planned.plan());
      case Outcome.NoChange _ -> new orgami.store.Operation.Outcome.NoChange();
      case Outcome.NeedsInput _ -> refused(NEEDS_INPUT);
      case Outcome.Refused refused -> refused(refused.reason().key());
    };
  }

  private static orgami.store.Operation.Outcome refused(String key) {
    return new orgami.store.Operation.Outcome.Refused(key);
  }
}
