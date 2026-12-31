package orgami.app.shell;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableBooleanValue;
import javafx.beans.value.ObservableValue;
import orgami.app.command.CommandId;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ConfirmSheet;
import orgami.app.controls.FolderSheet;
import orgami.app.controls.RefileSheet;
import orgami.app.i18n.Messages;
import orgami.app.i18n.Phrases;
import orgami.app.model.Banner;
import orgami.app.model.CapturePlace;
import orgami.app.model.FileNames;
import orgami.app.model.RefileTargets;
import orgami.app.model.RefileTargets.Target;
import orgami.app.session.Session;
import orgami.app.session.SessionState;
import orgami.app.session.WorkspaceContent;
import orgami.app.views.InspectorPane;
import orgami.app.views.WriteBanners;
import orgami.app.work.Background;
import orgami.app.write.ClockChanges;
import orgami.app.write.Concern;
import orgami.app.write.Outcome;
import orgami.app.write.PairOutcome;
import orgami.app.write.Part;
import orgami.app.write.PartsOutcome;
import orgami.app.write.Prompt;
import orgami.app.write.SelectedEntry;
import orgami.app.write.StructureChanges;
import orgami.app.write.StructureChanges.Destination;
import orgami.app.write.StructureChanges.Order;
import orgami.app.write.StructureChanges.Run;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.journal.CarryOver;
import orgami.engine.operations.Demote;
import orgami.engine.operations.MoveSubtree;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Operation;
import orgami.engine.operations.Outcome.Question;
import orgami.engine.operations.Promote;
import orgami.engine.operations.RefileRules;
import orgami.engine.operations.ToggleArchiveTag;
import orgami.engine.operations.ToggleOrdered;
import orgami.engine.preferences.RefilePreferences;
import orgami.engine.write.OperationRequests;
import orgami.orgcore.tree.Entry;
import orgami.store.Log;
import orgami.store.LogValue;
import orgami.store.OrgText;
import orgami.store.WriteResult;

/**
 * Puts the selected entries elsewhere, with those they contain: under another heading, in the
 * archive, past their neighbours, at another level, or away. One command is one step to undo,
 * however many files it writes.
 *
 * <p>Each command starts once every change that is on its way has ended, and looks at the files
 * again after each question. What goes from one file to another is two changes that go together:
 * the text is added first, then removed. Used on the JavaFX Application Thread.
 */
final class StructureActions {
  /** The commands that put an entry in another place, as menus group them. */
  static final List<CommandId> FILING =
      List.of(
          CommandId.REFILE,
          CommandId.REFILE_TO_FILE,
          CommandId.ARCHIVE,
          CommandId.TOGGLE_ARCHIVE_TAG);

  /** Those that move it among its neighbours. */
  static final List<CommandId> PLACE =
      List.of(CommandId.MOVE_UP, CommandId.MOVE_DOWN, CommandId.PROMOTE, CommandId.DEMOTE);

  /** Those that change what an entry is. */
  static final List<CommandId> FIELDS =
      List.of(
          CommandId.SET_PRIORITY, CommandId.TAGS, CommandId.SET_PROPERTY, CommandId.TOGGLE_ORDERED);

  static final List<CommandId> DATES =
      List.of(
          CommandId.SCHEDULE,
          CommandId.DEADLINE,
          CommandId.REMOVE_SCHEDULED,
          CommandId.REMOVE_DEADLINE);

  static final List<CommandId> REMOVAL = List.of(CommandId.DELETE_ENTRY);

  private static final Log LOG = Log.of(StructureActions.class);

  private final MainWindow window;
  private final Session session;
  private final Writer writer;
  private final Messages messages;
  private final EntryActions actions;
  private final ObservableValue<List<EntryInfo>> selected;
  private final Supplier<Optional<AgendaListView>> rows;
  private final BiConsumer<Path, List<Integer>> follow;
  private final Background.Slot looking;

  /** Where entries went last, the latest first; forgotten when the application ends. */
  private final Deque<CapturePlace> recent = new ArrayDeque<>();

  /** Whether a command is under way: no other one starts before the end of it. */
  private final BooleanProperty busy = new SimpleBooleanProperty();

