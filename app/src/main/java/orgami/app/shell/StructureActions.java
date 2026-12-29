package orgami.app.shell;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import orgami.app.command.CommandId;
import orgami.app.command.Commands;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.RefileSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.CapturePlace;
import orgami.app.model.RefileTargets;
import orgami.app.model.RefileTargets.Target;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.views.InspectorPane;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.Change;
import orgami.app.write.ClockChanges;
import orgami.app.write.Outcome;
import orgami.app.write.PairOutcome;
import orgami.app.write.SelectedEntry;
import orgami.app.write.StructureChanges;
import orgami.app.write.StructureChanges.Move;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.operations.DeleteSubtree;
import orgami.engine.operations.Demote;
import orgami.engine.operations.MoveSubtree;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.operations.Promote;
import orgami.engine.operations.ToggleArchiveTag;
import orgami.engine.write.OperationRequests;
import orgami.engine.write.OperationRequests.Pair;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.OrgText;
import orgami.store.WriteResult;

/**
 * Puts the selected entry elsewhere, with those it contains: under another heading, in the archive,
 * past its neighbours, at another level, or away. One entry at a time.
 *
 * <p>Each command starts once every change that is on its way has ended, and looks at the files
 * again after each question. What goes from one file to another is two changes that go together:
 * the text is added first, then removed. Used on the JavaFX Application Thread.
 */
final class StructureActions {
  /** The commands that put an entry in another place, as menus group them. */
  static final List<CommandId> FILING =
      List.of(CommandId.REFILE, CommandId.ARCHIVE, CommandId.TOGGLE_ARCHIVE_TAG);

  /** Those that move it among its neighbours. */
  static final List<CommandId> PLACE =
      List.of(CommandId.MOVE_UP, CommandId.MOVE_DOWN, CommandId.PROMOTE, CommandId.DEMOTE);

  static final List<CommandId> REMOVAL = List.of(CommandId.DELETE_ENTRY);

  private static final Log LOG = Log.of(StructureActions.class);

  private final MainWindow window;
  private final Session session;
  private final Writer writer;
  private final Messages messages;
  private final EntryActions actions;
  private final ObservableValue<List<EntryInfo>> selected;
  private final Supplier<AgendaListView> rows;
  private final ObjIntConsumer<Path> follow;
  private final Background.Slot looking;

  /** Where entries went last, the latest first; forgotten when the application ends. */
  private final Deque<CapturePlace> recent = new ArrayDeque<>();

  /** Whether an entry is on its way: another one waits for the end of it. */
  private final BooleanProperty busy = new SimpleBooleanProperty();

