package orgami.app.shell;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import orgami.app.controls.AgendaListView;
import orgami.app.controls.ConfirmSheet;
import orgami.app.i18n.Messages;
import orgami.app.model.Banner;
import orgami.app.model.EntryMatches;
import orgami.app.session.SessionState;
import orgami.app.views.WriteBanners;
import orgami.app.views.WriteTexts;
import orgami.app.work.Background;
import orgami.app.write.Change;
import orgami.app.write.Change.Answers;
import orgami.app.write.ClockChanges;
import orgami.app.write.Concern;
import orgami.app.write.EachEntry.Answered;
import orgami.app.write.EachEntry.Command;
import orgami.app.write.EachEntry.Do;
import orgami.app.write.EachEntry.Done;
import orgami.app.write.EachEntry.Impossible;
import orgami.app.write.EachEntry.Left;
import orgami.app.write.EachEntry.Possible;
import orgami.app.write.EachEntry.Same;
import orgami.app.write.EachEntry.Sifted;
import orgami.app.write.SelectedEntry;
import orgami.app.write.Writer;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.WorkspaceIndex;
import orgami.engine.operations.NoteInput;
import orgami.engine.operations.Outcome.Question;
import orgami.store.Log;
import orgami.store.LogValue;

/**
 * Changes several entries with one command, which is one step to undo. An entry that cannot be
 * changed is left out and the others are: the user is told before anything is written if that is
 * known by then, and in any case afterwards, with the reason of each. What the changes ask is asked
 * once for all, and before the first write: whoever gives up a question has written nothing. Used
 * on the JavaFX Application Thread.
 */
final class SeveralActions {
  private static final Log LOG = Log.of(SeveralActions.class);

  /** What is needed of the window. */
  interface Surroundings {
    SessionState state();

    /** Changes one entry alone, with the questions and the banner of one. */
    void submit(Change change, Runnable over);

    /** Tells what a command did to files. */
    void told(Done done);

    void settled(Concern concern);
  }

  /**
   * What was answered before, so that a second try asks nothing twice.
   *
   * @param again whether the entries were refused and the user knows it
   * @param after whether a command of the same entries has just ended
   */
  private record Given(
      boolean again,
      boolean after,
      boolean overriding,
      boolean far,
      Map<Question, NoteInput> notes) {
    static final Given NOTHING = new Given(false, false, false, false, Map.of());

    Given behind() {
      return new Given(again, true, overriding, far, notes);
    }

    Given overriding(boolean decided) {
      return new Given(true, after, decided, far, notes);
    }

    /** Describes nothing of the content. */
    @Override
    public String toString() {
      return "Given[notes=" + notes.size() + "]";
    }
  }

  /** What is wanted of each entry, as the files are now. */
  private record Wanted(List<Change> changes, List<Left> left, List<SelectedEntry> same) {}

  private final MainWindow window;
  private final Writer writer;
  private final Messages messages;
  private final WriteBanners banners;
  private final EntryActions actions;
  private final Requirements requirements;
  private final Surroundings around;
  private final Background.Slot looking;
  private final BooleanProperty busy = new SimpleBooleanProperty(this, "busy");

  /** What was asked for while a command was under way. */
  private final Deque<Runnable> waiting = new ArrayDeque<>();

  private Supplier<Optional<AgendaListView>> rows = Optional::empty;
  private Runnable notices = () -> {};

  SeveralActions(
      MainWindow window,
      Writer writer,
      Background background,
      Messages messages,
      WriteBanners banners,
      EntryActions actions,
      Requirements requirements,
      Surroundings around) {
    this.window = window;
    this.writer = writer;
    this.messages = messages;
    this.banners = banners;
    this.actions = actions;
    this.requirements = requirements;
    this.around = around;
    this.looking = background.slot();
  }

  /**
   * @param rows the list or the outline in sight, if there is one
   * @param notices opens the list of what is worth knowing
   */
  void setSurroundings(Supplier<Optional<AgendaListView>> rows, Runnable notices) {
    this.rows = rows;
    this.notices = notices;
  }

  /** Whether a command is under way: no other one starts before the end of it. */
  ReadOnlyBooleanProperty busyProperty() {
    return busy;
  }

  /**
   * @param over runs once the state of the session has what was done, or if nothing was
   */
  void change(List<SelectedEntry> entries, Command command, Runnable over) {
    start(entries, command, Given.NOTHING, over);
  }