  /**
   * @param selected the entries that the commands are for
   * @param inList whether they are selected in a list, and not open in the editor
   * @param rows the list or the outline in sight, if the entries are not selected elsewhere
   * @param follow selects the entries that have some places of the text of a file, if that file is
   *     in sight
   */
  StructureActions(
      MainWindow window,
      Session session,
      Background background,
      Messages messages,
      EntryActions actions,
      ObservableValue<List<EntryInfo>> selected,
      ObservableBooleanValue inList,
      Supplier<Optional<AgendaListView>> rows,
      BiConsumer<Path, List<Integer>> follow) {
    this.window = window;
    this.session = session;
    this.writer = session.writer();
    this.messages = messages;
    this.actions = actions;
    this.selected = selected;
    this.rows = rows;
    this.follow = follow;
    this.looking = background.slot();
    writer.setOnPartlyUndone(this::tellPartlyUndone);

    BooleanBinding free = actions.available().and(busy.not()).and(inList);
    BooleanBinding any = Bindings.createBooleanBinding(() -> !entries().isEmpty(), selected);
    on(CommandId.REFILE, free.and(any), "no-entries", this::refile);
    on(CommandId.REFILE_TO_FILE, free.and(any), "no-entries", this::refileToFile);
    on(CommandId.ARCHIVE, free.and(any), "no-entries", this::archive);
    on(CommandId.TOGGLE_ARCHIVE_TAG, free.and(any), "no-entries", this::toggleTag);
    on(CommandId.TOGGLE_ORDERED, free.and(any), "no-entries", this::toggleOrdered);
    on(CommandId.DELETE_ENTRY, free.and(any), "no-entries", this::delete);
    on(CommandId.MOVE_UP, free.and(isRun(run -> run.step(false) != 0)), "move-up", past(false));
    on(CommandId.MOVE_DOWN, free.and(isRun(run -> run.step(true) != 0)), "move-down", past(true));
    // Each goes in or out of what is before it, which must have been there first.
    on(
        CommandId.PROMOTE,
        free.and(isRun(run -> run.level() > 1)),
        "promote",
        among(new Promote(true), Order.FROM_THE_END, _ -> 0));
    on(
        CommandId.DEMOTE,
        free.and(isRun(_ -> true)),
        "demote",
        among(new Demote(true), Order.FROM_THE_START, _ -> 0));
    onField(CommandId.SET_STATE, InspectorPane.Field.STATE);
    onField(CommandId.SET_PRIORITY, InspectorPane.Field.PRIORITY);
    onField(CommandId.TAGS, InspectorPane.Field.TAGS);
    onField(CommandId.SET_PROPERTY, InspectorPane.Field.PROPERTY);
    session.stateProperty().subscribe(this::followKept);
  }

  /** What the inspector changes, for one entry or for several. */
  private void onField(CommandId id, InspectorPane.Field field) {
    window
        .commands()
        .on(
            id,
            () -> edit(field),
            actions
                .available()
                .and(
                    Bindings.createBooleanBinding(
                        () -> entries().stream().anyMatch(this::isWritable), selected)),
            messages.text("palette.reason.no-tags"));
  }

  private void on(
      CommandId id,
      ObservableBooleanValue enabled,
      String reason,
      BiConsumer<List<SelectedEntry>, Runnable> work) {
    window
        .commands()
        .on(id, () -> begin(entries(), work), enabled, messages.text("palette.reason." + reason));
  }

  private List<EntryInfo> entries() {
    return selected.getValue();
  }

  private BooleanBinding isRun(Predicate<Run> condition) {
    return Bindings.createBooleanBinding(
        () -> Run.of(entries()).filter(condition).isPresent(), selected);
  }

  private SessionState state() {
    return session.stateProperty().get();
  }

