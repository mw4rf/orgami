package orgami.engine.operations;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import orgami.engine.clock.RunningClock;
import orgami.engine.clock.RunningClocks;
import orgami.engine.index.EntryInfo;
import orgami.engine.index.FileOutline;
import orgami.engine.index.PropertyValue;
import orgami.engine.preferences.LogMode;
import orgami.engine.preferences.LogPreferences;
import orgami.engine.preferences.TodoPreferences.RepeatToState;
import orgami.engine.preferences.TodoPreferences.SequenceType;
import orgami.engine.settings.TodoKeywords;
import orgami.orgcore.parser.SyntaxSettings;
import orgami.orgcore.text.SourceText;
import orgami.orgcore.timestamp.DateStamp;
import orgami.orgcore.tree.Clock;
import orgami.orgcore.tree.Document;
import orgami.orgcore.tree.Entry;
import orgami.orgcore.tree.PlanningKeyword;
import orgami.orgcore.tree.Trees;

/**
 * Gives an entry a state, or none (plan/FIDELITY.md, F01), as {@code org-todo} does: the keyword,
 * the {@code CLOSED} item, the record of the change, the place of the tags, and the statistics
 * cookies above the entry (F17). A state that is done stops the clock of the entry (F16).
 *
 * <p>If the preferences ask for it, an entry that has to wait for others or for its checkboxes is
 * not completed ({@link Dependencies}); the refusal gives the place of the first of them.
 *
 * <p>A task that repeats and is completed goes on instead (F02), as {@code org-auto-repeat-maybe}
 * makes it: its dates move, it gets the state that follows, {@code LAST_REPEAT} and a record.
 *
 * @param state the new keyword; empty to remove the one there is
 * @param note for a change that wants one
 * @param repetition what a repeater does
 */