  /** One that comes from the inspector while another is under way has its turn after it. */
  private void start(List<SelectedEntry> entries, Command command, Given given, Runnable over) {
    if (entries.isEmpty()) {
      over.run();
      return;
    }
    if (busy.get()) {
      waiting.add(() -> start(entries, command, given.behind(), over));
      return;
    }
    busy.set(true);
    writer.alone(release -> {
      Runnable end =
          () -> {
            release.run();
            free();
            over.run();
          };
      look(
          entries,
          command,
          given,
          end,
          wanted -> {
            if (!given.again() && wanted.left().isEmpty() && wanted.changes().size() == 1) {
              release.run();
              around.submit(
                  wanted.changes().getFirst(),
                  () -> {
                    free();
                    over.run();
                  });
            } else if (wanted.changes().isEmpty() && wanted.left().isEmpty()) {
              // All of them are so already.
              settle(command, wanted.same());
              end.run();
            } else {
              new Run(command, given, end).go(wanted);
            }
          });
    });
  }

  /** The next one starts once whoever asked for this one knows that it is over. */
  private void free() {
    busy.set(false);
    Runnable next = waiting.poll();
    if (next != null) {
      Platform.runLater(next);
    }
  }

  /** Reads what the files have now, and what the command wants of it. */
  private void look(
      List<SelectedEntry> entries,
      Command command,
      Given given,
      Runnable end,
      Consumer<Wanted> next) {
    SessionState state = around.state();
    looking.submit(
        () -> {
          List<Change> changes = new ArrayList<>();
          List<Left> left = new ArrayList<>();
          List<SelectedEntry> same = new ArrayList<>();
          for (SelectedEntry entry : now(entries, state, given.again() || given.after())) {
            switch (command.maker().apply(entry)) {
              case Same _ -> same.add(entry);
              case Do(Change change) -> changes.add(change);
              case Impossible(String key) -> left.add(Left.of(entry, key));
            }
          }
          return new Wanted(changes, left, same);
        },
        next,
        failure -> {
          // Its message may hold a text of a file.
          LOG.error("Several entries could not be changed: {0}", LogValue.type(failure));
          end.run();
        });
  }

  /**
   * Returns the entries as the files have them, each once.
   *
   * @param changed whether they may have changed, as the user knows: they are then found as a list
   *     finds them, and not only if they are what was seen
   */
  private static List<SelectedEntry> now(
      List<SelectedEntry> entries, SessionState state, boolean changed) {
    Function<SelectedEntry, SelectedEntry> find;
    if (changed) {
      EntryMatches matches =
          EntryMatches.between(
              entries.stream().map(SelectedEntry::info).toList(),
              entries.stream()
                  .map(SelectedEntry::path)
                  .distinct()
                  .flatMap(path -> state.content().outline(path).stream())
                  .toList());
      find = entry -> matches.now(entry.info()).map(SelectedEntry::new).orElse(entry);
    } else {
      WorkspaceIndex index = state.content().index();
      find = entry -> ClockChanges.now(index, entry, entry);
    }
    Set<EntryInfo> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    return entries.stream().map(find).filter(entry -> seen.add(entry.info())).toList();
  }

  /** One command, from its first question to what is said of it. */
  private final class Run {
    private final Command command;
    private final Given given;
    private final Runnable over;
    private final Map<Question, NoteInput> notes = new EnumMap<>(Question.class);
    private final List<Left> left = new ArrayList<>();
    private List<SelectedEntry> same = List.of();
    private boolean far;

    /** Whether the user knows of those that are left out so far. */
    private boolean told;

    Run(Command command, Given given, Runnable over) {
      this.command = command;
      this.given = given;
      this.over = over;
      this.far = given.far();
      notes.putAll(given.notes());
    }

    void go(Wanted wanted) {
      left.addAll(wanted.left());
      same = wanted.same();
      if (wanted.changes().isEmpty()) {
        tell(List.of(), Optional.empty());
        return;
      }
      writer.sift(wanted.changes(), given.overriding(), this::sifted);
    }

    private void sifted(Sifted sifted) {
      sifted(sifted, this::complete);
    }

    /**
     * @param next goes on with what can be done
     */
    private void sifted(Sifted sifted, Consumer<List<Possible>> next) {
      left.addAll(sifted.left());
      List<Possible> ready = sifted.ready();
      if (ready.isEmpty()) {
        tell(List.of(), Optional.empty());
      } else if (sifted.left().isEmpty() && (left.isEmpty() || told)) {
        next.accept(ready);
      } else {
        confirm(
            messages.text(
                "several.blocked.title",
                messages.whole(left.size()),
                messages.whole(left.size() + ready.size())),
            operation(),
            reasons(left),
            messages.count("several.blocked.go-on", ready.size()),
            Optional.empty(),
            answer -> {
              if (answer == Choice.YES) {
                told = true;
                next.accept(ready);
              } else {
                over.run();
              }
            });
      }
    }