  /**
   * Does something with entries once every other change has ended.
   *
   * @param work receives those that are in no other one, as the files then have them, and what it
   *     must run once it is over
   */
  private void begin(List<EntryInfo> shown, BiConsumer<List<SelectedEntry>, Runnable> work) {
    Consumer<List<SelectedEntry>> start =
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
            look(settled, shown, over, entries -> work.accept(entries, over));
          });
        };
    // The inspector only shows one that is selected alone.
    if (shown.size() == 1) {
      actions.whenSettled(shown.getFirst(), entry -> start.accept(List.of(entry)));
    } else {
      start.accept(shown.stream().map(SelectedEntry::new).toList());
    }
  }

  /**
   * Reads what the files have now.
   *
   * @param shown the same entries as a list shows them
   */
  private void look(
      List<SelectedEntry> entries,
      List<EntryInfo> shown,
      Runnable over,
      Consumer<List<SelectedEntry>> next) {
    WorkspaceIndex index = state().content().index();
    inBackground(
        () -> {
          List<EntryInfo> now = new ArrayList<>();
          for (int i = 0; i < entries.size(); i++) {
            now.add(
                ClockChanges.now(index, entries.get(i), new SelectedEntry(shown.get(i))).info());
          }
          return StructureChanges.outermost(now);
        },
        over,
        next);
  }

  private void look(
      List<SelectedEntry> entries, Runnable over, Consumer<List<SelectedEntry>> next) {
    look(entries, entries.stream().map(SelectedEntry::info).toList(), over, next);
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

  // --- In their place --------------------------------------------------------

  private void toggleTag(List<SelectedEntry> entries, Runnable over) {
    inPlace(entries, new ToggleArchiveTag(), Order.FROM_THE_START, 0, over);
  }

  private void toggleOrdered(List<SelectedEntry> entries, Runnable over) {
    inPlace(entries, new ToggleOrdered(), Order.FROM_THE_START, 0, over);
  }

  private BiConsumer<List<SelectedEntry>, Runnable> past(boolean next) {
    return among(
        new MoveSubtree(next ? 1 : -1),
        next ? Order.FROM_THE_END : Order.FROM_THE_START,
        run -> run.step(next));
  }

  /**
   * @param step by how many places the entries move in their file
   */
  private BiConsumer<List<SelectedEntry>, Runnable> among(
      Operation operation, Order order, ToIntFunction<Run> step) {
    return (entries, over) -> {
      Optional<Run> run = Run.of(entries.stream().map(SelectedEntry::info).toList());
      if (run.isEmpty()) {
        // They were neighbours when the command was enabled.
        writer.concerning(
            operation.name(),
            entries,
            concern ->
                say(
                    Banner.Tone.REFUSAL,
                    messages.text("structure.apart.title"),
                    messages.text("structure.apart.text"),
                    concern));
        over.run();
        return;
      }
      inPlace(entries, operation, order, step.applyAsInt(run.get()), over);
    };
  }

  private void inPlace(
      List<SelectedEntry> entries, Operation operation, Order order, int step, Runnable over) {
    inBackground(
        () -> StructureChanges.each(entries, _ -> operation, order),
        over,
        parts ->
            writer.concerning(
                operation.name(),
                entries,
                concern ->
                    submit(parts, concern, false, writes -> reveal(entries, step, writes), over)));
  }

  private void reveal(List<SelectedEntry> entries, int step, List<Outcome.Finished> writes) {
    for (Outcome.Finished write : writes) {
      if (write.result() instanceof WriteResult.Written written
          && written.snapshot().content() instanceof OrgText text) {
        List<Entry> all = text.document().allEntries();
        follow.accept(
            write.file(),
            entries.stream()
                .filter(entry -> entry.path().equals(write.file()))
                .map(entry -> entry.index() + step)
                .filter(index -> index >= 0 && index < all.size())
                .map(index -> all.get(index).span().start())
                .toList());
      }
    }
  }

  /** Whether a command is under way that has files to itself. */
  ObservableBooleanValue busyProperty() {
    return busy;
  }

  /**
   * Makes a change of whole files, once every other change has ended, and says what came of it.
   *
   * @param made runs if all of it was made
   */
  void submitFiles(String operation, List<Part> parts, Runnable made) {
    if (busy.get()) {
      return;
    }
    busy.set(true);
    writer.alone(release ->
        submit(
            parts,
            Concern.ofFile(operation),
            false,
            _ -> made.run(),
            () -> {
              release.run();
              busy.set(false);
            }));
  }

  /**
   * @param made receives the writes if all of them were made
   */
  private void submit(
      List<Part> parts,
      Concern concern,
      boolean overriding,
      Consumer<List<Outcome.Finished>> made,
      Runnable over) {
    writer.submitParts(
        parts,
        overriding,
        outcome -> {
          if (outcome instanceof PartsOutcome.Made(List<Outcome.Finished> writes)) {
            made.accept(writes);
          }
          tell(
              outcome,
              concern,
              // Something else may be under way by then.
              () -> writer.alone(release -> submit(parts, concern, true, made, release)));
          over.run();
        });
  }

  // --- Away ------------------------------------------------------------------

  /** What is in the files after all stays selected. */
  private void leave(
      String operation, List<SelectedEntry> entries, List<Part> parts, Runnable over) {
    writer.concerning(
        operation, entries, concern -> leave(concern, entries, parts, false, _ -> false, over));
  }

  /**
   * @param instead whether something else is done about an outcome than to say it, which then sees
   *     to {@code over}
   */
  private void leave(
      Concern concern,
      List<SelectedEntry> entries,
      List<Part> parts,
      boolean overriding,
      Predicate<PartsOutcome> instead,
      Runnable over) {
    Optional<AgendaListView> list = rows.get();
    // A refusal may be overridden once something else is selected.
    if (isSelected(entries)) {
      list.ifPresent(AgendaListView::leaveSelected);
    }
    writer.submitParts(
        parts,
        overriding,
        outcome -> {
          if (!(outcome instanceof PartsOutcome.Made)) {
            list.ifPresent(AgendaListView::keepSelected);
          }
          if (!instead.test(outcome)) {
            tell(
                outcome,
                concern,
                () ->
                    writer.alone(
                        release -> leave(concern, entries, parts, true, _ -> false, release)));
            over.run();
          }
        });
  }

  private boolean isSelected(List<SelectedEntry> entries) {
    List<SelectedEntry> now = StructureChanges.outermost(entries());
    return now.size() == entries.size()
        && IntStream.range(0, now.size())
            .allMatch(i ->
                now.get(i).path().equals(entries.get(i).path())
                    && StructureChanges.isSameText(now.get(i), entries.get(i)));
  }

  private void delete(List<SelectedEntry> entries, Runnable over) {
    int contained = entries.stream().mapToInt(StructureChanges::contained).sum();
    boolean one = entries.size() == 1;
    boolean asks =
        switch (state().preferences().edit().confirmDelete()) {
          case ALWAYS -> true;
          case WITH_CHILDREN -> !one || contained > 0;
          case NEVER -> false;
        };
    if (!asks) {
      look(entries, over, now -> deleteAgreed(entries, now, over));
      return;
    }
    String text =
        contained == 0
            ? messages.text(one ? "delete.alone" : "delete.several.alone")
            : messages.count(one ? "delete.with" : "delete.several.with", contained);
    actions.<Boolean>open(
        yes -> {
          if (!yes) {
            over.run();
            return;
          }
          look(entries, over, now -> deleteAgreed(entries, now, over));
        },
        answer ->
            new ConfirmSheet(
                one
                    ? messages.text("delete.title")
                    : messages.text("delete.several.title", messages.whole(entries.size())),
                titles(entries),
                text,
                messages.text("delete.yes"),
                messages.text("note.cancel"),
                answer));
  }

  /**
   * Deletes entries.
   *
   * @param agreed as they were when the user wanted them to go away
   * @param now as they are in the files
   */
  private void deleteAgreed(List<SelectedEntry> agreed, List<SelectedEntry> now, Runnable over) {
    // Nothing goes away that was not there when the user said yes. What is written from now on is
    // seen by the change itself.
    if (isSame(agreed, now)) {
      inBackground(
          () -> StructureChanges.delete(now),
          over,
          parts -> leave("delete-subtree", now, parts, over));
    } else {
      delete(now, over);
    }
  }

  private static boolean isSame(List<SelectedEntry> entries, List<SelectedEntry> now) {
    return now.size() == entries.size()
        && IntStream.range(0, now.size())
            .allMatch(i -> StructureChanges.isSameText(entries.get(i), now.get(i)));
  }

  private void archive(List<SelectedEntry> entries, Runnable over) {
    archive(entries, List.of(), over);
  }

  /**
   * @param agreed the files that the user has agreed to create
   */
  private void archive(List<SelectedEntry> entries, List<Path> agreed, Runnable over) {
    inBackground(
        () -> StructureChanges.archive(entries, session.home(), Files::exists),
        over,
        filing -> {
          boolean obstructed =
              filing.parts().stream().anyMatch(part -> part.obstacle().isPresent());
          if (obstructed || agreed.containsAll(filing.creates())) {
            leave("archive-in-file", entries, filing.parts(), over);
          } else {
            confirmNewArchives(entries, filing.creates(), over);
          }
        });
  }

  /** Nothing takes back the first entry of an archive (plan/DECISIONS.md, DEC-038). */
  private void confirmNewArchives(List<SelectedEntry> entries, List<Path> archives, Runnable over) {
    boolean one = entries.size() == 1;
    actions.<Boolean>open(
        yes -> {
          if (yes) {
            look(entries, over, now -> archive(now, archives, over));
          } else {
            over.run();
          }
        },
        answer ->
            new ConfirmSheet(
                one
                    ? messages.text("archive.new.title")
                    : messages.text("archive.several.title", messages.whole(entries.size())),
                titles(entries),
                messages.text(one ? "archive.new.text" : "archive.several.text", names(archives))
                    + namesElsewhere(archives),
                messages.text("archive.new.yes"),
                messages.text("note.cancel"),
                answer));
  }

  /** Emacs gives such names too: they are told, not refused, where the system takes them. */
  private String namesElsewhere(List<Path> archives) {
    return archives.stream()
        .flatMap(file -> Phrases.ofName(file, messages).stream())
        .distinct()
        .map(why -> "\n" + messages.text("archive.new.name", why))
        .collect(Collectors.joining());
  }

  /** Where entries can go, and the headings chosen before that are not there any more. */
  private record Offered(RefileTargets targets, Set<CapturePlace> gone) {}

  private void refile(List<SelectedEntry> entries, Runnable over) {
    SessionState now = state();
    List<CapturePlace> before = List.copyOf(recent);
    inBackground(
        () ->
            new Offered(
                RefileTargets.of(now.content(), now.preferences().refile(), entries),
                gone(before, now)),
        over,
        offered -> {
          forget(offered.gone(), now);
          actions.<Optional<Target>>open(
              chosen -> {
                if (chosen.isEmpty()) {
                  over.run();
                } else {
                  refile(entries, chosen.get(), over);
                }
              },
              answer ->
                  new RefileSheet(
                      messages,
                      titles(entries),
                      offered.targets(),
                      recent.stream().limit(now.preferences().refile().recentCount()).toList(),
                      answer));
        });
  }

  private void refile(List<SelectedEntry> entries, Target target, Runnable over) {
    remember(target.place());
    look(
        entries,
        over,
        now ->
            look(
                List.of(new SelectedEntry(target.heading())),
                over,
                heading -> askNote(now, Destination.under(heading.getFirst()), over)));
  }

  /**
   * Finds the headings of the last time again, or forgets them, as the preferences say. Without
   * valid preferences there is no telling.
   */
  private void followKept(SessionState now) {
    if (!(now.phase() instanceof SessionState.Ready) || now.hasInvalidPreferences()) {
      return;
    }
    if (now.preferences().refile().rememberRecent() && recent.isEmpty()) {
      recent.addAll(window.refiledProperty().get());
    }
    keepRecent(now);
  }

  /** What the state of the window keeps is never more than what the list shows first. */
  private void keepRecent(SessionState now) {
    RefilePreferences preferences = now.preferences().refile();
    window
        .refiledProperty()
        .set(
            preferences.rememberRecent()
                ? recent.stream().limit(preferences.recentCount()).toList()
                : List.of());
  }

  /** Forgets the headings that are gone, which may have been chosen long ago. */
  private void forget(Set<CapturePlace> gone, SessionState now) {
    if (now.preferences().refile().rememberRecent()) {
      recent.removeAll(gone);
      keepRecent(now);
    }
  }

  private static Set<CapturePlace> gone(List<CapturePlace> places, SessionState now) {
    return places.stream()
        .filter(place -> !place.isIn(now.content().outline(place.file())))
        .collect(Collectors.toSet());
  }

  private void remember(CapturePlace place) {
    recent.remove(place);
    recent.addFirst(place);
    if (recent.size() > RefilePreferences.MOST_RECENT) {
      recent.removeLast();
    }
    keepRecent(state());
  }

  /** Asks for the file whose first level the entries go to. */
  private void refileToFile(List<SelectedEntry> entries, Runnable over) {
    WorkspaceContent content = state().content();
    List<FolderSheet.Folder> files =
        content.files().values().stream()
            .filter(file ->
                file.readOnlyReasons().isEmpty()
                    && !StructureChanges.notAtTopOf(file.path(), entries).isEmpty())
            .map(file -> new FolderSheet.Folder(file.path(), name(file.path())))
            .toList();
    actions.<Boolean>open(
        taken -> {
          if (!taken) {
            over.run();
          }
        },
        answer ->
            new FolderSheet(
                messages,
                "refile.file",
                messages.text("refile.file.title"),
                titles(entries),
                files,
                (file, where) -> {
                  where.done();
                  refileToFile(entries, file, over);
                },
                answer));
  }

  /** Those that are at the first level of the file already stay where they are. */
  private void refileToFile(List<SelectedEntry> entries, Path file, Runnable over) {
    look(
        entries,
        over,
        now -> {
          List<SelectedEntry> moved = StructureChanges.notAtTopOf(file, now);
          Optional<FileOutline> outline = state().content().outline(file);
          if (outline.isEmpty()) {
            say(
                Banner.Tone.REFUSAL,
                messages.text("write.refused.title", name(file)),
                messages.text("write.reason.file-not-found"),
                Concern.ofFile("refile-entry"));
          }
          if (moved.isEmpty() || outline.isEmpty()) {
            over.run();
          } else {
            askNote(moved, Destination.topOf(outline.get().file()), over);
          }
        });
  }

  /** Whether a command that moves entries can start, and why not if it cannot. */
  Optional<String> obstacle() {
    return !actions.available().get()
        ? Optional.of(messages.text("palette.reason.sheet"))
        : busy.get() ? Optional.of(messages.text("refile.busy")) : Optional.empty();
  }

  /** Does what Refile to File… does once the file is chosen; see {@link #obstacle}. */
  void refileTo(List<EntryInfo> entries, Path file) {
    begin(entries, (now, over) -> refileToFile(now, file, over));
  }

  private RefileRules rules() {
    return RefileRules.of(state().preferences());
  }

  /** Asks once for the note that the file of the heading wants for each entry, if it does. */
  private void askNote(List<SelectedEntry> entries, Destination destination, Runnable over) {
    OperationRequests requests = new OperationRequests(state().preferences(), session.clock());
    inBackground(
        () ->
            requests.question(
                StructureChanges.adding(
                    entries.getFirst(), destination, rules(), new NoteInput.Unasked()),
                destination.file(),
                destination
                    .heading()
                    .map(heading -> OptionalInt.of(heading.index()))
                    .orElseGet(OptionalInt::empty)),
        over,
        question -> {
          if (question.isEmpty()) {
            refile(entries, destination, new NoteInput.Unasked(), false, over);
            return;
          }
          actions.askNote(
              Question.REFILE_NOTE,
              titles(entries),
              note -> {
                if (note.isEmpty()) {
                  over.run();
                } else {
                  refile(entries, destination, note.get(), false, over);
                }
              });
        });
  }

  private void refile(
      List<SelectedEntry> entries,
      Destination destination,
      NoteInput note,
      boolean overriding,
      Runnable over) {
    RefileRules rules = rules();
    inBackground(
        () -> StructureChanges.refile(entries, destination, rules, note),
        over,
        parts ->
            writer.concerning(
                "refile-entry",
                entries,
                concern ->
                    leave(
                        concern,
                        entries,
                        parts,
                        overriding,
                        outcome -> keepNote(entries, destination, note, outcome, over),
                        over)));
  }

  /**
   * Asks again for a note that was typed, if its change was refused.
   *
   * @return whether it does, and so sees to {@code over}
   */
  private boolean keepNote(
      List<SelectedEntry> entries,
      Destination destination,
      NoteInput note,
      PartsOutcome outcome,
      Runnable over) {
    return keepNote(
        entries,
        note,
        outcome,
        over,
        again ->
            look(
                entries,
                over,
                now ->
                    again(
                        destination,
                        over,
                        to -> refile(now, to, again.note(), again.overriding(), over))));
  }

  /**
   * @param next makes the change again with what the user has answered, and sees to {@code over}
   */
  private boolean keepNote(
      List<SelectedEntry> entries,
      NoteInput note,
      PartsOutcome outcome,
      Runnable over,
      Consumer<Prompt.Again> next) {
    if (!(outcome instanceof PartsOutcome.NotMade(List<Outcome> causes, _))
        || !causes.stream().allMatch(Outcome::isRefusal)
        || !(note instanceof NoteInput.Text typed)
        || typed.text().isBlank()) {
      return false;
    }
    // One that the user cannot decide against comes before the others.
    Outcome refused =
        causes.stream()
            .filter(cause ->
                !(cause instanceof Outcome.Finished finished) || finished.overriding().isEmpty())
            .findFirst()
            .orElse(causes.getFirst());
    actions.askAgain(
        Question.REFILE_NOTE,
        titles(entries),
        typed,
        refused,
        again -> again.ifPresentOrElse(next, over));
    return true;
  }

  /** Reads what a destination is now. */
  private void again(Destination destination, Runnable over, Consumer<Destination> next) {
    if (destination.heading().isPresent()) {
      look(
          List.of(destination.heading().get()),
          over,
          heading -> next.accept(Destination.under(heading.getFirst())));
    } else {
      // The store tells one that is gone.
      next.accept(
          state()
              .content()
              .outline(destination.path())
              .map(outline -> Destination.topOf(outline.file()))
              .orElse(destination));
    }
  }

  // --- To the note of today --------------------------------------------------

  /**
   * Moves tasks of earlier notes to the note of today, once every other change has ended, and says
   * what came of it.
   *
   * @param entries the tasks as they were shown
   * @param plan makes the command with the note that the file of today wants of what comes to it;
   *     not on the JavaFX Application Thread
   */
  void carryOver(List<SelectedEntry> entries, Function<NoteInput, CarryOver.Planned> plan) {
    if (busy.get()) {
      return;
    }
    busy.set(true);
    writer.alone(release -> {
      Runnable over =
          () -> {
            release.run();
            busy.set(false);
          };
      NoteInput unasked = new NoteInput.Unasked();
      OperationRequests requests = new OperationRequests(state().preferences(), session.clock());
      inBackground(
          () ->
              plan.apply(unasked) instanceof CarryOver.Planned.Ready(CarryOver command)
                  ? command.question(requests)
                  : Optional.<Question>empty(),
          over,
          question -> {
            if (question.isEmpty()) {
              carryOver(entries, plan, unasked, false, over);
              return;
            }
            actions.askNote(
                question.get(),
                titles(entries),
                note ->
                    note.ifPresentOrElse(
                        given -> carryOver(entries, plan, given, false, over), over));
          });
    });
  }

  private void carryOver(
      List<SelectedEntry> entries,
      Function<NoteInput, CarryOver.Planned> plan,
      NoteInput note,
      boolean overriding,
      Runnable over) {
    inBackground(
        () -> plan.apply(note),
        over,
        planned ->
            writer.concerning(
                "refile-entry",
                entries,
                concern -> {
                  switch (planned) {
                    case CarryOver.Planned.Ready(CarryOver command) ->
                        leave(
                            concern,
                            entries,
                            StructureChanges.carryOver(command),
                            overriding,
                            outcome ->
                                keepNote(
                                    entries,
                                    note,
                                    outcome,
                                    over,
                                    again ->
                                        carryOver(
                                            entries, plan, again.note(), again.overriding(), over)),
                            over);
                    case CarryOver.Planned.Refused(var reason) -> {
                      say(
                          Banner.Tone.REFUSAL,
                          messages.text("write.none.title"),
                          messages.text(reason.key()),
                          concern);
                      over.run();
                    }
                  }
                }));
  }

  // --- The tags --------------------------------------------------------------

  private boolean isWritable(EntryInfo entry) {
    return Optional.ofNullable(state().content().files().get(entry.file().path()))
        .filter(file -> file.readOnlyReasons().isEmpty())
        .isPresent();
  }

  private void edit(InspectorPane.Field field) {
    InspectorPane inspector = actions.inspector();
    if (!inspector.isInSight()) {
      window.commands().get(CommandId.TOGGLE_INSPECTOR).run();
      // What is not in sight yet cannot have the keyboard.
      window.stage().getScene().getRoot().layout();
    }
    inspector.open(field);
  }

  // --- What the window says --------------------------------------------------

  /** Returns the titles of the first entries, and how many others there are. */
  private String titles(List<SelectedEntry> entries) {
    return new WriteBanners(messages, this::name, (_, _) -> {}).titles(entries, "\n");
  }

  private String name(Path file) {
    return FileNames.of(state().content().roots(), file);
  }

  /** Names some of the files, and says how many others there are. */
  String names(Collection<Path> files) {
    return names(files, this::name);
  }

  private static String names(Collection<Path> files, Function<Path, String> name) {
    return files.stream().map(name).distinct().collect(Collectors.joining(", "));
  }

  /**
   * @param concern what was asked for
   * @param overriding does it against the advice of the policy
   */
  private void tell(PartsOutcome outcome, Concern concern, Runnable overriding) {
    WriteBanners banners = new WriteBanners(messages, this::name, (_, _) -> overriding.run());
    switch (outcome) {
      case PartsOutcome.Made _ -> actions.settled(concern);
      case PartsOutcome.Rehearsed(List<Outcome.Rehearsed> previews) ->
          previews.forEach(actions::tell);
      case PartsOutcome.NotMade(List<Outcome> causes, boolean overridable) ->
          banners.notMade(causes, concern, overridable).ifPresent(window.banners()::show);
      case PartsOutcome.PartlyMade partly -> {
        // The writer has told nobody of them.
        partly.writes().forEach(write -> actions.wrote(write, Concern.ofFile(write.operation())));
        say(
            Banner.Tone.UNCONFIRMED,
            partlyTitle(messages, partly),
            partlyText(messages, this::name, partly, banners.reason(partly.cause())),
            concern,
            toProblems(window, partly.stopped()));
      }
    }
  }

  static String partlyTitle(Messages messages, PartsOutcome.PartlyMade partly) {
    if (partly.writes().isEmpty()) {
      return switch (partly.stopped()) {
        case PairOutcome.HalfMade half when half.second().isEmpty() ->
            messages.text("move.half.uncertain.title");
        default ->
            messages.text(partly.entries() == 1 ? "move.half.title" : "move.half.several.title");
      };
    }
    return messages.text(
        "write.stopped.title", messages.whole(partly.made()), messages.whole(partly.entries()));
  }

  /** Says what was done and what was not, and whether Undo takes it back. */
  static String partlyText(
      Messages messages,
      Function<Path, String> name,
      PartsOutcome.PartlyMade partly,
      String reason) {
    List<String> lines = new ArrayList<>();
    if (!partly.writes().isEmpty()) {
      lines.add(
          partly.done().isEmpty()
              ? messages.text("structure.partly.left", names(partly.left(), name))
              : messages.text(
                  "structure.partly.files",
                  names(partly.done(), name),
                  names(partly.left(), name)));
    }
    String undo =
        messages.text(partly.undoable() ? "structure.partly.undo" : "structure.partly.no-undo");
    if (partly.stopped() instanceof PairOutcome.HalfMade(_, var first, var second)) {
      String to = name.apply(first.file());
      String from = name.apply(partly.left().getFirst());
      if (second.isEmpty()) {
        lines.add(messages.text("move.half.uncertain", to, from, reason));
        if (partly.writes().isEmpty()) {
          return String.join("\n", lines);
        }
        lines.add(undo);
      } else {
        lines.add(
            messages.text(
                partly.undoable() ? "move.half.text" : "move.half.created", to, from, reason));
      }
      return String.join("\n", lines);
    }
    lines.add(messages.text("structure.partly.why", undo, reason));
    return String.join("\n", lines);
  }

  private void tellPartlyUndone(PartsOutcome.PartlyMade partly) {
    String reason = new WriteBanners(messages, this::name, (_, _) -> {}).reason(partly.cause());
    say(
        Banner.Tone.UNCONFIRMED,
        messages.text("structure.half-undone.title"),
        partly.done().isEmpty()
            ? messages.text("structure.half-undone.none", names(partly.left()), reason)
            : messages.text(
                "structure.half-undone.text", names(partly.done()), names(partly.left()), reason),
        Concern.ofFile("undo"),
        toProblems(window, partly.stopped()));
  }

  /** Leads to the page of the problems, if what stopped a command is there. */
  static List<Banner.Action> toProblems(MainWindow window, PairOutcome stopped) {
    return stopped instanceof PairOutcome.HalfMade half ? window.toProblem(half.pair()) : List.of();
  }

  /** Says that an entry that went to another file is in both after an undo, or a redo. */
  static void tellHalfUndone(
      MainWindow window,
      Messages messages,
      Function<Path, String> name,
      PairOutcome.HalfMade half) {
    String changed = name.apply(half.first().file());
    WriteBanners banners = new WriteBanners(messages, name, (_, _) -> {});
    String reason = banners.reason(half.second().orElse(half.first()));
    String text =
        half.second()
            .map(second ->
                messages.text("move.half-undone.text", changed, name.apply(second.file()), reason))
            .orElseGet(() -> messages.text("move.half-undone.uncertain", changed, reason));
    window
        .banners()
        .show(
            new Banner(
                Banner.Tone.UNCONFIRMED,
                new Banner.Subject(Banner.Subject.Kind.MOVE, Optional.empty(), text),
                messages.text(
                    half.second().isEmpty()
                        ? "move.half.uncertain.title"
                        : "move.half-undone.title"),
                text,
                window.toProblem(half.pair())));
  }

  void say(Banner.Tone tone, String title, String text, Concern concern) {
    say(tone, title, text, concern, List.of());
  }

  private void say(
      Banner.Tone tone, String title, String text, Concern concern, List<Banner.Action> buttons) {
    WriteBanners banners = new WriteBanners(messages, this::name, (_, _) -> {});
    window
        .banners()
        .show(
            new Banner(
                tone,
                new Banner.Subject(Banner.Subject.Kind.MOVE, Optional.empty(), text, concern),
                title,
                banners.about(concern),
                text,
                buttons));
  }
}