public record SetState(Optional<String> state, NoteInput note, Repetition repetition)
    implements Operation {
  private static final String LAST_REPEAT = "LAST_REPEAT";
  private static final String REPEAT_TO_STATE = "REPEAT_TO_STATE";

  public SetState {
    Objects.requireNonNull(state);
    Objects.requireNonNull(note);
    Objects.requireNonNull(repetition);
  }

  /** An entry that repeats goes on, after a question if a date is far behind. */
  public SetState(Optional<String> state, NoteInput note) {
    this(state, note, Repetition.CONTINUE);
  }

  @Override
  public String name() {
    return "set-state";
  }

  @Override
  public Outcome plan(Situation situation) {
    Outcome changed = changed(situation);
    return changed instanceof Outcome.Planned ? withoutClock(situation).orElse(changed) : changed;
  }

  /**
   * Removes the clock of the entry first, if it stops with this state and the preferences want no
   * line of one that did not last, as {@code org-todo} does before it writes a record (oracle
   * {@code clock-out-when-done-zero*}). Where that is not possible, the clock is stopped as any
   * other.
   */
  private Optional<Outcome> withoutClock(Situation situation) {
    int target = situation.target();
    EntryInfo entry = FileOutline.of(situation.file()).entries().get(target);
    LocalDateTime now = ClockOut.now(situation);
    Optional<RunningClock> clock =
        clock(situation, entry, target, now)
            .filter(running -> ClockOut.isRemoved(running, now, situation));
    if (clock.isEmpty()) {
      return Optional.empty();
    }
    int offset = clock.get().stamp().start();
    PlanSequence sequence = new PlanSequence(situation);
    sequence.add(new ClockOut(new NoteInput.Cancelled()).stop(sequence.at(target)), offset);
    if (!sequence.isRefused()) {
      sequence.add(changed(sequence.at(target)), offset);
    }
    return sequence.isRefused() ? Optional.empty() : Optional.of(sequence.build());
  }

  /**
   * Gives an entry the state that goes with the start or the end of its clock, as {@code
   * org-clock-in-switch-to-state} and the variable for the end do: whatever it is, no clock stops
   * for it. An entry that repeats goes on, however far behind it is.
   *
   * @param situation with the clock already started or stopped, so that the record of the change
   *     goes above its line (oracle {@code clock-in-switch-state-log-time})
   */
  static Outcome besideClock(String state, NoteInput note, Situation situation) {
    return new SetState(Optional.of(state), note, Repetition.CONTINUE_FAR)
        .changed(situation, false);
  }

  private Outcome changed(Situation situation) {
    return changed(situation, true);
  }

  /**
   * @param stops whether a state that is done stops the clock of the entry; if not, one that runs
   *     has just been started, and counts for nothing
   */
  private Outcome changed(Situation situation, boolean stops) {
    int target = situation.target();
    Document document = situation.file().document();
    SourceText source = document.source();
    TodoKeywords keywords = situation.file().settings().keywords();
    FileOutline outline = FileOutline.of(situation.file());
    EntryInfo entry = outline.entries().get(target);

    Optional<String> old = entry.keyword();
    boolean wasDone = old.filter(keywords::isDone).isPresent();
    boolean isDone = state.filter(keywords::isDone).isPresent();
    boolean completes = isDone && !wasDone;

    PlanBuilder plan = new PlanBuilder(document);
    if (state.isPresent() && !keywords.contains(state.get())) {
      plan.refuse(Refusal.UNKNOWN_STATE, entry.entry().span().start());
    }
    if (completes) {
      new Dependencies(situation.preferences().todo())
          .of(entry)
          .ifPresent(first -> plan.refuse(first.cause().refusal(), first.offset()));
    }
    Stamps stamps = new Stamps(situation.preferences().format());
    Repeaters repeaters = new Repeaters(plan, target, entry);
    boolean repeats = completes && repetition != Repetition.END && repeaters.repeat();
    if (repeats) {
      if (!stamps.canWriteDayNames()) {
        plan.refuse(Refusal.DAY_NAMES_MISSING, entry.entry().span().start());
      }
      repeaters.move(situation.now(), stamps);
    } else if (repetition == Repetition.END) {
      repeaters.end();
    }
    if (plan.isRefused()) {
      return plan.build();
    }
    if (repeats && repeaters.areManySteps() && repetition == Repetition.CONTINUE) {
      return new Outcome.NeedsInput(Outcome.Question.MANY_REPETITIONS);
    }
    boolean restamps = repeats || repetition == Repetition.END;
    // Emacs sets the state, then the one that follows.
    List<Optional<String>> states =
        repeats
            ? List.of(
                state, following(entry, keywords, situation.preferences().todo().repeatToState()))
            : List.of(state);

    rewriteHeadline(situation, plan, states, repeaters, restamps);

    LogRules rules = LogRules.of(entry);
    LogPreferences logged = situation.preferences().log();
    DateStamp now = stamps.inactive(situation.now());
    Metadata metadata =
        new Metadata(plan, target, situation.preferences().format().adaptIndentation());
    if (repetition == Repetition.END) {
      repeaters.inPlanning(metadata);
    }
    LogMode recorded = LogMode.NONE;
    Outcome.Question question = Outcome.Question.STATE_NOTE;
    String heading = "";
    if (rules.followsStates()) {
      boolean opens = state.isPresent() && !isDone && (old.isEmpty() || wasDone);
      if (state.isEmpty() && !logged.keepClosed() || opens) {
        metadata.remove(PlanningKeyword.CLOSED);
      }
      if (completes && rules.done() != LogMode.NONE) {
        metadata.add(
            PlanningKeyword.CLOSED,
            logged.doneWithTime() ? now : stamps.inactive(situation.now().toLocalDate()));
      }
      LogMode change = rules.ofChange(old, state);
      if (state.isPresent() && change != LogMode.NONE) {
        recorded = change;
        heading = LogText.state(old, state, now);
      } else if (completes && rules.done() == LogMode.NOTE) {
        recorded = LogMode.NOTE;
        question = Outcome.Question.CLOSING_NOTE;
        heading = LogText.closing(now);
      }
      boolean writesDate = recorded != LogMode.NONE || completes && rules.done() != LogMode.NONE;
      if (writesDate && !stamps.canWriteDayNames()) {
        plan.refuse(Refusal.DAY_NAMES_MISSING, entry.entry().span().start());
      }
    }
    if (repeats) {
      Optional<String> next = states.getLast();
      // Org forgets the marks of the file for the way back, not those of the property (oracle
      // repeat-mark-on-todo, repeat-logging-property).
      LogMode back =
          next.isPresent() && InheritedText.of(entry, LogRules.LOGGING).isPresent()
              ? rules.ofChange(state, next)
              : LogMode.NONE;
      if (back != LogMode.NONE) {
        recorded = back;
        question = Outcome.Question.STATE_NOTE;
        heading = LogText.state(state, next, now);
      }
      if (recorded == LogMode.NONE) {
        recorded = rules.repeat();
        // No keyword is quoted here (oracle repeat-from-no-keyword).
        heading = LogText.state(Optional.of(old.orElse("")), state, now);
      } else if (rules.repeat() == LogMode.NOTE) {
        recorded = LogMode.NOTE;
      }
      metadata.remove(PlanningKeyword.CLOSED);
      repeaters.removeOtherSchedule(metadata);
      repeaters.inPlanning(metadata);
    }
    metadata.write();
    if (repeats && !plan.isRefused()) {
      if (rules.repeat() != LogMode.NONE || hasClock(source, entry.entry(), stops)) {
        PropertyDrawer drawer =
            PropertyDrawer.ofEntry(plan, target, metadata, situation.preferences().format());
        drawer.set(LAST_REPEAT, now.format());
        drawer.write();
      }
    }
    if (restamps && !plan.isRefused()) {
      repeaters.inProperties();
      repeaters.inBody();
    }

    if (recorded != LogMode.NOTE && note instanceof NoteInput.Text) {
      plan.refuse(Refusal.NOTE_NOT_EXPECTED, entry.entry().span().start());
    }
    if (!plan.isRefused() && recorded == LogMode.NOTE && note instanceof NoteInput.Unasked) {
      return new Outcome.NeedsInput(question);
    }
    boolean cancelled = recorded == LogMode.NOTE && note instanceof NoteInput.Cancelled;
    if (recorded != LogMode.NONE && !cancelled) {
      List<String> record =
          LogText.lines(heading, note instanceof NoteInput.Text(String text) ? text : "");
      new Logbook(plan, target, metadata).add(record, rules);
    }

    if (stops && !plan.isRefused()) {
      stopClock(plan, entry, target, situation, stamps);
    }

    if (!plan.changes(target)) {
      // Emacs also corrects the cookies above then; the gate wants a change of the entry itself.
      return plan.isRefused() ? plan.build() : new Outcome.NoChange();
    }
    Statistics statistics = new Statistics(outline);
    List<Map<Integer, Statistics.Count>> counts = new ArrayList<>();
    for (Optional<String> one : states) {
      statistics.setState(target, one);
      counts.add(statistics.above(target));
    }
    updateAbove(situation, plan, counts);
    return plan.build();
  }

  /**
   * Stops the clock of the entry, as {@code org-clock-out-if-current} does: also if the entry was
   * done, never asking for a note, and not that of a child (oracle {@code clock-out-when-done-*}).
   */
  private void stopClock(
      PlanBuilder plan, EntryInfo entry, int target, Situation situation, Stamps stamps) {
    LocalDateTime now = ClockOut.now(situation);
    clock(situation, entry, target, now)
        .ifPresent(clock -> {
          if (stamps.canWriteDayNames()) {
            ClockOut.close(plan, clock, now, stamps);
          } else {
            plan.refuse(Refusal.DAY_NAMES_MISSING, clock.stamp().start());
          }
        });
  }

  /**
   * Returns the clock that stops with this state. Emacs stops the one that it started; here there
   * is one only if there is no doubt which one that is. A state never fails for its clock.
   *
   * @param now not before its start
   */
  private Optional<RunningClock> clock(
      Situation situation, EntryInfo entry, int target, LocalDateTime now) {
    List<RunningClock> running = RunningClocks.of(entry, target);
    return situation.preferences().clock().outWhenDone()
            && state.filter(situation.file().settings().keywords()::isDone).isPresent()
            && running.size() == 1
            && !now.isBefore(running.getFirst().start())
        ? Optional.of(running.getFirst())
        : Optional.empty();
  }

  /**
   * Returns the state of a repeating entry after its completion: the one that its property or the
   * preferences name, the old one in a set of types, the first of the sequence, or none if it had
   * none (oracle {@code repeat-to-*}, {@code repeat-type-keywords}, {@code
   * repeat-from-no-keyword}). A property that names no keyword still wins over the preferences
   * (oracle {@code repeat-to-state-set-property-unknown}).
   */
  private static Optional<String> following(
      EntryInfo entry, TodoKeywords keywords, RepeatToState preferred) {
    Optional<String> old = entry.keyword();
    return entry
        .property(REPEAT_TO_STATE)
        .map(PropertyValue::text)
        .or(() ->
            switch (preferred) {
              case RepeatToState.First _ -> Optional.empty();
              case RepeatToState.Previous _ -> old;
              case RepeatToState.Named(String keyword) -> Optional.of(keyword);
            })
        .filter(keywords::contains)
        .or(() ->
            old.flatMap(word ->
                keywords.sequences().stream()
                    .filter(sequence -> sequence.words().contains(word))
                    .findFirst()
                    .map(sequence ->
                        sequence.type() == SequenceType.TYPE
                            ? word
                            : sequence.words().getFirst())));
  }

  /**
   * Returns whether there is a clock line, its word in capitals, as this command looks for it.
   *
   * @param running whether one without an end counts
   */
  private static boolean hasClock(SourceText source, Entry entry, boolean running) {
    return entry
        .section()
        .map(section -> Trees.all(section, Clock.class))
        .orElse(List.of())
        .stream()
        .filter(clock -> running || source.text(clock.span()).contains("--"))
        .anyMatch(clock -> source.text(clock.span()).stripLeading().startsWith("CLOCK:"));
  }

  /** The word {@code COMMENT} is not there while the tags are placed (oracle todo-commented). */
  private static void rewriteHeadline(
      Situation situation,
      PlanBuilder plan,
      List<Optional<String>> states,
      Repeaters repeaters,
      boolean restamps) {
    int target = situation.target();
    Document document = situation.file().document();
    SyntaxSettings syntax = situation.file().settings().syntax();
    Headline line = Headline.of(document.source(), document.allEntries().get(target), syntax);
    if (line.hasTabBeforeKeyword()) {
      plan.refuse(Refusal.TAB_BEFORE_KEYWORD, document.allEntries().get(target).span().start());
      return;
    }
    Headline changed = line.withoutComment();
    // Repeaters end before the state changes, and move after it: then the tags stay where they are.
    boolean before = restamps && states.size() == 1;
    changed = before ? repeaters.inTitle(changed) : changed;
    for (Optional<String> state : states) {
      changed = changed.withKeyword(state).aligned(situation.preferences().tags().column());
    }
    changed = restamps && !before ? repeaters.inTitle(changed) : changed;
    String title = repeaters.title();
    plan.outline(
        target,
        outline ->
            outline.withKeyword(states.getLast()).withTitle(restamps ? title : outline.title()));
    plan.headline(target, line.line().commented() ? changed.withComment() : changed);
  }

  /** Fills the cookies above; the tags of a headline move only if a cookie changes. */
  static void updateAbove(
      Situation situation, PlanBuilder plan, Map<Integer, Statistics.Count> counts) {
    updateAbove(situation, plan, List.of(counts));
  }

  /**
   * Fills the cookies above, once for each state that the entry goes through: a cookie that changes
   * and changes back moves the tags (oracle repeat-parent-cookie-tags).
   */
  private static void updateAbove(
      Situation situation, PlanBuilder plan, List<Map<Integer, Statistics.Count>> steps) {
    Document document = situation.file().document();
    for (int ancestor : steps.getFirst().keySet()) {
      Headline line =
          Headline.of(
              document.source(),
              document.allEntries().get(ancestor),
              situation.file().settings().syntax());
      Headline filled = line;
      for (Map<Integer, Statistics.Count> counts : steps) {
        filled = filled(filled, counts.get(ancestor), situation);
      }
      if (!filled.text().equals(line.text())) {
        String title = filled.title();
        plan.outline(ancestor, outline -> outline.withTitle(title));
        plan.headline(ancestor, filled);
      }
    }
  }

  /** Returns the line itself if its cookies already are right. */
  static Headline filled(Headline line, Statistics.Count count, Situation situation) {
    Headline filled = line.withCookies(count::fill);
    return filled.text().equals(line.text())
        ? line
        : filled.aligned(situation.preferences().tags().column());
  }
}