    /** Asks for the values that the new state wants. */
    private void complete(List<Possible> ready) {
      requirements.completeEach(
          ready.stream().map(Possible::change).toList(),
          given.again(),
          completed ->
              completed.ifPresentOrElse(
                  all -> {
                    List<Optional<Change>> changes = all.changes();
                    if (all.moved()) {
                      List<Change> made = changes.stream().flatMap(Optional::stream).toList();
                      if (made.isEmpty()) {
                        over.run();
                      } else {
                        writer.sift(
                            made, given.overriding(), sifted -> sifted(sifted, this::repeat));
                      }
                      return;
                    }
                    // The same number, in the same order; those that are left out are empty.
                    List<Possible> kept = new ArrayList<>();
                    for (int i = 0; i < changes.size(); i++) {
                      Set<Question> questions = ready.get(i).questions();
                      changes.get(i).ifPresent(one -> kept.add(new Possible(one, questions)));
                    }
                    repeat(kept);
                  },
                  over));
    }

    /** Asks whether dates may move over many repetitions. */
    private void repeat(List<Possible> ready) {
      List<Possible> late =
          ready.stream()
              .filter(one -> one.questions().contains(Question.MANY_REPETITIONS))
              .toList();
      if (far || late.isEmpty()) {
        note(ready);
        return;
      }
      List<Possible> others = ready.stream().filter(one -> !late.contains(one)).toList();
      confirm(
          messages.text(EntryActions.key(Question.MANY_REPETITIONS)),
          titles(late),
          late.size() == 1
              ? messages.text("repetition.many.text")
              : messages.text("several.repetitions.text", messages.whole(late.size())),
          messages.text("repetition.many.yes"),
          others.isEmpty()
              ? Optional.empty()
              : Optional.of(messages.count("several.repetitions.leave", late.size())),
          answer -> {
            switch (answer) {
              case YES -> {
                far = true;
                note(ready);
              }
              case OTHER -> note(others);
              case NO -> over.run();
            }
          });
    }

    /** Asks for each kind of note once. */
    private void note(List<Possible> ready) {
      if (ready.isEmpty()) {
        over.run();
        return;
      }
      Optional<Question> open =
          ready.stream()
              .flatMap(one -> question(one).stream())
              .filter(one -> !notes.containsKey(one))
              .sorted()
              .findFirst();
      if (open.isEmpty()) {
        write(ready);
        return;
      }
      List<Possible> asking = ready.stream().filter(one -> question(one).equals(open)).toList();
      actions.askNote(
          open.get(),
          titles(asking),
          note ->
              note.ifPresentOrElse(
                  typed -> {
                    notes.put(open.get(), typed);
                    note(ready);
                  },
                  over));
    }

    private static Optional<Question> question(Possible one) {
      return one.questions().stream()
          .filter(question -> question != Question.MANY_REPETITIONS)
          .findFirst();
    }

    private void write(List<Possible> ready) {
      List<Answered> steps =
          ready.stream()
              .map(one ->
                  new Answered(
                      one.change().entry(),
                      one.change()
                          .operation()
                          .apply(
                              new Answers(
                                  // The engine refuses a note that an entry does not ask for.
                                  question(one).map(notes::get).orElseGet(NoteInput.Unasked::new),
                                  far)),
                      one.change().basis()))
              .toList();
      writer.submitEach(
          steps,
          given.overriding(),
          done -> {
            left.addAll(done.left());
            Set<EntryInfo> not =
                done.left().stream()
                    .map(one -> one.entry().info())
                    .collect(Collectors.toCollection(SeveralActions::identities));
            tell(
                steps.stream()
                    .map(Answered::entry)
                    .filter(entry -> !not.contains(entry.info()))
                    .toList(),
                Optional.of(done));
          });
    }

    // --- What the window says --------------------------------------------------

    /**
     * @param made the entries that were changed, or would be
     */
    private void tell(List<SelectedEntry> made, Optional<Done> done) {
      boolean rehearsed = done.filter(one -> !one.previews().isEmpty()).isPresent();
      done.ifPresent(around::told);
      if (!rehearsed) {
        List<SelectedEntry> settled = Stream.concat(made.stream(), same.stream()).toList();
        settle(command, settled);
        requirements.written(made);
      }
      if (left.isEmpty()) {
        over.run();
        return;
      }
      writer.concerning(
          command.operation(),
          left.stream().map(Left::entry).toList(),
          concern -> {
            show(concern, made.size(), rehearsed, done.filter(Done::undoable).isPresent());
            over.run();
          });
    }