  /**
   * @param selected the entries that the commands are for
   * @param inList whether they are selected in a list, and not open in the editor
   * @param rows the list or the outline in sight
   * @param follow shows the entry that has a place of the text of a file, if that file is in sight
   */
  StructureActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      ObservableValue<List<EntryInfo>> selected,
      ObservableBooleanValue inList,
      Supplier<AgendaListView> rows,
      ObjIntConsumer<Path> follow) {
    this.window = window;
    this.session = session;
    this.writer = session.writer();
    this.messages = messages;
    this.actions = actions;
    this.selected = selected;
    this.rows = rows;
    this.follow = follow;
    this.looking = background.slot();

    BooleanBinding free = actions.available().and(busy.not()).and(inList);
    on(CommandId.REFILE, free, _ -> true, "no-entry", this::refile);
    on(CommandId.ARCHIVE, free, _ -> true, "no-entry", (entry, over) -> archive(entry, over));
    on(
        CommandId.TOGGLE_ARCHIVE_TAG,
        free,
        _ -> true,
        "no-entry",
        inPlace(new ToggleArchiveTag(), SelectedEntry::index));
    on(CommandId.DELETE_ENTRY, free, _ -> true, "no-entry", this::delete);
    on(CommandId.MOVE_UP, free, entry -> isPast(entry, false), "move-up", past(false));
    on(CommandId.MOVE_DOWN, free, entry -> isPast(entry, true), "move-down", past(true));
    on(
        CommandId.PROMOTE,
        free,
        entry -> entry.entry().level() > 1,
        "promote",
        inPlace(new Promote(true), SelectedEntry::index));
    on(
        CommandId.DEMOTE,
        free,
        _ -> true,
        "no-entry",
        inPlace(new Demote(true), SelectedEntry::index));
    window
        .commands()
        .on(
            CommandId.TAGS,
            this::editTags,
            actions.available().and(whenSelected(this::isWritable)),
            messages.text("palette.reason.no-tags"));
  }

  private void on(
      CommandId id,
      BooleanBinding free,
      Predicate<EntryInfo> condition,
      String reason,
      BiConsumer<SelectedEntry, Runnable> work) {
    Commands commands = window.commands();
    commands.on(
        id,
        () -> begin(selected.getValue().getFirst(), work),
        free.and(whenSelected(condition)),
        messages.text("palette.reason." + reason));
  }

  private BooleanBinding whenSelected(Predicate<EntryInfo> condition) {
    return Bindings.createBooleanBinding(
        () -> selected.getValue().size() == 1 && condition.test(selected.getValue().getFirst()),
        selected);
  }

  private static boolean isPast(EntryInfo entry, boolean next) {
    return StructureChanges.placePast(entry, next).isPresent();
  }

  private SessionState state() {
    return session.stateProperty().get();
  }

  /**
   * Does something with an entry once every other change has ended.
   *
   * @param work receives the entry as the files then have it, and what it must run once it is over
   */
  private void begin(EntryInfo shown, BiConsumer<SelectedEntry, Runnable> work) {
    actions.whenSettled(
        shown,
        settled -> {
          if (busy.get()) {
            // Both were asked for while the inspector had a change on its way.
            return;
          }
          busy.set(true);
          writer.alone(release -> {
            Runnable over =
                () -> {
                  release.run();
                  busy.set(false);
                };
            look(settled, new SelectedEntry(shown), over, entry -> work.accept(entry, over));
          });
        });
  }

  /** Reads what the files have now. */
  private void look(
      SelectedEntry entry, SelectedEntry shown, Runnable over, Consumer<SelectedEntry> next) {
    SessionState now = state();
    inBackground(() -> ClockChanges.now(now.content().index(), entry, shown), over, next);
  }

  private <T> void inBackground(Callable<T> work, Runnable over, Consumer<T> next) {
    looking.submit(
        work,
        next,
        failure -> {
          // Its message may hold a text of a file.
          LOG.error("An entry could not be moved: {0}", LogValue.type(failure));
          over.run();
        });
  }

  // --- In its place ----------------------------------------------------------

  private BiConsumer<SelectedEntry, Runnable> past(boolean next) {
    return inPlace(
        new MoveSubtree(next ? 1 : -1),
        entry -> StructureChanges.placePast(entry.info(), next).orElse(entry.index()));
  }

  /**
   * @param place where the entry is among those of the file after the change
   */
  private BiConsumer<SelectedEntry, Runnable> inPlace(
      Operation operation, ToIntFunction<SelectedEntry> place) {
    return (entry, over) ->
        actions.submit(
            List.of(Change.of(entry, operation)),
            outcomes -> {
              written(outcomes)
                  .flatMap(written -> offset(written, place.applyAsInt(entry)))
                  .ifPresent(offset -> follow.accept(entry.path(), offset));
              over.run();
            });
  }

  private static Optional<WriteResult.Written> written(List<Outcome> outcomes) {
    return outcomes.getLast() instanceof Outcome.Finished finished
            && finished.result() instanceof WriteResult.Written written
        ? Optional.of(written)
        : Optional.empty();
  }

  private static Optional<Integer> offset(WriteResult.Written written, int entry) {
    return written.snapshot().content() instanceof OrgText text
            && entry < text.document().allEntries().size()
        ? Optional.of(text.document().allEntries().get(entry).span().start())
        : Optional.empty();
  }

  // --- Away ------------------------------------------------------------------

  /** What is not in the files after all stays selected. */
  private void leave(SelectedEntry entry, Consumer<Runnable> change) {
    AgendaListView list = rows.get();
    // A refusal may be overridden once something else is selected.
    if (selected.getValue().stream()
        .map(SelectedEntry::new)
        .anyMatch(
            one -> one.path().equals(entry.path()) && StructureChanges.isSameText(one, entry))) {
      list.leaveSelected();
    }
    change.accept(list::keepSelected);
  }

  private void delete(SelectedEntry entry, Runnable over) {
    int contained = StructureChanges.contained(entry);
    actions.<Boolean>open(
        yes -> {
          if (!yes) {
            over.run();
            return;
          }
          look(
              entry,
              entry,
              over,
              now -> {
                // Nothing goes away that was not there when the user said yes.
                if (StructureChanges.isSameText(entry, now)) {
                  removeFrom(now, Change.of(now, new DeleteSubtree()), over);
                } else {
                  delete(now, over);
                }
              });
        },
        answer ->
            new ConfirmSheet(
                messages.text("delete.title"),
                title(entry),
                contained == 0
                    ? messages.text("delete.alone")
                    : messages.count("delete.with", contained),
                messages.text("delete.yes"),
                messages.text("note.cancel"),
                answer));
  }

  private void removeFrom(SelectedEntry entry, Change change, Runnable over) {
    leave(
        entry,
        stay ->
            actions.submit(
                List.of(change),
                outcomes -> {
                  if (written(outcomes).isEmpty()) {
                    stay.run();
                  }
                  over.run();
                }));
  }

  private void archive(SelectedEntry entry, Runnable over) {
    archive(entry, Optional.empty(), over);
  }

  /**
   * @param agreed the file that the user has agreed to create
   */
  private void archive(SelectedEntry entry, Optional<Path> agreed, Runnable over) {
    inBackground(
        () -> StructureChanges.archive(entry, session.home(), Files::exists),
        over,
        move -> {
          if (move instanceof Move.ToAnotherFile(Path to, boolean creates, _)
              && creates
              && agreed.filter(to::equals).isEmpty()) {
            confirmNewArchive(entry, to, over);
          } else {
            submit(entry, move, over);
          }
        });
  }

  /** Nothing takes back the first entry of an archive (plan/DECISIONS.md, DEC-038). */
  private void confirmNewArchive(SelectedEntry entry, Path archive, Runnable over) {
    actions.<Boolean>open(
        yes -> {
          if (yes) {
            look(entry, entry, over, now -> archive(now, Optional.of(archive), over));
          } else {
            over.run();
          }
        },
        answer ->
            new ConfirmSheet(
                messages.text("archive.new.title"),
                title(entry),
                messages.text("archive.new.text", archive.getFileName()),
                messages.text("archive.new.yes"),
                messages.text("note.cancel"),
                answer));
  }

  private void refile(SelectedEntry entry, Runnable over) {
    SessionState now = state();
    inBackground(
        () -> RefileTargets.of(now.content(), now.preferences().refile(), entry),
        over,
        targets ->
            actions.<Optional<Target>>open(
                chosen -> {
                  if (chosen.isEmpty()) {
                    over.run();
                  } else {
                    refile(entry, chosen.get(), over);
                  }
                },
                answer ->
                    new RefileSheet(messages, title(entry), targets, List.copyOf(recent), answer)));
  }

  private void refile(SelectedEntry entry, Target target, Runnable over) {
    remember(target.place());
    SelectedEntry chosen = new SelectedEntry(target.heading());
    look(
        entry,
        entry,
        over,
        now ->
            look(
                chosen,
                chosen,
                over,
                heading -> {
                  if (now.path().equals(heading.path())) {
                    submit(
                        now, StructureChanges.refile(now, heading, new NoteInput.Unasked()), over);
                  } else {
                    askNote(now, heading, over);
                  }
                }));
  }

  private void remember(CapturePlace place) {
    recent.remove(place);
    recent.addFirst(place);
    if (recent.size() > RefileTargets.REMEMBERED) {
      recent.removeLast();
    }
  }

  /** Asks for the note that the file of the heading wants, if it does. */
  private void askNote(SelectedEntry entry, SelectedEntry heading, Runnable over) {
    OperationRequests requests = new OperationRequests(state().preferences(), session.clock());
    inBackground(
        () ->
            requests.question(
                StructureChanges.adding(entry, heading, new NoteInput.Unasked()),
                heading.file(),
                OptionalInt.of(heading.index())),
        over,
        question -> {
          if (question.isEmpty()) {
            submit(entry, StructureChanges.refile(entry, heading, new NoteInput.Unasked()), over);
            return;
          }
          actions.askNote(
              Question.REFILE_NOTE,
              entry,
              note -> {
                if (note.isEmpty()) {
                  over.run();
                } else {
                  submit(entry, StructureChanges.refile(entry, heading, note.get()), over);
                }
              });
        });
  }

  private void submit(SelectedEntry entry, Move move, Runnable over) {
    switch (move) {
      case Move.InOneFile(Change change) -> removeFrom(entry, change, over);
      case Move.ToAnotherFile files -> submitPair(entry, files, files.maker(), over);
    }
  }

  private void submitPair(
      SelectedEntry entry,
      Move.ToAnotherFile move,
      Function<OperationRequests, Pair> maker,
      Runnable over) {
    boolean rehearsed = state().preferences().safety().dryRun();
    leave(
        entry,
        stay ->
            writer.submitPair(
                entry.path(),
                maker,
                outcome -> {
                  if (rehearsed || !(outcome instanceof PairOutcome.Made)) {
                    stay.run();
                  }
                  tell(outcome, entry, move);
                  over.run();
                }));
  }

  // --- The tags --------------------------------------------------------------

  private boolean isWritable(EntryInfo entry) {
    return Optional.ofNullable(state().content().files().get(entry.file().path()))
        .filter(file -> file.readOnlyReasons().isEmpty())
        .isPresent();
  }

  private void editTags() {
    InspectorPane inspector = actions.inspector();
    if (!inspector.isInSight()) {
      window.commands().get(CommandId.TOGGLE_INSPECTOR).run();
      // What is not in sight yet cannot have the keyboard.
      window.stage().getScene().getRoot().layout();
    }
    inspector.editTags();
  }

  // --- What the window says --------------------------------------------------

  private String title(SelectedEntry entry) {
    String title = entry.info().title();
    return title.isBlank() ? messages.text("clock.untitled") : title;
  }

  private void tell(PairOutcome outcome, SelectedEntry entry, Move.ToAnotherFile move) {
    switch (outcome) {
      case PairOutcome.Made _ -> {}
      case PairOutcome.NotMade(Outcome cause, Optional<Pair> overriding) ->
          new WriteBanners(
                  messages,
                  _ -> overriding.ifPresent(pair -> submitPair(entry, move, _ -> pair, () -> {})))
              .of(cause)
              .ifPresent(window.banners()::show);
      case PairOutcome.HalfMade half -> {
        boolean uncertain = half.second().isEmpty();
        warn(
            window,
            messages.text(uncertain ? "move.half.uncertain.title" : "move.half.title"),
            messages.text(
                uncertain
                    ? "move.half.uncertain"
                    : move.creates() ? "move.half.created" : "move.half.text",
                move.to().getFileName(),
                entry.path().getFileName(),
                reason(messages, half)));
      }
    }
  }

  /** Says that an entry that went to another file is in both after an undo, or a redo. */
  static void tellHalfUndone(MainWindow window, Messages messages, PairOutcome.HalfMade half) {
    Path changed = half.first().file().getFileName();
    warn(
        window,
        messages.text(
            half.second().isEmpty() ? "move.half.uncertain.title" : "move.half-undone.title"),
        half.second()
            .map(second ->
                messages.text(
                    "move.half-undone.text",
                    changed,
                    second.file().getFileName(),
                    reason(messages, half)))
            .orElseGet(() ->
                messages.text("move.half-undone.uncertain", changed, reason(messages, half))));
  }

  private static void warn(MainWindow window, String title, String text) {
    window
        .banners()
        .show(new Banner(Banner.Tone.WARNING, title, text, Optional.empty(), List.of()));
  }

  /** Says why the second change was not made, or what is not certain of the first. */
  private static String reason(Messages messages, PairOutcome.HalfMade half) {
    return new WriteBanners(messages, _ -> {})
        .of(half.second().orElse(half.first()))
        .map(Banner::text)
        .orElse("");
  }
}
