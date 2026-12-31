package orgami.engine.journal;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileIndex;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.notes.DailyNote;
import orgami.engine.notes.NoteWriter;
import orgami.engine.operations.CaptureEntry;
import orgami.engine.operations.CreateFile;
import orgami.engine.operations.InTurn;
import orgami.engine.operations.MovedSubtree;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome;
import orgami.engine.operations.RefileRemove;
import orgami.engine.operations.RefileRules;
import orgami.engine.operations.RefileToNote;
import orgami.engine.operations.Refusal;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.Preferences;
import orgami.engine.settings.OrgFile;
import orgami.engine.settings.SettingsReader;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.tree.Entry;
import orgami.store.EntryRef;
import orgami.store.WriteRequest;

/**
 * The command that moves tasks of earlier notes to the note of today, by refiling each of them to
 * where {@code notes.daily.entry} adds an entry. Nothing is written here: this says which writes
 * the command is made of, for whoever makes the commands of several writes.
 *
 * <p>The {@link Step}s are made in their order. Whoever makes them
 *
 * <ul>
 *   <li>tries every write of every step first, without writing, and writes nothing if one is
 *       refused;
 *   <li>submits the two writes of a step as a pair, {@code WriteCoordinator.submitPair};
 *   <li>undoes the steps from the last to the first, as one, but for the one that creates the note:
 *       orgami deletes no Org file, so the note stays, as its template made it.
 * </ul>
 *
 * <p>A task goes with the entries that it contains, and must be what was shown: a file in which one
 * has changed since refuses the whole. What else has changed in a file since is kept, as with every
 * change. Those that are in the file of the note come first; then those of other files, one file
 * after the other, each file in the order of its first task. In one file they keep the order that
 * they are given in. Immutable.
 */
public final class CarryOver {
  /** What {@link #of} answers. */
  public sealed interface Planned {
    record Ready(CarryOver command) implements Planned {}

    /** The note of today is missing, and cannot be made: there is no file to name. */
    record Refused(Refusal reason) implements Planned {}
  }

  /**
   * One write of a file.
   *
   * @param entry the one that it is about, if it is about one
   * @param creates whether there is no such file yet
   */
  public record Write(Path file, Operation operation, Optional<EntryRef> entry, boolean creates) {
    public WriteRequest request(OperationRequests requests) {
      return with(operation, requests);
    }

    /** Does the same with an object that stands for the operation, to look at what it plans. */
    public WriteRequest with(Operation other, OperationRequests requests) {
      return creates
          ? requests.creating(other, file)
          : entry
              .map(one -> requests.onEntry(other, file, one))
              .orElseGet(() -> requests.onFile(other, file));
    }

    /** Describes the kind only. */
    @Override
    public String toString() {
      return "Write[" + operation.name() + "]";
    }
  }

  /**
   * What is made together: the creation of the note, the moves inside its file, or those from one
   * other file.
   *
   * @param file that of the entries, or of the note that is created
   * @param entries how many go from there; 0 if this creates the note
   */
  public record Step(Path file, int entries, Maker maker) {
    /** Whether this only creates the note, which no undo takes back. */
    public boolean createsNote() {
      return entries == 0;
    }

    /**
     * Returns one write, or two for a pair.
     *
     * @param written the files that the steps before have written; none for a trial of all
     */
    public List<Write> writes(Collection<Path> written) {
      return maker.make(written);
    }

    /** Describes the size only. */
    @Override
    public String toString() {
      return "Step[entries=" + entries + "]";
    }
  }

  /** Makes the writes of a step, see {@link Step#writes}. */
  @FunctionalInterface
  public interface Maker {
    List<Write> make(Collection<Path> written);
  }

  private final OrgFile destination;
  private final CaptureEntry.Target target;

  /** Creates the file of the note, if there is none. */
  private final Optional<Operation> creation;

  private final List<EntryInfo> tasks;
  private final LogMode log;
  private final NoteInput note;

  private CarryOver(
      OrgFile destination,
      CaptureEntry.Target target,
      Optional<Operation> creation,
      List<EntryInfo> tasks,
      LogMode log,
      NoteInput note) {
    this.destination = destination;
    this.target = target;
    this.creation = creation;
    this.tasks = tasks;
    this.log = log;
    this.note = note;
  }