    private void show(Concern concern, int made, boolean rehearsed, boolean undoable) {
      Given kept = new Given(true, false, false, far, Map.copyOf(notes));
      List<Banner> each = new ArrayList<>();
      for (int i = 0; i < left.size(); i++) {
        Left one = left.get(i);
        Concern own = new Concern(concern.operation(), List.of(concern.entries().get(i)));
        banners
            .left(one, own, () -> again(List.of(one.entry()), kept.overriding(one.isOverridable())))
            .ifPresent(each::add);
      }
      if (each.isEmpty()) {
        return;
      }
      if (made == 0 && each.size() == 1) {
        window.banners().show(each.getFirst());
        return;
      }
      Banner.Subject subject =
          new Banner.Subject(Banner.Subject.Kind.SEVERAL_ENTRIES, Optional.empty(), "", concern);
      Function<List<Banner>, String> text =
          rest -> {
            List<String> reasons = rest.stream().map(Banner::text).distinct().toList();
            // Without another entry that fared better, the names would say nothing.
            String why =
                made == 0 && reasons.size() == 1 ? reasons.getFirst() : banners.reasons(rest);
            return undoable ? why + "\n" + messages.text("structure.partly.undo") : why;
          };
      // A file that may have been written: it is not said that nothing was.
      boolean open = left.stream().anyMatch(Left::isOpen);
      List<Banner.Action> buttons = new ArrayList<>();
      buttons.add(new Banner.Action(messages.text("several.left.show"), notices, true));
      buttons.add(
          new Banner.Action(messages.text("several.left.select"), () -> select(subject), true));
      if (left.stream().allMatch(Left::isOverridable)) {
        buttons.add(
            new Banner.Action(
                messages.text("write.anyway"),
                () -> again(entries(subject), kept.overriding(true)),
                true));
      }
      window
          .banners()
          .show(
              new Banner(
                  !open && (made == 0 || rehearsed) ? Banner.Tone.REFUSAL : Banner.Tone.UNCONFIRMED,
                  subject,
                  rehearsed
                      ? messages.text(
                          "several.blocked.title",
                          messages.whole(left.size()),
                          messages.whole(made + left.size()))
                      : made == 0 && !open
                          ? messages.text("write.none.title")
                          : messages.text(
                              open ? "several.open.title" : "write.stopped.title",
                              messages.whole(made),
                              messages.whole(made + left.size())),
                  made == 0 ? banners.about(concern) : operation(),
                  text.apply(each),
                  buttons,
                  Optional.of(new Banner.Parts(each, text))));
    }

    private void again(List<SelectedEntry> entries, Given with) {
      if (actions.available().get()) {
        start(entries, command, with, () -> {});
      }
    }

    /** What was asked for, on a line of its own. */
    private String operation() {
      String text = WriteTexts.operation(command.operation(), messages);
      return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private String reasons(List<Left> some) {
      return banners.reasons(
          some.stream()
              .flatMap(one ->
                  banners
                      .left(
                          one,
                          // Not looked for later: a sheet has it, and not the bar.
                          Concern.ofFile(command.operation()),
                          () -> {})
                      .stream())
              .toList(),
          some.stream().map(Left::entry).toList());
    }
  }

  private void settle(Command command, List<SelectedEntry> entries) {
    if (!entries.isEmpty()) {
      writer.concerning(command.operation(), entries, around::settled);
    }
  }

  private List<SelectedEntry> entries(Banner.Subject subject) {
    return window.banners().entries(subject).stream().map(SelectedEntry::new).toList();
  }

  /** Selects the entries of a banner in the list in sight; else the list of notices has them. */
  private void select(Banner.Subject subject) {
    if (rows.get().filter(list -> list.select(window.banners().entries(subject))).isEmpty()) {
      notices.run();
    } else {
      rows.get().ifPresent(AgendaListView::requestFocus);
    }
  }

  private String titles(Collection<Possible> some) {
    return banners.titles(some.stream().map(one -> one.change().entry()).toList(), "\n");
  }

  private enum Choice {
    YES,
    OTHER,
    NO
  }

  private void confirm(
      String title,
      String about,
      String text,
      String yes,
      Optional<String> other,
      Consumer<Choice> answer) {
    actions.<Choice>open(
        answer,
        given -> {
          ConfirmSheet sheet =
              new ConfirmSheet(
                  title,
                  about,
                  text,
                  yes,
                  messages.text("note.cancel"),
                  agreed -> given.accept(agreed ? Choice.YES : Choice.NO));
          other.ifPresent(name -> sheet.setOther(name, () -> given.accept(Choice.OTHER)));
          return sheet;
        });
  }

  private static Set<EntryInfo> identities() {
    return Collections.newSetFromMap(new IdentityHashMap<>());
  }
}