  /**
   * @param preferences those of the writer
   * @param index has the files as they were shown
   * @param roots the folders of the workspace, in the form of the paths of the index
   * @param tasks all or some of those of {@link EarlierNotes#of}, at least one, from this index
   * @param note for the record that {@code log.refile} may want; see {@link #question}
   * @throws IllegalArgumentException if there is no task, or if {@code notes.daily.mode} is off
   */
  public static Planned of(
      Preferences preferences,
      NoteWriter writer,
      WorkspaceIndex index,
      List<Path> roots,
      LocalDate today,
      List<EarlierNotes.OpenTask> tasks,
      NoteInput note) {
    if (tasks.isEmpty()) {
      throw new IllegalArgumentException("no task");
    }
    DailyNote daily =
        writer
            .daily(index, roots, today)
            .orElseThrow(() -> new IllegalArgumentException("no notes of the days"));
    Optional<Operation> creation = Optional.empty();
    Path file;
    switch (daily) {
      case DailyNote.InFile there -> file = there.file();
      case DailyNote.AtHeading there -> file = there.day().file().path();
      case DailyNote.Missing missing -> {
        file = missing.file();
        creation = Optional.of(missing.operation()).filter(_ -> missing.newFile());
      }
      case DailyNote.Refused(Refusal reason) -> {
        return new Planned.Refused(reason);
      }
    }
    OrgFile destination =
        index
            .file(file)
            .map(FileIndex::outline)
            .map(outline -> outline.file())
            .orElseGet(() -> new SettingsReader(preferences).read(file, SourceText.of("")));
    return new Planned.Ready(
        new CarryOver(
            destination,
            writer.entryTarget(today),
            creation,
            tasks.stream().map(EarlierNotes.OpenTask::entry).toList(),
            RefileRules.of(preferences).log(),
            note));
  }

  /** Returns the file of the note of today, there or not. */
  public Path destination() {
    return destination.path();
  }

  /** Whether the file of the note is to be created; its folder must be there. */
  public boolean createsFile() {
    return creation.isPresent();
  }

  /**
   * Returns what the user must answer before this can be made; empty if nothing. The answer is the
   * note of another object of this class.
   */
  public Optional<Outcome.Question> question(OperationRequests requests) {
    return requests.question(arriving(tasks, false), destination, OptionalInt.empty());
  }

  /** Returns what the command is made of, in order; at least one step. */
  public List<Step> steps() {
    Path to = destination();
    Map<Path, List<EntryInfo>> files = new LinkedHashMap<>();
    tasks.forEach(
        task -> files.computeIfAbsent(task.file().path(), _ -> new ArrayList<>()).add(task));
    List<Step> steps = new ArrayList<>();
    creation.ifPresent(operation ->
        steps.add(new Step(to, 0, _ -> List.of(new Write(to, operation, Optional.empty(), true)))));
    // First, as the file of the note is then the one that was shown.
    Optional.ofNullable(files.remove(to))
        .ifPresent(
            own -> steps.add(new Step(to, own.size(), written -> List.of(adding(own, written)))));
    files.forEach((file, moved) ->
        steps.add(
            new Step(
                file,
                moved.size(),
                written -> List.of(adding(moved, written), removing(file, moved)))));
    return List.copyOf(steps);
  }

  private Write adding(List<EntryInfo> moved, Collection<Path> written) {
    boolean creates = createsFile() && !written.contains(destination());
    return new Write(destination(), arriving(moved, !creates), Optional.empty(), creates);
  }

  /**
   * @param there whether the file of the note has its first text
   */
  private RefileToNote arriving(List<EntryInfo> moved, boolean there) {
    return new RefileToNote(
        target,
        creation
            .filter(_ -> !there)
            .filter(CreateFile.class::isInstance)
            .map(CreateFile.class::cast),
        moved.stream()
            .map(task ->
                new RefileToNote.Moved(
                    Optional.of(task)
                        .filter(one -> one.file().path().equals(destination()))
                        .map(CarryOver::reference),
                    text(task)))
            .toList(),
        log,
        note);
  }

  /** The last one of the file goes first, so that none has moved when its turn comes. */
  private static Write removing(Path file, List<EntryInfo> moved) {
    if (moved.size() == 1) {
      EntryInfo task = moved.getFirst();
      return new Write(file, new RefileRemove(text(task)), Optional.of(reference(task)), false);
    }
    List<InTurn.Step> steps =
        moved.stream()
            .sorted(
                Comparator.comparingInt((EntryInfo task) -> task.entry().span().start()).reversed())
            .map(
                task -> new InTurn.Step(Optional.of(reference(task)), new RefileRemove(text(task))))
            .toList();
    return new Write(file, new InTurn(steps), Optional.empty(), false);
  }

  private static MovedSubtree text(EntryInfo task) {
    return MovedSubtree.of(task.file(), place(task));
  }

  private static EntryRef reference(EntryInfo task) {
    return EntryRef.capture(task.file().document(), place(task));
  }

  private static int place(EntryInfo task) {
    List<Entry> all = task.file().document().allEntries();
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i) == task.entry()) {
        return i;
      }
    }
    throw new IllegalStateException("the entry is not in its file");
  }

  /** Describes the size only. */
  @Override
  public String toString() {
    return "CarryOver[tasks=" + tasks.size() + "]";
  }
}
